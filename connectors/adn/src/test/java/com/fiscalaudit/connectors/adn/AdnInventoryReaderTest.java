package com.fiscalaudit.connectors.adn;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fiscalaudit.fiscaldocuments.xml.CompressedPayloads;
import com.fiscalaudit.fiscaldocuments.xml.NfseNacionalParser;
import com.fiscalaudit.shared.Cnpj;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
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
    void xmlIlegivelFicaRegistradoSemDerrubarALeitura() {
        List<DistributionPage> pages = new ArrayList<>(List.of(
                page(new DistributedDocument(1, "x", "NFSE", null, null, "<lixo".getBytes(StandardCharsets.UTF_8)),
                        new DistributedDocument(2, "y", "NFSE", null, null, null)),
                end()));

        AdnInventory inventory = reader((nsu, cnpj, lote) -> pages.remove(0), 10).read(EMPRESA, OUTUBRO, SP, 0);

        assertThat(inventory.completo()).isTrue();
        assertThat(inventory.naoInterpretados()).hasSize(2);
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
