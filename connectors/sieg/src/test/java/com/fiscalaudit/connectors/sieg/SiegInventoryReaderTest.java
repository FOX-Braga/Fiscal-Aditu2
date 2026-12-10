package com.fiscalaudit.connectors.sieg;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fiscalaudit.fiscaldocuments.xml.CompressedPayloads;
import com.fiscalaudit.fiscaldocuments.xml.NfseNacionalParser;
import com.fiscalaudit.shared.Cnpj;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** SIEG simulado em 127.0.0.1 com dados fictícios. Nenhuma chamada ao serviço real. */
class SiegInventoryReaderTest {

    private static final Cnpj EMPRESA = Cnpj.of("11222333000181");
    private static final YearMonth OUTUBRO = YearMonth.of(2026, 10);
    private static final ZoneId SP = ZoneId.of("America/Sao_Paulo");
    private static final String JWT = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ0ZXN0ZSJ9.c2lnbmF0dXJl";

    private static final HttpClient HTTP11 = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    private HttpServer server;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final List<Duration> pauses = new ArrayList<>();
    private Instant now = Instant.parse("2026-12-09T12:00:00Z");

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    static byte[] nfse(int seq, String prestador, String dhEmi) {
        return ("""
                <NFSe versao="1.00" xmlns="http://www.sped.fazenda.gov.br/nfse"><infNFSe Id="NFS%050d">\
                <nNFSe>%d</nNFSe><cStat>100</cStat><valores><vLiq>90.00</vLiq></valores>\
                <DPS versao="1.00"><infDPS Id="D"><dhEmi>%s</dhEmi><dCompet>2026-10-01</dCompet>\
                <prest><CNPJ>%s</CNPJ></prest><valores><vServPrest><vServ>100.00</vServ></vServPrest></valores>\
                </infDPS></DPS></infNFSe></NFSe>""").formatted(seq, seq, dhEmi, prestador)
                .getBytes(StandardCharsets.UTF_8);
    }

