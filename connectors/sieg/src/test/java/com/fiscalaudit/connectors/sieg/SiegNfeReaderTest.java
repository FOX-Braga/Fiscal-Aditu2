package com.fiscalaudit.connectors.sieg;

import static org.assertj.core.api.Assertions.assertThat;

import com.fiscalaudit.fiscaldocuments.domain.ChaveNfe;
import com.fiscalaudit.fiscaldocuments.xml.CompressedPayloads;
import com.fiscalaudit.fiscaldocuments.xml.NfeParser;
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
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** SIEG simulado em 127.0.0.1 com NF-e fictícias. Nenhuma chamada ao serviço real. */
class SiegNfeReaderTest {

    private static final Cnpj EMPRESA = Cnpj.of("11222333000181");
    private static final String OUTRO = "44555666000110";
    private static final YearMonth NOVEMBRO = YearMonth.of(2026, 11);
    private static final LocalDate HOJE = LocalDate.of(2026, 12, 11);
    private static final String JWT = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ0ZXN0ZSJ9.c2lnbmF0dXJl";
    private static final HttpClient HTTP11 = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    private HttpServer server;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private Instant now = Instant.parse("2026-12-11T12:00:00Z");

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    static String chave(String emitente, long numero) {
        String base = "502611" + emitente + "55001" + String.format("%09d", numero) + "112345678";
        return base + ChaveNfe.digitoVerificador(base);
    }

    static byte[] nfe(String emitente, String destinatario, long numero, String dhEmi, String vNF) {
        String chave = chave(emitente, numero);
        return ("""
                <nfeProc xmlns="http://www.portalfiscal.inf.br/nfe" versao="4.00"><NFe><infNFe versao="4.00" Id="NFe%s">\
                <ide><mod>55</mod><serie>1</serie><nNF>%d</nNF><dhEmi>%s</dhEmi><tpNF>1</tpNF></ide>\
                <emit><CNPJ>%s</CNPJ><xNome>EMITENTE FICTICIO</xNome></emit><dest><CNPJ>%s</CNPJ></dest>\
                <total><ICMSTot><vNF>%s</vNF></ICMSTot></total></infNFe></NFe>\
                <protNFe><infProt><chNFe>%s</chNFe><cStat>100</cStat><nProt>1</nProt></infProt></protNFe></nfeProc>""")
                .formatted(chave, numero, dhEmi, emitente, destinatario, vNF, chave).getBytes(StandardCharsets.UTF_8);
    }

    static byte[] cancelamento(String chave, String tipo) {
        return ("""
                <procEventoNFe xmlns="http://www.portalfiscal.inf.br/nfe" versao="1.00"><evento><infEvento>\
                <chNFe>%s</chNFe><dhEvento>2026-11-12T10:00:00-04:00</dhEvento><tpEvento>%s</tpEvento><nSeqEvento>1</nSeqEvento>\
                <detEvento><descEvento>Cancelamento</descEvento></detEvento></infEvento></evento>\
                <retEvento><infEvento><cStat>135</cStat><chNFe>%s</chNFe><nProt>2</nProt></infEvento></retEvento></procEventoNFe>""")
                .formatted(chave, tipo, chave).getBytes(StandardCharsets.UTF_8);
    }

    static byte[] zip(List<byte[]> files) {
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
        return out.toByteArray();
    }

    record Response(int status, byte[] body) {
        static Response json(String text) {
            return new Response(200, text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String route(HttpExchange exchange) {
        String path = exchange.getRequestURI().getPath();
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private SiegClient start(Function<String, Response> handler) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String route = route(exchange);
            requests.add(route + " " + body);
            Response response = route.equals("create-jwt") ? Response.json("\"" + JWT + "\"") : handler.apply(route + " " + body);
            exchange.sendResponseHeaders(response.status(), response.body().length == 0 ? -1 : response.body().length);
            if (response.body().length > 0) exchange.getResponseBody().write(response.body());
            exchange.close();
        });
        server.start();
        URI base = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/api/v1");
        return new SiegClient(base, "chave-ficticia", HTTP11, Duration.ofSeconds(5), d -> now = now.plus(d), () -> now,
                CompressedPayloads.defaults());
    }

