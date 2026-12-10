package com.fiscalaudit.connectors.adn;

import com.fiscalaudit.fiscaldocuments.xml.CompressedPayloads;
import com.fiscalaudit.shared.Cnpj;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cliente somente leitura de {@code GET /DFe/{NSU}} do ADN Contribuinte.
 *
 * <p>Contrato: especificação OpenAPI oficial "API NFS-e - ADN Contribuinte" v1 (docs/integrations, seção 2).
 * A autenticação é mTLS, configurada no {@link HttpClient} recebido. {@code cnpjConsulta} é sempre enviado:
 * sem ele o ADN responde {@code REJEICAO} sem código de erro (observado em 09/12/2026).
 */
public final class AdnDistributionClient implements DistributionSource {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final URI baseUri;
    private final HttpClient http;
    private final Duration timeout;
    private final CompressedPayloads payloads;

    public AdnDistributionClient(URI baseUri, HttpClient http, Duration timeout, CompressedPayloads payloads) {
        String base = Objects.requireNonNull(baseUri, "baseUri").toString();
        if (!base.startsWith("https://")) {
            throw new IllegalArgumentException("O ADN exige HTTPS.");
        }
        this.baseUri = URI.create(base.endsWith("/") ? base : base + "/");
        this.http = Objects.requireNonNull(http, "http");
        this.timeout = Objects.requireNonNull(timeout, "timeout");
        this.payloads = Objects.requireNonNull(payloads, "payloads");
    }

    /** Documentos a partir do NSU informado (exclusive) para o CNPJ consultado. */
    @Override
    public DistributionPage fetch(long nsu, Cnpj cnpjConsulta, boolean lote) {
        if (nsu < 0) {
            throw new IllegalArgumentException("NSU negativo.");
        }
        URI uri = baseUri.resolve("DFe/" + nsu + "?cnpjConsulta=" + cnpjConsulta.value() + "&lote=" + lote);
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(timeout)
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> response;
        try {
            response = sendWithin(http, request, timeout);
        } catch (IOException e) {
            throw AdnUnavailableException.transitoria("Falha de comunicação com o ADN: " + e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : " - " + e.getMessage()), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AdnUnavailableException("Consulta ao ADN interrompida.", e);
        }
        int status = response.statusCode();
        if (status != 200 && status != 400 && status != 404) {
            String message = "O ADN respondeu HTTP " + status + ".";
            throw status == 429 || status >= 500
                    ? AdnUnavailableException.transitoria(message, null)
                    : new AdnUnavailableException(message);
        }
        return parse(status, response.body());
    }

    /**
     * Envia e espera a resposta inteira dentro do prazo. O {@code HttpRequest.timeout} do JDK só cobre a chegada
     * dos cabeçalhos: em 10/12/2026 o ADN enviou os cabeçalhos e parou de mandar o corpo, e o worker ficou 45
     * minutos parado numa conexão aberta. Aqui o prazo vale até o último byte; ao estourar, a troca é cancelada e
     * a falha é tratada como transitória (o leitor repete com espera).
     */
    static HttpResponse<String> sendWithin(HttpClient http, HttpRequest request, Duration deadline)
            throws IOException, InterruptedException {
        CompletableFuture<HttpResponse<String>> future = http.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        try {
            return future.get(deadline.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new HttpTimeoutException("resposta não chegou inteira em " + deadline.toSeconds() + " s");
        } catch (InterruptedException e) {
            future.cancel(true);
            throw e;
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IOException io) {
                throw io;
            }
            throw new IOException(e.getCause());
        }
    }

    DistributionPage parse(int status, String body) {
        JsonNode root;
        try {
            root = JSON.readTree(body);
        } catch (JacksonException e) {
            throw new AdnUnavailableException("O ADN respondeu HTTP " + status + " com corpo que não é JSON.", e);
        }
        if (root == null || !root.isObject()) {
            throw new AdnUnavailableException("O ADN respondeu HTTP " + status + " sem objeto JSON.");
        }
        List<DistributedDocument> docs = new ArrayList<>();
        for (JsonNode item : root.path("LoteDFe")) {
            String arquivo = text(item, "ArquivoXml");
            byte[] xml = arquivo == null ? null : payloads.gunzip(CompressedPayloads.base64(arquivo));
            docs.add(new DistributedDocument(item.path("NSU").asLong(-1), text(item, "ChaveAcesso"),
                    text(item, "TipoDocumento"), text(item, "TipoEvento"), text(item, "DataHoraGeracao"), xml));
        }
        List<String> erros = new ArrayList<>();
        for (JsonNode erro : root.path("Erros")) {
            erros.add(text(erro, "Codigo") + ": " + text(erro, "Descricao")
                    + (text(erro, "Complemento") == null ? "" : " (" + text(erro, "Complemento") + ")"));
        }
        return new DistributionPage(status, text(root, "StatusProcessamento"), text(root, "TipoConsulta"),
                text(root, "TipoAmbiente"), docs, erros);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        String text = value.asString();
        return text.isBlank() ? null : text;
    }
}
