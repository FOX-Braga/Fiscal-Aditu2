package com.fiscalaudit.connectors.adn;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fiscalaudit.fiscaldocuments.xml.CompressedPayloads;
import com.fiscalaudit.fiscaldocuments.xml.NfseNacionalParser;
import com.fiscalaudit.shared.Cnpj;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;

/** Dados fictícios. Nenhuma chamada de rede. */
class AdnInventoryReaderTest {

    private static final Cnpj EMPRESA = Cnpj.of("11222333000181");
    private static final ZoneId SP = ZoneId.of("America/Sao_Paulo");
    private static final YearMonth OUTUBRO = YearMonth.of(2026, 10);

    static byte[] nfse(int seq, String prestador, String dhEmi, String vServ) {
        return ("""
                <NFSe versao="1.00" xmlns="http://www.sped.fazenda.gov.br/nfse"><infNFSe Id="NFS%050d">\
                <nNFSe>%d</nNFSe><cStat>100</cStat><valores><vLiq>%s</vLiq></valores>\
                <DPS versao="1.00"><infDPS Id="D"><dhEmi>%s</dhEmi><dCompet>2026-10-01</dCompet>\
                <prest><CNPJ>%s</CNPJ></prest><toma><CNPJ>44555666000110</CNPJ></toma>\
                <valores><vServPrest><vServ>%s</vServ></vServPrest></valores></infDPS></DPS></infNFSe></NFSe>""")
                .formatted(seq, seq, vServ, dhEmi, prestador, vServ).getBytes(StandardCharsets.UTF_8);
    }

    static DistributedDocument nota(long nsu, int seq, String prestador, String dhEmi) {
        return new DistributedDocument(nsu, String.format("%050d", seq), "NFSE", null, "2026-10-20T10:00:00",
                nfse(seq, prestador, dhEmi, "100.00"));
    }

    static DistributionPage page(DistributedDocument... docs) {
        return new DistributionPage(200, DistributionPage.DOCUMENTOS_LOCALIZADOS, "Procuracao", "PRODUCAO",
                List.of(docs), List.of());
    }

    static DistributionPage end() {
        return new DistributionPage(404, DistributionPage.NENHUM_DOCUMENTO_LOCALIZADO, null, "PRODUCAO", List.of(),
                List.of("E2220: Nenhum documento localizado"));
    }

    private static AdnInventoryReader reader(DistributionSource source, int maxPages) {
        return new AdnInventoryReader(source, new NfseNacionalParser(), d -> { }, Duration.ZERO, maxPages);
    }

    @Test
    void leAteOFimDaFilaEFiltraEmpresaEMes() {
        List<Long> nsus = new ArrayList<>();
        List<DistributionPage> pages = new ArrayList<>(List.of(
                page(nota(1, 1, EMPRESA.value(), "2026-09-30T23:59:00-03:00"),
                        nota(2, 2, EMPRESA.value(), "2026-10-01T00:10:00-03:00")),
                page(nota(3, 3, "44555666000110", "2026-10-05T10:00:00-03:00"),
                        new DistributedDocument(4, String.format("%050d", 2), "EVENTO", "CANCELAMENTO", null, null),
                        nota(5, 5, EMPRESA.value(), "2026-10-31T23:00:00-03:00"),
                        nota(6, 6, EMPRESA.value(), "2026-11-01T02:30:00Z")),
                end()));
        DistributionSource source = (nsu, cnpj, lote) -> {
            assertThat(cnpj).isEqualTo(EMPRESA);
            assertThat(lote).isTrue();
            nsus.add(nsu);
            return pages.remove(0);
        };

        AdnInventory inventory = reader(source, 10).read(EMPRESA, OUTUBRO, SP, 0);

        assertThat(inventory.completo()).isTrue();
        assertThat(nsus).containsExactly(0L, 2L, 6L);
        // A nota 6 foi emitida em 01/11 às 02:30 UTC, ou seja, 31/10 às 23:30 em São Paulo.
        assertThat(inventory.notas()).extracting(n -> n.numero()).containsExactly("2", "5", "6");
        assertThat(inventory.chavesCanceladas()).containsExactly(String.format("%050d", 2));
        assertThat(inventory.paginas()).isEqualTo(3);
        assertThat(inventory.documentosLidos()).isEqualTo(6);
        assertThat(inventory.ultimoNsu()).isEqualTo(6);
        assertThat(inventory.tipoConsulta()).isEqualTo("Procuracao");
    }