    static String zipBase64(List<byte[]> files) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (int i = 0; i < files.size(); i++) {
                zip.putNextEntry(new ZipEntry(i + ".xml"));
                zip.write(files.get(i));
                zip.closeEntry();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    private SiegClient start(Function<HttpExchange, Response> handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(exchange.getRequestURI().getPath() + " " + body);
            Response response = exchange.getRequestURI().getPath().endsWith("create-jwt")
                    ? new Response(200, "\"" + JWT + "\"")
                    : handler.apply(exchange);
            byte[] bytes = response.body().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(response.status(), bytes.length == 0 ? -1 : bytes.length);
            if (bytes.length > 0) {
                exchange.getResponseBody().write(bytes);
            }
            exchange.close();
        });
        server.start();
        URI base = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/api/v1");
        return new SiegClient(base, "chave-ficticia", HTTP11, Duration.ofSeconds(5),
                d -> {
                    pauses.add(d);
                    now = now.plus(d);
                }, () -> now, CompressedPayloads.defaults());
    }

    static byte[] recebida(int seq, String prestador, String tomador, String dhEmi, String competencia) {
        return ("""
                <NFSe versao="1.00" xmlns="http://www.sped.fazenda.gov.br/nfse"><infNFSe Id="NFS%050d">\
                <nNFSe>%d</nNFSe><cStat>100</cStat><valores><vLiq>90.00</vLiq></valores>\
                <DPS versao="1.00"><infDPS Id="D"><dhEmi>%s</dhEmi><dCompet>%s</dCompet>\
                <prest><CNPJ>%s</CNPJ></prest><toma><CNPJ>%s</CNPJ></toma>\
                <valores><vServPrest><vServ>100.00</vServ></vServPrest></valores>\
                </infDPS></DPS></infNFSe></NFSe>""").formatted(seq, seq, dhEmi, competencia, prestador, tomador)
                .getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void recebidasPorCompetenciaFiltramPeloDestinatarioEJanelaDoMesSeguinte() throws IOException {
        String outro = "44555666000110";
        List<byte[]> xmls = List.of(
                recebida(1, outro, EMPRESA.value(), "2026-10-05T10:00:00-03:00", "2026-10-01"),
                recebida(2, outro, EMPRESA.value(), "2026-11-03T10:00:00-03:00", "2026-10-01"),
                recebida(3, outro, EMPRESA.value(), "2026-11-20T10:00:00-03:00", "2026-11-01"),
                recebida(4, EMPRESA.value(), outro, "2026-10-08T10:00:00-03:00", "2026-10-01"));
        SiegClient client = start(exchange -> switch (route(exchange)) {
            case "contar-xmls" -> new Response(200, "{\"NFSe\":4}");
            case "baixar-xmls" -> new Response(200, "\"" + zipBase64(xmls) + "\"");
            default -> new Response(500, "");
        });

        SiegInventory inventory = new SiegInventoryReader(client, new NfseNacionalParser()).read(EMPRESA, OUTUBRO, SP,
                new com.fiscalaudit.fiscaldocuments.domain.NfseScope(
                        com.fiscalaudit.fiscaldocuments.domain.NfseScope.Papel.RECEBIDAS,
                        com.fiscalaudit.fiscaldocuments.domain.NfseScope.Base.COMPETENCIA),
                LocalDate.of(2026, 12, 9));

        assertThat(inventory.completo()).isTrue();
        assertThat(inventory.notas()).extracting(n -> n.numero()).containsExactly("1", "2");
        assertThat(inventory.foraDoEscopo()).hasSize(2)
                .anySatisfy(f -> assertThat(f).contains("tomadora"))
                .anySatisfy(f -> assertThat(f).contains("fora do mês"));
        assertThat(requests).filteredOn(r -> r.contains("xmls")).allSatisfy(r -> assertThat(r)
                .contains("\"CnpjDest\":\"11222333000181\"").doesNotContain("CnpjEmit")
                .contains("\"DataEmissaoFim\":\"2026-11-30"));
    }

    record Response(int status, String body) {
    }

    private static String route(HttpExchange exchange) {
        String path = exchange.getRequestURI().getPath();
        return path.substring(path.lastIndexOf('/') + 1);
    }

    @Test
    void paginaAteContagemEFiltraEscopo() throws IOException {
        List<byte[]> todos = new ArrayList<>();
        for (int i = 1; i <= 52; i++) {
            todos.add(nfse(i, EMPRESA.value(), "2026-10-10T10:00:00-03:00"));
        }
        todos.set(51, nfse(52, "44555666000110", "2026-10-10T10:00:00-03:00"));
        SiegClient client = start(exchange -> switch (route(exchange)) {
            case "contar-xmls" -> new Response(200, "{\"NFe\":0,\"NFCe\":0,\"CTe\":0,\"CFe\":0,\"NFSe\":52}");
            case "baixar-xmls" -> requests.get(requests.size() - 1).contains("\"Skip\":0")
                    ? new Response(200, "\"" + zipBase64(todos.subList(0, 50)) + "\"")
                    : new Response(200, "\"" + zipBase64(todos.subList(50, 52)) + "\"");
            default -> new Response(500, "");
        });

        SiegInventory inventory = new SiegInventoryReader(client, new NfseNacionalParser()).read(EMPRESA, OUTUBRO, SP);

        assertThat(inventory.completo()).isTrue();
        assertThat(inventory.contagemInformada()).isEqualTo(52);
        assertThat(inventory.xmlsRecebidos()).isEqualTo(52);
        assertThat(inventory.paginas()).isEqualTo(2);
        assertThat(inventory.notas()).hasSize(51);
        assertThat(inventory.foraDoEscopo()).hasSize(1);
        assertThat(requests).anySatisfy(r -> assertThat(r)
                .contains("baixar-xmls").contains("\"TipoXml\":3").contains("\"Take\":50")
                .contains("\"DataEmissaoInicio\":\"2026-10-01\"")
                .contains("\"DataEmissaoFim\":\"2026-10-31\"")
                .contains("\"CnpjEmit\":\"11222333000181\"").contains("\"BaixarEventos\":false"));
        assertThat(requests).noneMatch(r -> r.contains("enviar") || r.contains("send"));
        assertThat(pauses).contains(Duration.ofSeconds(31));
    }

    @Test
    void contagemDiferenteDoRecebidoTornaIncompleto() throws IOException {
        SiegClient client = start(exchange -> switch (route(exchange)) {
            case "contar-xmls" -> new Response(200, "{\"NFSe\":3}");
            case "baixar-xmls" -> new Response(200, "[\"" + Base64.getEncoder().encodeToString(
                    nfse(1, EMPRESA.value(), "2026-10-02T10:00:00-03:00")) + "\"]");
            default -> new Response(500, "");
        });

        SiegInventory inventory = new SiegInventoryReader(client, new NfseNacionalParser()).read(EMPRESA, OUTUBRO, SP);

        assertThat(inventory.completo()).isFalse();
        assertThat(inventory.motivoIncompleto()).isEqualTo("o SIEG contou 3 NFS-e e entregou 1 XMLs");
    }

    @Test
    void nenhumaNotaEh404ECompleto() throws IOException {
        SiegClient client = start(exchange -> switch (route(exchange)) {
            case "contar-xmls" -> new Response(200, "{\"NFSe\":0}");
            default -> new Response(404, "");
        });

        SiegInventory inventory = new SiegInventoryReader(client, new NfseNacionalParser()).read(EMPRESA, OUTUBRO, SP);

        assertThat(inventory.completo()).isTrue();
        assertThat(inventory.notas()).isEmpty();
    }

    @Test
    void xmlForaDoLayoutNacionalTornaIncompleto() throws IOException {
        String abrasf = Base64.getEncoder().encodeToString(
                "<CompNfse xmlns=\"http://www.abrasf.org.br/nfse.xsd\"/>".getBytes(StandardCharsets.UTF_8));
        SiegClient client = start(exchange -> switch (route(exchange)) {
            case "contar-xmls" -> new Response(200, "{\"NFSe\":1}");
            case "baixar-xmls" -> new Response(200, "{\"Xmls\":[\"" + abrasf + "\"]}");
            default -> new Response(500, "");
        });

        SiegInventory inventory = new SiegInventoryReader(client, new NfseNacionalParser()).read(EMPRESA, OUTUBRO, SP);

        assertThat(inventory.completo()).isFalse();
        assertThat(inventory.naoInterpretados()).hasSize(1);
        assertThat(inventory.motivoIncompleto()).contains("não puderam ser comparados");
    }

    @Test
    void falhaNaContagemOuNaPaginaTornaIncompleto() throws IOException {
        SiegClient client = start(exchange -> switch (route(exchange)) {
            case "contar-xmls" -> new Response(503, "");
            default -> new Response(500, "");
        });

        SiegInventory inventory = new SiegInventoryReader(client, new NfseNacionalParser()).read(EMPRESA, OUTUBRO, SP);

        assertThat(inventory.completo()).isFalse();
        assertThat(inventory.motivoIncompleto()).contains("contagem indisponível").contains("503");
    }

    @Test
    void erroNaPaginaTornaIncompleto() throws IOException {
        SiegClient client = start(exchange -> switch (route(exchange)) {
            case "contar-xmls" -> new Response(200, "{\"NFSe\":5}");
            default -> new Response(400, "{\"erro\":\"filtro inválido\"}");
        });

        SiegInventory inventory = new SiegInventoryReader(client, new NfseNacionalParser()).read(EMPRESA, OUTUBRO, SP);

        assertThat(inventory.motivoIncompleto()).contains("Skip 0").contains("HTTP 400").contains("filtro inválido");
    }

    @Test
    void renovaJwtUmaVezEmCasoDe401() throws IOException {
        int[] calls = {0};
        SiegClient client = start(exchange -> ++calls[0] == 1
                ? new Response(401, "")
                : new Response(200, "{\"NFSe\":7}"));

        assertThat(client.contarNfse(EMPRESA, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31))).isEqualTo(7);
        assertThat(requests.stream().filter(r -> r.contains("create-jwt")).count()).isEqualTo(2);
    }

    @Test
    void aguardaERepeteEm429() throws IOException {
        int[] calls = {0};
        SiegClient client = start(exchange -> ++calls[0] == 1
                ? new Response(429, "")
                : new Response(200, "{\"NFSe\":1}"));

        assertThat(client.contarNfse(EMPRESA, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31))).isEqualTo(1);
        assertThat(pauses).contains(Duration.ofSeconds(61));
    }

    @Test
    void contagemSemCampoNfseExplicaOsCamposRecebidos() throws IOException {
        SiegClient client = start(exchange -> new Response(200, "{\"Total\":1}"));

        assertThatThrownBy(() -> client.contarNfse(EMPRESA, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31)))
                .isInstanceOf(SiegException.class).hasMessageContaining("Total");
    }

    @Test
    void respostaQueParaNoMeioEstouraOPrazoEmVezDePrenderAAuditoria() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            exchange.sendResponseHeaders(200, 1000);
            exchange.getResponseBody().write("{\"Data\":".getBytes(StandardCharsets.UTF_8));
            exchange.getResponseBody().flush();
            try {
                Thread.sleep(Duration.ofSeconds(30));
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            exchange.close();
        });
        server.setExecutor(java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor());
        server.start();
        SiegClient client = new SiegClient(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/api/v1"),
                "chave-ficticia", HTTP11, Duration.ofSeconds(1), d -> { }, () -> now, CompressedPayloads.defaults());
        long inicio = System.nanoTime();

        assertThatThrownBy(() -> client.contarNfse(Cnpj.of("11222333000181"), LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30), false))
                .isInstanceOf(SiegException.class)
                .hasMessageContaining("não entregou a resposta inteira de create-jwt");
        assertThat(Duration.ofNanos(System.nanoTime() - inicio)).isLessThan(Duration.ofSeconds(10));
    }

    @Test
    void consultaPorChaveDevolveVazioEm404() throws IOException {
        SiegClient client = start(exchange -> new Response(404, ""));

        assertThat(client.baixarNfsePorChave(String.format("%050d", 1))).isEmpty();
        assertThat(requests).anySatisfy(r -> assertThat(r).contains("baixar-xml ").contains("ChaveXml"));
    }

    @Test
    void decodificaFormatosAceitos() throws IOException {
        SiegClient client = start(exchange -> new Response(500, ""));
        byte[] xml = nfse(1, EMPRESA.value(), "2026-10-02T10:00:00-03:00");

        assertThat(client.decodeXmls(xml)).hasSize(1);
        assertThat(client.decodeXmls(Base64.getDecoder().decode(zipBase64(List.of(xml, xml))))).hasSize(2);
        assertThat(client.decodeXmls(zipBase64(List.of(xml)).getBytes(StandardCharsets.UTF_8))).hasSize(1);
        assertThat(client.decodeXmls("{\"Data\":null}".getBytes(StandardCharsets.UTF_8))).isEmpty();
        assertThat(client.decodeXmls(new byte[0])).isEmpty();
        assertThatThrownBy(() -> client.decodeXmls("{\"Outro\":1}".getBytes(StandardCharsets.UTF_8)))
                .hasMessageContaining("Outro");
        assertThatThrownBy(() -> client.decodeXmls("[1]".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(SiegException.class);
        assertThatThrownBy(() -> client.decodeXmls("@@@".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(SiegException.class);
    }

    @Test
    void envelopeDoSiegEhDesembrulhado() throws IOException {
        String xml = new String(nfse(1, EMPRESA.value(), "2026-10-02T10:00:00-03:00"), StandardCharsets.UTF_8)
                .replace("\"", "\\\"");
        SiegClient client = start(exchange -> switch (route(exchange)) {
            case "contar-xmls" -> new Response(200, "{\"IsSuccess\":true,\"IsFailure\":false,\"Code\":null,"
                    + "\"StatusCode\":200,\"ErrorMessage\":null,\"Data\":{\"NFe\":0,\"NFSe\":1}}");
            case "baixar-xml" -> new Response(200, "{\"IsSuccess\":true,\"IsFailure\":false,\"Data\":\"" + xml + "\"}");
            default -> new Response(200, "{\"IsSuccess\":false,\"IsFailure\":true,\"Code\":\"X1\",\"StatusCode\":400,"
                    + "\"ErrorMessage\":\"periodo invalido\",\"Data\":null}");
        });
        LocalDate d = LocalDate.of(2026, 10, 1);

        assertThat(client.contarNfse(EMPRESA, d, d)).isEqualTo(1);
        assertThat(client.baixarNfsePorChave(String.format("%050d", 1))).hasSize(1);
        assertThatThrownBy(() -> client.baixarNfse(EMPRESA, d, d, 50, 0))
                .isInstanceOf(SiegException.class).hasMessageContaining("periodo invalido").hasMessageContaining("X1");
    }

    @Test
    void envelopeComFalha404EhVazio() throws IOException {
        SiegClient client = start(exchange -> new Response(200,
                "{\"IsSuccess\":false,\"IsFailure\":true,\"StatusCode\":404,\"ErrorMessage\":\"nada\",\"Data\":null}"));
        LocalDate d = LocalDate.of(2026, 10, 1);

        assertThat(client.contarNfse(EMPRESA, d, d)).isZero();
        assertThat(client.baixarNfse(EMPRESA, d, d, 50, 0)).isEmpty();
    }

    @Test
    void validacoes() throws IOException {
        SiegClient client = start(exchange -> new Response(500, ""));
        LocalDate d = LocalDate.of(2026, 10, 1);

        assertThatThrownBy(() -> client.baixarNfse(EMPRESA, d, d, 51, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.contarNfse(EMPRESA, d, d.minusDays(1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SiegClient(URI.create("http://sieg.test"), "k", HTTP11,
                Duration.ofSeconds(1), x -> { }, Instant::now, CompressedPayloads.defaults()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SiegClient(URI.create("https://sieg.test"), " ", HTTP11,
                Duration.ofSeconds(1), x -> { }, Instant::now, CompressedPayloads.defaults()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SiegClient(URI.create("https://sieg.test"), "k", HttpClient.newHttpClient(),
                Duration.ofSeconds(1), x -> { }, Instant::now, CompressedPayloads.defaults()))
                .hasMessageContaining("HTTP/1.1");
    }
}
