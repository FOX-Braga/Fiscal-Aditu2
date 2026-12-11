package com.fiscalaudit.connectors.sieg;

import com.fiscalaudit.fiscaldocuments.domain.InvalidFiscalXmlException;
import com.fiscalaudit.fiscaldocuments.xml.CompressedPayloads;
import com.fiscalaudit.shared.Cnpj;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cliente somente leitura da API SIEG para clientes ({@code https://api.sieg.com/api/v1}).
 *
 * <p>Contrato: documentação oficial em integracoes.sieg.com/clientes-sieg (lida em 09/12/2026). JWT em
 * {@code POST create-jwt} com {@code X-Access-Mode: direct}; as rotas de documentos exigem
 * {@code Authorization: Bearer} e {@code X-API-Key}. Limites por API key: baixar-xmls 2/min, contar-xmls 5/min,
 * baixar-xml 20/min. Este cliente não implementa nenhuma rota de envio.
 */
public final class SiegClient {

    /** Pausa entre chamadas, injetável nos testes. */
    public interface Pacer {
        void pause(Duration duration) throws InterruptedException;
    }

    public static final int TIPO_NFE = 1;
    public static final int TIPO_NFSE = 3;
    public static final int TAKE_MAXIMO = 50;

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pattern JWT = Pattern.compile("(eyJ[\\w-]+\\.[\\w-]+\\.[\\w-]+)");
    private static final int MAX_RETRIES_429 = 3;
    private static final Map<String, Duration> INTERVALS = Map.of(
            "baixar-xmls", Duration.ofSeconds(31),
            "contar-xmls", Duration.ofSeconds(13),
            "baixar-xml", Duration.ofMillis(3100),
            // Limite de baixar-eventos não publicado (11/12/2026): o mesmo intervalo de baixar-xmls, por cautela.
            "baixar-eventos", Duration.ofSeconds(31));

    private final URI baseUri;
    private final String apiKey;
    private final HttpClient http;
    private final Duration timeout;
    private final Pacer pacer;
    private final Supplier<Instant> clock;
    private final CompressedPayloads payloads;
    private final Map<String, Instant> lastCall = new HashMap<>();
    private String jwt;

    public SiegClient(URI baseUri, String apiKey, HttpClient http, Duration timeout, Pacer pacer,
            Supplier<Instant> clock, CompressedPayloads payloads) {
        String base = Objects.requireNonNull(baseUri, "baseUri").toString();
        boolean loopback = "127.0.0.1".equals(baseUri.getHost()) || "localhost".equals(baseUri.getHost());
        if (!base.startsWith("https://") && !loopback) {
            throw new IllegalArgumentException("O SIEG exige HTTPS.");
        }
        if (http.version() != HttpClient.Version.HTTP_1_1) {
            throw new IllegalArgumentException("O SIEG exige HttpClient em HTTP/1.1: via HTTP/2 o create-jwt responde 411.");
        }
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException("API key do SIEG ausente.");
        }
        this.baseUri = URI.create(base.endsWith("/") ? base : base + "/");
        this.apiKey = apiKey.trim();
        this.http = Objects.requireNonNull(http, "http");
        this.timeout = Objects.requireNonNull(timeout, "timeout");
        this.pacer = Objects.requireNonNull(pacer, "pacer");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.payloads = Objects.requireNonNull(payloads, "payloads");
    }

    /** Quantidade de NFS-e com o CNPJ emitente e emissão no intervalo ({@code POST contar-xmls}). */
    public int contarNfse(Cnpj emitente, LocalDate inicio, LocalDate fim) {
        return contarNfse(emitente, inicio, fim, false);
    }

    /**
     * @param recebidas {@code true} filtra pelo destinatário ({@code CnpjDest}); para NFS-e é o tomador. Conferido
     *                  em 09/12/2026: {@code CnpjTom} (documentado para CT-e) não retornou NFS-e; {@code CnpjDest} sim.
     */
    public int contarNfse(Cnpj empresa, LocalDate inicio, LocalDate fim, boolean recebidas) {
        Map<String, Object> body = periodo(empresa, inicio, fim, recebidas);
        HttpResponse<byte[]> response = post("contar-xmls", body);
        if (response.statusCode() == 404) {
            return 0;
        }
        requireOk(response, "contar-xmls");
        JsonNode root = unwrap(json(response.body(), "contar-xmls"), "contar-xmls");
        if (root == null) {
            return 0;
        }
        JsonNode nfse = root.get("NFSe");
        if (nfse == null || !nfse.canConvertToInt()) {
            throw new SiegException("contar-xmls sem o campo NFSe. Estrutura recebida: " + describe(root), 200);
        }
        return nfse.asInt();
    }

    /** Uma página de XMLs de NFS-e ({@code POST baixar-xmls}); vazia quando o SIEG responde 404. */
    public List<byte[]> baixarNfse(Cnpj emitente, LocalDate inicio, LocalDate fim, int take, int skip) {
        return baixarNfse(emitente, inicio, fim, take, skip, false);
    }

    /** Como {@link #baixarNfse(Cnpj, LocalDate, LocalDate, int, int)}; {@code recebidas} filtra por {@code CnpjDest}. */
    public List<byte[]> baixarNfse(Cnpj empresa, LocalDate inicio, LocalDate fim, int take, int skip, boolean recebidas) {
        if (take < 1 || take > TAKE_MAXIMO || skip < 0) {
            throw new IllegalArgumentException("Take entre 1 e 50 e Skip não negativo.");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("TipoXml", TIPO_NFSE);
        body.put("Take", take);
        body.put("Skip", skip);
        body.putAll(periodo(empresa, inicio, fim, recebidas));
        // Para NFS-e o SIEG recusa hora no filtro: "Certifique-se de apenas passar dia/mês/ano em NFSe" (09/12/2026).
        body.put("DataEmissaoInicio", inicio.toString());
        body.put("DataEmissaoFim", fim.toString());
        body.put("BaixarEventos", false);
        HttpResponse<byte[]> response = post("baixar-xmls", body);
        if (response.statusCode() == 404) {
            return List.of();
        }
        requireOk(response, "baixar-xmls");
        return decodeXmls(response.body());
    }

    /** XML de uma NFS-e pela chave ({@code POST baixar-xml}); vazio quando o SIEG responde 404. */
    public List<byte[]> baixarNfsePorChave(String chave) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ChaveXml", chave);
        body.put("TipoXml", TIPO_NFSE);
        body.put("BaixarEventos", false);
        HttpResponse<byte[]> response = post("baixar-xml", body);
        if (response.statusCode() == 404) {
            return List.of();
        }
        requireOk(response, "baixar-xml");
        return decodeXmls(response.body());
    }

    /**
     * Quantidade de NF-e (campo {@code NFe} de {@code contar-xmls}) com emissão no período; {@code recebidas} filtra
     * por {@code CnpjDest}, senão por {@code CnpjEmit}. Conferido com empresa piloto em 11/12/2026.
     */
    public int contarNfe(Cnpj empresa, LocalDate inicio, LocalDate fim, boolean recebidas) {
        HttpResponse<byte[]> response = post("contar-xmls", periodo(empresa, inicio, fim, recebidas));
        if (response.statusCode() == 404) {
            return 0;
        }
        requireOk(response, "contar-xmls");
        JsonNode root = unwrap(json(response.body(), "contar-xmls"), "contar-xmls");
        if (root == null) {
            return 0;
        }
        JsonNode nfe = root.get("NFe");
        if (nfe == null || !nfe.canConvertToInt()) {
            throw new SiegException("contar-xmls sem o campo NFe. Estrutura recebida: " + describe(root), 200);
        }
        return nfe.asInt();
    }

    /**
     * Uma página de XMLs de NF-e ({@code TipoXml = 1}, sem eventos). Para NF-e o filtro de emissão aceita hora; o
     * SIEG devolve um ZIP binário (conferido em 11/12/2026). Vazia quando o SIEG responde 404.
     */
    public List<byte[]> baixarNfe(Cnpj empresa, LocalDate inicio, LocalDate fim, int take, int skip, boolean recebidas) {
        checkPage(take, skip);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("TipoXml", TIPO_NFE);
        body.put("Take", take);
        body.put("Skip", skip);
        body.putAll(periodo(empresa, inicio, fim, recebidas));
        body.put("BaixarEventos", false);
        HttpResponse<byte[]> response = post("baixar-xmls", body);
        if (response.statusCode() == 404) {
            return List.of();
        }
        requireOk(response, "baixar-xmls");
        return decodeXmls(response.body());
    }

    /**
     * Uma página de eventos de NF-e de um tipo ({@code POST baixar-eventos}, {@code TipoXml = 1}) com data do evento
     * no período; {@code recebidas} filtra por {@code CnpjDest}, senão por {@code CnpjEmit}. Vazia quando 404.
     */
    public List<byte[]> baixarEventosNfe(Cnpj empresa, int tipoEvento, LocalDate inicio, LocalDate fim, int take, int skip,
            boolean recebidas) {
        checkPage(take, skip);
        if (fim.isBefore(inicio)) {
            throw new IllegalArgumentException("Período invertido.");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("TipoXml", TIPO_NFE);
        body.put("TipoEvento", tipoEvento);
        body.put(recebidas ? "CnpjDest" : "CnpjEmit", empresa.value());
        body.put("DataInicioEvento", inicio + "T00:00:00.000");
        body.put("DataFimEvento", fim + "T23:59:59.999");
        body.put("Take", take);
        body.put("Skip", skip);
        HttpResponse<byte[]> response = post("baixar-eventos", body);
        if (response.statusCode() == 404) {
            return List.of();
        }
        requireOk(response, "baixar-eventos");
        return decodeXmls(response.body());
    }

    private static void checkPage(int take, int skip) {
        if (take < 1 || take > TAKE_MAXIMO || skip < 0) {
            throw new IllegalArgumentException("Take entre 1 e 50 e Skip não negativo.");
        }
    }

    private static Map<String, Object> periodo(Cnpj empresa, LocalDate inicio, LocalDate fim, boolean recebidas) {
        if (fim.isBefore(inicio)) {
            throw new IllegalArgumentException("Período invertido.");
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("DataEmissaoInicio", inicio + "T00:00:00.000");
        body.put("DataEmissaoFim", fim + "T23:59:59.999");
        body.put(recebidas ? "CnpjDest" : "CnpjEmit", empresa.value());
        return body;
    }

    private HttpResponse<byte[]> post(String route, Map<String, Object> body) {
        String payload = JSON.writeValueAsString(body);
        boolean refreshed = false;
        for (int attempt = 0; ; attempt++) {
            pace(route);
            HttpRequest request = HttpRequest.newBuilder(baseUri.resolve(route))
                    .timeout(timeout)
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + jwt())
                    .header("X-API-Key", apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<byte[]> response = send(request, route);
            if (response.statusCode() == 401 && !refreshed) {
                jwt = null;
                refreshed = true;
                continue;
            }
            if (response.statusCode() == 429 && attempt < MAX_RETRIES_429) {
                sleep(Duration.ofSeconds(61L * (attempt + 1)));
                continue;
            }
            return response;
        }
    }

    private String jwt() {
        if (jwt != null) {
            return jwt;
        }
        HttpRequest request = HttpRequest.newBuilder(baseUri.resolve("create-jwt"))
                .timeout(timeout)
                .header("X-Access-Mode", "direct")
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
        HttpResponse<byte[]> response = send(request, "create-jwt");
        requireOk(response, "create-jwt");
        Matcher matcher = JWT.matcher(new String(response.body(), StandardCharsets.UTF_8));
        if (!matcher.find()) {
            throw new SiegException("create-jwt não devolveu um JWT.", response.statusCode());
        }
        jwt = matcher.group(1);
        return jwt;
    }

    /**
     * O {@code HttpRequest.timeout} do JDK só cobre a chegada dos cabeçalhos; um corpo que para no meio prenderia a
     * auditoria indefinidamente (visto no ADN em 10/12/2026). Aqui o prazo vale até o último byte.
     */
    private HttpResponse<byte[]> send(HttpRequest request, String route) {
        CompletableFuture<HttpResponse<byte[]>> future = http.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
        try {
            return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new SiegException("O SIEG não entregou a resposta inteira de " + route + " em "
                    + timeout.toSeconds() + " s.", e);
        } catch (ExecutionException failure) {
            Throwable e = failure.getCause();
            throw new SiegException("Falha de comunicação com o SIEG em " + route + ": "
                    + e.getClass().getSimpleName(), e);
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new SiegException("Chamada ao SIEG interrompida em " + route + ".", e);
        }
    }

    private void pace(String route) {
        Duration interval = INTERVALS.get(route);
        Instant previous = lastCall.get(route);
        if (interval != null && previous != null) {
            Duration elapsed = Duration.between(previous, clock.get());
            if (elapsed.compareTo(interval) < 0) {
                sleep(interval.minus(elapsed));
            }
        }
        lastCall.put(route, clock.get());
    }

    private void sleep(Duration duration) {
        try {
            pacer.pause(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SiegException("Espera entre chamadas ao SIEG interrompida.", e);
        }
    }

    private static void requireOk(HttpResponse<byte[]> response, String route) {
        int status = response.statusCode();
        if (status < 200 || status > 299) {
            String detail = status == 400 ? " " + abbreviate(new String(response.body(), StandardCharsets.UTF_8)) : "";
            throw new SiegException(route + " respondeu HTTP " + status + "." + detail, status);
        }
    }

    /**
     * Extrai os XMLs da resposta. A documentação descreve o retorno como ZIP em base64, sem esquema formal;
     * por isso são aceitos: XML puro, ZIP, JSON com string base64 (ZIP, GZip ou XML) ou lista dessas strings.
     * Formato diferente gera erro com a descrição da estrutura recebida, sem o conteúdo.
     */
    List<byte[]> decodeXmls(byte[] body) {
        String text = new String(body, StandardCharsets.UTF_8).strip();
        if (text.isEmpty()) {
            return List.of();
        }
        if (text.startsWith("<")) {
            return payloads.open(text.getBytes(StandardCharsets.UTF_8));
        }
        if (body.length > 1 && body[0] == 'P' && body[1] == 'K') {
            return payloads.unzip(body);
        }
        if (text.startsWith("{") || text.startsWith("[") || text.startsWith("\"")) {
            JsonNode root = unwrap(json(body, "baixar-xmls"), "baixar-xmls");
            List<byte[]> xmls = new ArrayList<>();
            if (root == null) {
                return xmls;
            }
            collect(root, xmls, "raiz");
            return xmls;
        }
        return fromBase64(text);
    }

    private void collect(JsonNode node, List<byte[]> out, String path) {
        if (node.isString()) {
            String value = node.asString().strip();
            if (value.startsWith("<")) {
                out.addAll(payloads.open(value.getBytes(StandardCharsets.UTF_8)));
            } else if (!value.isEmpty()) {
                out.addAll(fromBase64(value));
            }
        } else if (node.isArray()) {
            for (JsonNode item : node) {
                collect(item, out, path + "[]");
            }
        } else if (node.isObject()) {
            JsonNode inner = null;
            for (String name : List.of("Xmls", "xmls", "Data", "data", "Xml", "xml", "Arquivo", "arquivo")) {
                if (node.has(name)) {
                    inner = node.get(name);
                    break;
                }
            }
            if (inner == null) {
                throw new SiegException("Formato de resposta inesperado em " + path + ": objeto com campos "
                        + fieldNames(node), 200);
            }
            collect(inner, out, path + ".campo");
        } else if (!node.isNull()) {
            throw new SiegException("Formato de resposta inesperado em " + path + ": " + node.getNodeType(), 200);
        }
    }

    private List<byte[]> fromBase64(String text) {
        try {
            return payloads.open(CompressedPayloads.base64(text));
        } catch (InvalidFiscalXmlException e) {
            throw new SiegException("Conteúdo do SIEG não é base64 de ZIP, GZip ou XML (" + text.length()
                    + " caracteres, começa com '" + (text.isEmpty() ? "" : text.substring(0, 1)) + "'): " + e.getMessage(), e);
        }
    }

    private static JsonNode json(byte[] body, String route) {
        try {
            return JSON.readTree(body);
        } catch (JacksonException e) {
            throw new SiegException(route + " respondeu conteúdo que não é JSON.", e);
        }
    }

    /**
     * O SIEG envelopa respostas em {IsSuccess, IsFailure, Code, StatusCode, ErrorMessage, Data} (observado em
     * 09/12/2026). Falha no envelope vira exceção; sucesso devolve {@code Data}.
     */
    static JsonNode unwrap(JsonNode root, String route) {
        if (root == null || !root.isObject() || !(root.has("IsSuccess") || root.has("IsFailure"))) {
            return root;
        }
        boolean failure = root.path("IsFailure").asBoolean(false) || !root.path("IsSuccess").asBoolean(true);
        if (failure) {
            int status = root.path("StatusCode").asInt(200);
            String message = root.path("ErrorMessage").isNull() ? "" : abbreviate(root.path("ErrorMessage").asString(""));
            if (status == 404) {
                return null;
            }
            throw new SiegException(route + " recusou a consulta (Code " + root.path("Code").asString("")
                    + ", StatusCode " + status + "): " + message, status);
        }
        return root.get("Data");
    }

    /** Estrutura (campos e tipos) sem os valores. */
    private static String describe(JsonNode node) {
        if (node == null) {
            return "vazio";
        }
        if (!node.isObject()) {
            return node.getNodeType().toString();
        }
        List<String> parts = new ArrayList<>();
        for (Iterator<String> it = node.propertyNames().iterator(); it.hasNext(); ) {
            String name = it.next();
            parts.add(name + ":" + node.get(name).getNodeType());
        }
        return parts.toString();
    }

    private static String fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        for (Iterator<String> it = node.propertyNames().iterator(); it.hasNext(); ) {
            names.add(it.next());
        }
        return names.toString();
    }

    private static String abbreviate(String text) {
        String clean = text.replaceAll("\\s+", " ").strip();
        return clean.length() > 300 ? clean.substring(0, 300) + "..." : clean;
    }
}