    @Test
    void rejeicaoSemCodigoTornaInventarioIncompleto() {
        DistributionSource source = (nsu, cnpj, lote) -> new DistributionPage(400, "REJEICAO", "InscricaoCertificado",
                "PRODUCAO", List.of(), List.of());

        AdnInventory inventory = reader(source, 10).read(EMPRESA, OUTUBRO, SP, 0);

        assertThat(inventory.completo()).isFalse();
        assertThat(inventory.motivoIncompleto()).contains("REJEICAO").contains("sem código de erro");
    }

    @Test
    void rejeicaoComCodigoMostraOErro() {
        DistributionSource source = (nsu, cnpj, lote) -> new DistributionPage(400, "REJEICAO", null, "PRODUCAO",
                List.of(), List.of("E2245: Não há procuração"));

        assertThat(reader(source, 10).read(EMPRESA, OUTUBRO, SP, 0).motivoIncompleto()).contains("E2245");
    }

    @Test
    void falhaDeRedeTornaInventarioIncompleto() {
        DistributionSource source = (nsu, cnpj, lote) -> {
            throw new AdnUnavailableException("O ADN respondeu HTTP 503.");
        };

        AdnInventory inventory = reader(source, 10).read(EMPRESA, OUTUBRO, SP, 0);

        assertThat(inventory.completo()).isFalse();
        assertThat(inventory.motivoIncompleto()).contains("503");
    }

    @Test
    void falhaTransitoriaERepetidaComBackoffEALeituraContinua() {
        // Regressão de 10/12/2026: o ADN fechou a conexão sem resposta no NSU 0; a mesma consulta funcionou depois.
        List<Long> nsus = new ArrayList<>();
        List<Duration> pausas = new ArrayList<>();
        int[] falhas = {2};
        DistributionSource source = (nsu, cnpj, lote) -> {
            nsus.add(nsu);
            if (falhas[0]-- > 0) {
                throw AdnUnavailableException.transitoria(
                        "Falha de comunicação com o ADN: IOException - HTTP/1.1 header parser received no bytes", null);
            }
            return nsu == 0 ? page(nota(1, 1, EMPRESA.value(), "2026-10-10T10:00:00-03:00")) : end();
        };

        AdnInventory inventory = new AdnInventoryReader(source, new NfseNacionalParser(), pausas::add,
                Duration.ZERO, 10).read(EMPRESA, OUTUBRO, SP, 0);

        assertThat(inventory.completo()).isTrue();
        assertThat(inventory.notas()).hasSize(1);
        assertThat(nsus).containsExactly(0L, 0L, 0L, 1L);
        assertThat(pausas.get(0)).isBetween(Duration.ofSeconds(2), Duration.ofSeconds(3));
        assertThat(pausas.get(1)).isBetween(Duration.ofSeconds(4), Duration.ofSeconds(6));
    }

    @Test
    void falhaTransitoriaPersistenteEncerraComoIncompletoSemRepetirParaSempre() {
        int[] chamadas = {0};
        DistributionSource source = (nsu, cnpj, lote) -> {
            chamadas[0]++;
            throw AdnUnavailableException.transitoria("O ADN respondeu HTTP 503.", null);
        };

        AdnInventory inventory = reader(source, 10).read(EMPRESA, OUTUBRO, SP, 0);

        assertThat(inventory.completo()).isFalse();
        assertThat(chamadas[0]).isEqualTo(AdnInventoryReader.MAX_TENTATIVAS);
        assertThat(inventory.motivoIncompleto()).contains("503").contains("após 4 tentativas");
    }

    @Test
    void falhaNaoTransitoriaNaoERepetida() {
        int[] chamadas = {0};
        DistributionSource source = (nsu, cnpj, lote) -> {
            chamadas[0]++;
            throw new AdnUnavailableException("O ADN respondeu HTTP 401.");
        };

        AdnInventory inventory = reader(source, 10).read(EMPRESA, OUTUBRO, SP, 0);

        assertThat(chamadas[0]).isEqualTo(1);
        assertThat(inventory.motivoIncompleto()).contains("401").doesNotContain("tentativas");
    }

    @Test
    void interrupcaoDuranteARetentativaEncerraComoIncompleto() {
        AdnInventoryReader interrupted = new AdnInventoryReader((nsu, cnpj, lote) -> {
            throw AdnUnavailableException.transitoria("timeout", null);
        }, new NfseNacionalParser(), d -> {
            throw new InterruptedException();
        }, Duration.ZERO, 10);

        AdnInventory inventory = interrupted.read(EMPRESA, OUTUBRO, SP, 0);
        Thread.interrupted();

        assertThat(inventory.completo()).isFalse();
        assertThat(inventory.motivoIncompleto()).contains("interrompida no NSU 0");
    }