    @Test
    void emitidasComZipBinarioEventosDeCancelamentoESeparacaoDoEscopo() throws IOException {
        byte[] n1 = nfe(EMPRESA.value(), OUTRO, 1, "2026-11-05T10:00:00-04:00", "100.10");
        byte[] n2 = nfe(EMPRESA.value(), OUTRO, 2, "2026-11-30T23:30:00-04:00", "200.20");
        byte[] deOutro = nfe(OUTRO, EMPRESA.value(), 3, "2026-11-06T10:00:00-04:00", "5.00");
        byte[] foraDoMes = nfe(EMPRESA.value(), OUTRO, 4, "2026-12-01T00:30:00-04:00", "7.00");
        SiegClient client = start(request -> {
            if (request.startsWith("contar-xmls")) return Response.json("{\"NFe\":5,\"NFSe\":0}");
            if (request.startsWith("baixar-xmls")) return new Response(200, zip(List.of(n1, n2, deOutro, foraDoMes, n1)));
            if (request.startsWith("baixar-eventos") && request.contains("\"TipoEvento\":110111")) {
                return Response.json("\"" + java.util.Base64.getEncoder().encodeToString(zip(List.of(
                        cancelamento(chave(EMPRESA.value(), 1), "110111"),
                        cancelamento(chave(OUTRO, 99), "110111")))) + "\"");
            }
            return new Response(404, new byte[0]);
        });

        SiegNfeInventory inventory = new SiegNfeReader(client, new NfeParser()).read(EMPRESA, NOVEMBRO, false, HOJE);

        assertThat(inventory.completo()).isTrue();
        assertThat(inventory.contagemInformada()).isEqualTo(5);
        assertThat(inventory.xmlsRecebidos()).isEqualTo(5);
        assertThat(inventory.notas()).extracting(n -> n.numero()).containsExactly(1L, 2L);
        assertThat(inventory.duplicadas()).containsExactly(chave(EMPRESA.value(), 1));
        assertThat(inventory.foraDoEscopo()).hasSize(2);
        assertThat(inventory.eventosCompletos()).isTrue();
        assertThat(inventory.eventos()).singleElement().satisfies(e -> {
            assertThat(e.chave().valor()).isEqualTo(chave(EMPRESA.value(), 1));
            assertThat(e.cancelamentoRegistrado()).isTrue();
        });
        String baixar = requests.stream().filter(r -> r.startsWith("baixar-xmls")).findFirst().orElseThrow();
        assertThat(baixar).contains("\"TipoXml\":1", "\"CnpjEmit\":\"" + EMPRESA.value() + "\"",
                "\"DataEmissaoInicio\":\"2026-11-01T00:00:00.000\"", "\"DataEmissaoFim\":\"2026-11-30T23:59:59.999\"",
                "\"BaixarEventos\":false");
        assertThat(requests).filteredOn(r -> r.startsWith("baixar-eventos")).hasSize(2)
                .allSatisfy(r -> assertThat(r).contains("\"DataFimEvento\":\"2026-12-11T23:59:59.999\""));
        assertThat(requests).noneMatch(r -> r.startsWith("enviar") || r.startsWith("manifestar"));
    }

    @Test
    void recebidasFiltramPeloDestinatario() throws IOException {
        byte[] recebida = nfe(OUTRO, EMPRESA.value(), 8, "2026-11-05T10:00:00-04:00", "50.00");
        SiegClient client = start(request -> request.startsWith("contar-xmls") ? Response.json("{\"NFe\":1}")
                : request.startsWith("baixar-xmls") ? new Response(200, zip(List.of(recebida))) : new Response(404, new byte[0]));

        SiegNfeInventory inventory = new SiegNfeReader(client, new NfeParser()).read(EMPRESA, NOVEMBRO, true, HOJE);

        assertThat(inventory.completo()).isTrue();
        assertThat(inventory.notas()).singleElement().satisfies(n -> assertThat(n.emitente()).isEqualTo(OUTRO));
        assertThat(requests).filteredOn(r -> r.startsWith("baixar-xmls") || r.startsWith("baixar-eventos"))
                .allSatisfy(r -> assertThat(r).contains("\"CnpjDest\":\"" + EMPRESA.value() + "\"").doesNotContain("CnpjEmit"));
    }

    @Test
    void contagemDiferenteDosXmlsRecebidosDeixaOInventarioIncompleto() throws IOException {
        SiegClient client = start(request -> request.startsWith("contar-xmls") ? Response.json("{\"NFe\":3}")
                : request.startsWith("baixar-xmls") ? new Response(200, zip(List.of(nfe(EMPRESA.value(), OUTRO, 1,
                        "2026-11-05T10:00:00-04:00", "1.00")))) : new Response(404, new byte[0]));

        SiegNfeInventory inventory = new SiegNfeReader(client, new NfeParser()).read(EMPRESA, NOVEMBRO, false, HOJE);

        assertThat(inventory.completo()).isFalse();
        assertThat(inventory.motivoIncompleto()).contains("contou 3 NF-e e entregou 1");
    }

    @Test
    void falhaNosEventosNaoEscondeAsNotasMasFicaRegistrada() throws IOException {
        SiegClient client = start(request -> request.startsWith("contar-xmls") ? Response.json("{\"NFe\":1}")
                : request.startsWith("baixar-xmls") ? new Response(200, zip(List.of(nfe(EMPRESA.value(), OUTRO, 1,
                        "2026-11-05T10:00:00-04:00", "1.00"))))
                : new Response(500, "erro".getBytes(StandardCharsets.UTF_8)));

        SiegNfeInventory inventory = new SiegNfeReader(client, new NfeParser()).read(EMPRESA, NOVEMBRO, false, HOJE);

        assertThat(inventory.completo()).isTrue();
        assertThat(inventory.eventosCompletos()).isFalse();
        assertThat(inventory.motivoEventos()).contains("HTTP 500");
    }

    @Test
    void contagemIndisponivelNaoBaixaNada() throws IOException {
        SiegClient client = start(request -> new Response(503, new byte[0]));

        SiegNfeInventory inventory = new SiegNfeReader(client, new NfeParser()).read(EMPRESA, NOVEMBRO, false, HOJE);

        assertThat(inventory.completo()).isFalse();
        assertThat(inventory.motivoIncompleto()).startsWith("contagem indisponível");
        assertThat(requests).noneMatch(r -> r.startsWith("baixar"));
    }
}
