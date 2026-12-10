package com.fiscalaudit.worker.reconcile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fiscalaudit.connectors.adn.AdnInventoryReader;
import com.fiscalaudit.connectors.adn.DistributedDocument;
import com.fiscalaudit.fiscaldocuments.xml.CompressedPayloads;
import com.fiscalaudit.fiscaldocuments.xml.NfseNacionalParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Dados fictícios. */
class AdnQueueFilesTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final CompressedPayloads PAYLOADS = CompressedPayloads.defaults();

    static byte[] nfse(int seq) {
        return ("<NFSe versao=\"1.02\" xmlns=\"http://www.sped.fazenda.gov.br/nfse\"><infNFSe Id=\"NFS"
                + "0".repeat(44) + seq + "ABCD1\"><nNFSe>" + seq + "</nNFSe><cStat>100</cStat>"
                + "<DPS versao=\"1.02\"><infDPS Id=\"D\"><dhEmi>2026-11-06T10:00:00-03:00</dhEmi>"
                + "<dCompet>2026-11-01</dCompet><prest><CNPJ>11222333000181</CNPJ></prest>"
                + "<toma><CNPJ>44555666000110</CNPJ></toma><valores><vServPrest><vServ>490.00</vServ></vServPrest>"
                + "</valores></infDPS></DPS></infNFSe></NFSe>").getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void novosGravaDocumentoComCamposDeFiltroXmlOriginalEMarcaDePagina(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("adn-novos.jsonl");
        byte[] xml = nfse(7);
        var doc = new DistributedDocument(41, "envelope", "NFSE", null, "2026-11-06T10:01:00", xml);
        try (var novos = new AdnQueueFiles.Novos(file)) {
            novos.documento(doc, new NfseNacionalParser().parse(xml), null);
            novos.documento(new DistributedDocument(42, "c".repeat(50), "EVENTO", "CANCELAMENTO", null, null), null, null);
            novos.documento(new DistributedDocument(43, "y", "NFSE", null, null, "<lixo".getBytes()), null, "ilegível");
            novos.pagina(43);
        }

        List<JsonNode> lines = Files.readAllLines(file).stream().map(JSON::readTree).toList();

        assertThat(lines).hasSize(4);
        JsonNode nota = lines.get(0);
        assertThat(nota.path("categoria").asString()).isEqualTo("NFSE");
        assertThat(nota.path("legivel").asBoolean()).isTrue();
        assertThat(nota.path("chave").asString()).endsWith("7ABCD1").hasSize(50);
        assertThat(nota.path("competencia").asString()).isEqualTo("2026-11-01");
        assertThat(nota.path("emissao").asString()).isEqualTo("2026-11-06T10:00-03:00");
        assertThat(nota.path("sha256").asString()).isEqualTo(NfseNacionalParser.sha256(xml));
        assertThat(PAYLOADS.gunzip(Base64.getDecoder().decode(nota.path("xmlGzip").asString()))).isEqualTo(xml);
        assertThat(lines.get(1).path("categoria").asString()).isEqualTo("CANCELAMENTO");
        assertThat(lines.get(1).has("xmlGzip")).isFalse();
        assertThat(lines.get(2).path("legivel").asBoolean()).isFalse();
        assertThat(lines.get(2).path("erro").asString()).isEqualTo("ilegível");
        assertThat(lines.get(3).path("tipo").asString()).isEqualTo("pagina");
        assertThat(lines.get(3).path("ultimoNsu").asLong()).isEqualTo(43);
    }

    @Test
    void baseDevolveCursorDocumentosEPendentes(@TempDir Path dir) throws Exception {
        byte[] xml = nfse(3);
        String gz = Base64.getEncoder().encodeToString(AdnQueueFiles.gzip(xml));
        Path file = dir.resolve("adn-base.jsonl");
        Files.writeString(file, """
                {"tipo":"cursor","ultimoNsu":120}
                {"tipo":"documento","nsu":10,"chave":"k","tipoDocumento":"NFSE","xmlGzip":"%s","pendente":false}
                {"tipo":"documento","nsu":11,"chave":"%s","tipoDocumento":"EVENTO","tipoEvento":"CANCELAMENTO","xmlGzip":null}
                {"tipo":"documento","nsu":12,"chave":"y","tipoDocumento":"NFSE","xmlGzip":"%s","pendente":true}
                """.formatted(gz, "c".repeat(50), gz));

        AdnInventoryReader.Base base = AdnQueueFiles.readBase(file, PAYLOADS);

        assertThat(base.ultimoNsu()).isEqualTo(120);
        assertThat(base.documentos()).extracting(DistributedDocument::nsu).containsExactly(10L, 11L, 12L);
        assertThat(base.documentos().get(0).xml()).isEqualTo(xml);
        assertThat(base.documentos().get(1).isCancelamento()).isTrue();
        assertThat(base.pendentesDeLeitura()).containsExactly(12L);
    }

    @Test
    void baseAusenteEhFilaInteiraESemCursorEhRecusada(@TempDir Path dir) throws Exception {
        assertThat(AdnQueueFiles.readBase(dir.resolve("nao-existe.jsonl"), PAYLOADS).ultimoNsu()).isZero();
        Path file = dir.resolve("adn-base.jsonl");
        Files.writeString(file, "{\"tipo\":\"documento\",\"nsu\":10,\"tipoDocumento\":\"NFSE\"}\n");

        assertThatThrownBy(() -> AdnQueueFiles.readBase(file, PAYLOADS)).hasMessageContaining("cursor");
    }
}