    @Test
    void conexaoEncerradaSemRespostaEClassificadaComoTransitoria() throws IOException {
        // Servidor local que aceita e fecha a conexão sem responder, como o ADN fez em 10/12/2026.
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread closer = Thread.ofVirtual().start(() -> {
                try (Socket socket = server.accept()) {
                    socket.setSoLinger(true, 0);
                } catch (IOException ignored) {
                    // O teste avalia apenas a exceção do cliente.
                }
            });
            AdnDistributionClient client = new AdnDistributionClient(
                    URI.create("https://127.0.0.1:" + server.getLocalPort() + "/contribuintes"),
                    HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build(), Duration.ofSeconds(5),
                    CompressedPayloads.defaults());

            assertThatThrownBy(() -> client.fetch(0, EMPRESA, true))
                    .isInstanceOfSatisfying(AdnUnavailableException.class, e -> assertThat(e.transitoria()).isTrue())
                    .hasMessageStartingWith("Falha de comunicação com o ADN");
            closer.interrupt();
        }
    }

    @Test
    void corpoQueParaNoMeioEstouraOPrazoEmVezDePrenderOWorker() throws Exception {
        // Como o ADN em 10/12/2026: cabeçalhos enviados, corpo interrompido, conexão aberta.
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread stalled = Thread.ofVirtual().start(() -> {
                try (Socket socket = server.accept()) {
                    socket.getInputStream().read(new byte[4096]);
                    socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n"
                            + "Content-Length: 1000\r\n\r\n{\"StatusProcessamento\":").getBytes(StandardCharsets.US_ASCII));
                    socket.getOutputStream().flush();
                    Thread.sleep(Duration.ofMinutes(1));
                } catch (IOException | InterruptedException ignored) {
                    // O teste avalia apenas o cliente.
                }
            });
            HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                    .connectTimeout(Duration.ofSeconds(5)).build();
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.getLocalPort() + "/DFe/0"))
                    .timeout(Duration.ofSeconds(1)).GET().build();
            long inicio = System.nanoTime();

            assertThatThrownBy(() -> AdnDistributionClient.sendWithin(http, request, Duration.ofSeconds(1)))
                    .isInstanceOf(HttpTimeoutException.class)
                    .hasMessageContaining("não chegou inteira");
            assertThat(Duration.ofNanos(System.nanoTime() - inicio)).isLessThan(Duration.ofSeconds(10));
            stalled.interrupt();
        }
    }

    /** Registra o que a leitura mandou guardar, na ordem. */
    static final class Gravados implements AdnInventoryReader.Destino {
        final List<String> eventos = new ArrayList<>();

        @Override
        public void documento(DistributedDocument doc, com.fiscalaudit.fiscaldocuments.domain.NfseDocument nota,
                String erro) {
            eventos.add("doc " + doc.nsu() + (nota != null ? " lida" : erro != null ? " ilegivel" : " evento"));
        }

        @Override
        public void pagina(long ultimoNsu) {
            eventos.add("pagina " + ultimoNsu);
        }
    }

    @Test
    void continuaDoCursorJuntandoABaseSemRegravarOQueJaEstavaGuardado() {
        List<Long> pedidos = new ArrayList<>();
        List<DistributionPage> pages = new ArrayList<>(List.of(
                page(nota(41, 3, EMPRESA.value(), "2026-10-12T10:00:00-03:00"),
                        new DistributedDocument(42, String.format("%050d", 1), "EVENTO", "CANCELAMENTO", null, null)),
                end()));
        var base = new AdnInventoryReader.Base(40, List.of(nota(10, 1, EMPRESA.value(), "2026-10-02T10:00:00-03:00"),
                nota(20, 2, EMPRESA.value(), "2026-10-05T10:00:00-03:00")), java.util.Set.of());
        Gravados gravados = new Gravados();

        AdnInventory inventory = reader((nsu, cnpj, lote) -> {
            pedidos.add(nsu);
            return pages.remove(0);
        }, 10).read(EMPRESA, OUTUBRO, SP, com.fiscalaudit.fiscaldocuments.domain.NfseScope.EMITIDAS_POR_EMISSAO, base,
                gravados);

        assertThat(pedidos).containsExactly(40L, 42L);
        assertThat(inventory.completo()).isTrue();
        assertThat(inventory.notas()).extracting(n -> n.numero()).containsExactly("1", "2", "3");
        assertThat(inventory.chavesCanceladas()).containsExactly(String.format("%050d", 1));
        assertThat(inventory.nsuInicial()).isEqualTo(40);
        assertThat(inventory.documentosDaBase()).isEqualTo(2);
        assertThat(inventory.documentosLidos()).isEqualTo(2);
        assertThat(inventory.ultimoNsu()).isEqualTo(42);
        assertThat(gravados.eventos).containsExactly("doc 41 lida", "doc 42 evento", "pagina 42");
    }

    @Test
    void falhaNoMeioSoMarcaAsPaginasCompletas() {
        List<DistributionPage> pages = new ArrayList<>(List.of(
                page(nota(1, 1, EMPRESA.value(), "2026-10-02T10:00:00-03:00")),
                page(nota(2, 2, EMPRESA.value(), "2026-10-03T10:00:00-03:00"))));
        Gravados gravados = new Gravados();

        AdnInventory inventory = reader((nsu, cnpj, lote) -> {
            if (pages.isEmpty()) {
                throw new AdnUnavailableException("O ADN respondeu HTTP 403.");
            }
            return pages.remove(0);
        }, 10).read(EMPRESA, OUTUBRO, SP, com.fiscalaudit.fiscaldocuments.domain.NfseScope.EMITIDAS_POR_EMISSAO,
                AdnInventoryReader.Base.VAZIA, gravados);

        assertThat(inventory.completo()).isFalse();
        assertThat(gravados.eventos).containsExactly("doc 1 lida", "pagina 1", "doc 2 lida", "pagina 2");
    }

    @Test
    void pendenteDaBaseQueAgoraPodeSerLidaEhRegravadaEOInventarioFicaCompleto() {
        var base = new AdnInventoryReader.Base(5, List.of(nota(5, 7, EMPRESA.value(), "2026-10-02T10:00:00-03:00")),
                java.util.Set.of(5L));
        Gravados gravados = new Gravados();

        AdnInventory inventory = reader((nsu, cnpj, lote) -> end(), 10).read(EMPRESA, OUTUBRO, SP,
                com.fiscalaudit.fiscaldocuments.domain.NfseScope.EMITIDAS_POR_EMISSAO, base, gravados);

        assertThat(inventory.completo()).isTrue();
        assertThat(inventory.notas()).hasSize(1);
        assertThat(gravados.eventos).containsExactly("doc 5 lida");
    }

    @Test
    void pendenteDaBaseAindaIlegivelMantemAAuditoriaInconclusiva() {
        var base = new AdnInventoryReader.Base(5, List.of(new DistributedDocument(5, "x", "NFSE", null, null,
                "<lixo".getBytes(StandardCharsets.UTF_8))), java.util.Set.of(5L));
        Gravados gravados = new Gravados();

        AdnInventory inventory = reader((nsu, cnpj, lote) -> end(), 10).read(EMPRESA, OUTUBRO, SP,
                com.fiscalaudit.fiscaldocuments.domain.NfseScope.EMITIDAS_POR_EMISSAO, base, gravados);

        assertThat(inventory.completo()).isFalse();
        assertThat(inventory.motivoIncompleto()).contains("NSU 5");
        assertThat(gravados.eventos).isEmpty();
    }

    @Test
    void esperaCresceExponencialmenteComJitterLimitado() {
        for (int i = 0; i < 50; i++) {
            assertThat(AdnInventoryReader.espera(1)).isBetween(Duration.ofSeconds(2), Duration.ofSeconds(3));
            assertThat(AdnInventoryReader.espera(3)).isBetween(Duration.ofSeconds(8), Duration.ofSeconds(12));
        }
    }

    @Test
    void limiteDePaginasTornaInventarioIncompleto() {
        long[] next = {0};
        DistributionSource source = (nsu, cnpj, lote) -> page(nota(++next[0], (int) next[0], EMPRESA.value(),
                "2026-10-10T10:00:00-03:00"));

        AdnInventory inventory = reader(source, 3).read(EMPRESA, OUTUBRO, SP, 0);

        assertThat(inventory.completo()).isFalse();
        assertThat(inventory.motivoIncompleto()).contains("limite de 3 páginas");
        assertThat(inventory.notas()).hasSize(3);
    }

    @Test
    void nsuQueNaoAvancaInterrompeALeitura() {
        DistributionSource source = (nsu, cnpj, lote) -> page(nota(5, 1, EMPRESA.value(), "2026-10-10T10:00:00-03:00"));

        AdnInventory inventory = reader(source, 10).read(EMPRESA, OUTUBRO, SP, 5);

        assertThat(inventory.motivoIncompleto()).contains("não avançou");
    }

    @Test
    void xmlIlegivelLeAFilaAteOFimMasDeixaOInventarioIncompleto() {
        List<DistributionPage> pages = new ArrayList<>(List.of(
                page(new DistributedDocument(1, "x", "NFSE", null, null, "<lixo".getBytes(StandardCharsets.UTF_8)),
                        new DistributedDocument(2, "y", "NFSE", null, null, null)),
                end()));

        AdnInventory inventory = reader((nsu, cnpj, lote) -> pages.remove(0), 10).read(EMPRESA, OUTUBRO, SP, 0);

        assertThat(inventory.completo()).isFalse();
        assertThat(inventory.motivoIncompleto()).startsWith("2 NFS-e da fila do ADN não puderam ser lidas");
        assertThat(inventory.naoInterpretados()).hasSize(2);
        assertThat(inventory.ultimoNsu()).isEqualTo(2);
    }

    @Test
    void interrupcaoDuranteAPausaEncerraComoIncompleto() {
        AdnInventoryReader interrupted = new AdnInventoryReader(
                (nsu, cnpj, lote) -> page(nota(nsu + 1, 1, EMPRESA.value(), "2026-10-10T10:00:00-03:00")),
                new NfseNacionalParser(), d -> {
                    throw new InterruptedException();
                }, Duration.ofSeconds(1), 10);

        AdnInventory inventory = interrupted.read(EMPRESA, OUTUBRO, SP, 0);
        Thread.interrupted();

        assertThat(inventory.motivoIncompleto()).contains("interrompida");
    }

    @Test
    void clienteInterpretaRespostaOficialComXmlCompactado() {
        AdnDistributionClient client = new AdnDistributionClient(URI.create("https://adn.test/contribuintes"),
                HttpClient.newHttpClient(), Duration.ofSeconds(1), CompressedPayloads.defaults());
        String xml = Base64.getEncoder().encodeToString(gzip(nfse(9, EMPRESA.value(), "2026-10-02T09:00:00-03:00", "50.00")));
        String body = """
                {"TipoConsulta":"Procuracao","StatusProcessamento":"DOCUMENTOS_LOCALIZADOS","LoteDFe":[
                {"NSU":9,"ChaveAcesso":"%050d","TipoDocumento":"NFSE","TipoEvento":null,"ArquivoXml":"%s",
                 "DataHoraGeracao":"2026-10-02T09:01:00"}],"Alertas":[],"Erros":[],"TipoAmbiente":"PRODUCAO"}
                """.formatted(9, xml);

        DistributionPage page = client.parse(200, body);

        assertThat(page.documentos()).hasSize(1);
        assertThat(page.documentos().get(0).nsu()).isEqualTo(9);
        assertThat(new NfseNacionalParser().parse(page.documentos().get(0).xml()).numero()).isEqualTo("9");
        assertThat(page.tipoConsulta()).isEqualTo("Procuracao");
    }

    @Test
    void clienteInterpretaErros() {
        AdnDistributionClient client = new AdnDistributionClient(URI.create("https://adn.test/contribuintes/"),
                HttpClient.newHttpClient(), Duration.ofSeconds(1), CompressedPayloads.defaults());

        DistributionPage page = client.parse(400, """
                {"StatusProcessamento":"REJEICAO","LoteDFe":[],"Erros":[{"Codigo":"E2245","Descricao":"Sem procuração",
                "Complemento":"x"}]}""");

        assertThat(page.erros()).containsExactly("E2245: Sem procuração (x)");
        assertThatThrownBy(() -> client.parse(502, "<html>")).isInstanceOf(AdnUnavailableException.class);
        assertThatThrownBy(() -> client.parse(200, "[]")).isInstanceOf(AdnUnavailableException.class);
    }

    @Test
    void clienteExigeHttps() {
        assertThatThrownBy(() -> new AdnDistributionClient(URI.create("http://adn.test"), HttpClient.newHttpClient(),
                Duration.ofSeconds(1), CompressedPayloads.defaults())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void cancelamentoIndeferidoNaoCancela() {
        assertThat(new DistributedDocument(1, "k", "EVENTO", "CANCELAMENTO_INDEFERIDO_ANALISE_FISCAL", null, null)
                .isCancelamento()).isFalse();
        assertThat(new DistributedDocument(1, "k", "EVENTO", "CANCELAMENTO_POR_SUBSTITUICAO", null, null)
                .isCancelamento()).isTrue();
    }

    private static byte[] gzip(byte[] content) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(content);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }
}
