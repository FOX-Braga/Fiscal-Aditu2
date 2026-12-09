package com.fiscalaudit.api.access;

import static org.assertj.core.api.Assertions.assertThat;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** Dados fictícios. */
class AuditReportPdfTest {

    private final JsonMapper json = JsonMapper.builder().build();

    private String note(int n, String situacao) {
        return """
                {"chave":"%050d","numero":"%d","emissao":"2026-10-02","valorServico":"1569.40","valorLiquido":"1500.00",
                 "tomador":"11222333000181","canceladaNoAdn":false,"noAdn":true,"noSieg":true,"situacao":"%s",
                 "detalhes":["espelho municipal provável no SIEG: nº 29%02d"],"confirmacaoPorChave":null}"""
                .formatted(n, n, situacao, n);
    }

    @Test
    void geraPdfComTotaisResumoENotasEmVariasPaginas() throws Exception {
        StringBuilder notes = new StringBuilder();
        for (int i = 1; i <= 80; i++) {
            if (i > 1) notes.append(',');
            notes.append(note(i, i == 5 ? "FALTA_NO_SIEG" : "CONFERE"));
        }
        var detail = json.readTree("""
                {"execucao":{"id":"9d2758db-0ea5-4b90-81af-d3d128b8dfe7","month":"2026-10","status":"CONCLUIDA_COM_AVISOS",
                  "summary":{"matched":79},"startedAt":"2026-12-09T16:31:00Z","finishedAt":"2026-12-09T16:40:00Z"},
                 "ambienteNacional":{"completo":true,"motivoIncompleto":null},
                 "sieg":{"completo":false,"motivoIncompleto":"teste → incompleto"},
                 "totais":{"ambienteNacional":{"quantidade":80,"valorServico":"125552.00","valorLiquido":"120000.00",
                   "quantidadeCanceladas":1,"valorServicoCanceladas":"10.00","valorServicoValidas":"125542.00"},
                   "sieg":{"quantidade":79,"valorServico":"123982.60","valorLiquido":"118500.00",
                   "quantidadeCanceladas":0,"valorServicoCanceladas":"0.00","valorServicoValidas":"123982.60"},
                   "espelhosMunicipais":{"quantidade":79,"valorServico":"123982.60","quantidadeCanceladas":0}},
                 "resultado":{"motivosInconclusiva":["fonte de teste"]},
                 "avisos":["AVISO: nota de teste falta no SIEG"],
                 "notas":[%s]}""".formatted(notes));

        byte[] pdf = AuditReportPdf.render("Empresa Demonstrativa A", "11222333000181", detail);

        assertThat(new String(pdf, 0, 5, java.nio.charset.StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        try (var doc = Loader.loadPDF(pdf)) {
            assertThat(doc.getNumberOfPages()).isGreaterThan(1);
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("Empresa Demonstrativa A", "11.222.333/0001-81", "10/2026", "Concluída com avisos",
                    "Ambiente Nacional", "R$ 125.552,00", "R$ 123.982,60", "R$ 1.569,40", "Falta no SIEG",
                    "Não é DANFSe", "teste -> incompleto", "página 1 de");
            assertThat(text.replaceAll("\\s", "")).contains(String.format("%050d", 80));
        }
    }

    @Test
    void execucaoAntigaSemTotaisENotasVazias() throws Exception {
        var detail = json.readTree("{\"execucao\":{\"month\":\"2026-09\",\"status\":\"FALHOU\",\"startedAt\":\"x\",\"finishedAt\":null}}");
        try (var doc = Loader.loadPDF(AuditReportPdf.render("Empresa", "123", detail))) {
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("Execute-a de novo", "Nenhuma nota nesta auditoria", "Falhou");
        }
    }

    @Test
    void auxiliares() throws Exception {
        var font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        assertThat(AuditReportPdf.safe(font, "a\tb✓")).isEqualTo("a b?");
        assertThat(AuditReportPdf.money(null)).isEqualTo("—");
        assertThat(AuditReportPdf.money("abc")).isEqualTo("abc");
        assertThat(AuditReportPdf.wrap("x".repeat(200), font, 8, 50)).hasSizeGreaterThan(3);
        assertThat(AuditReportPdf.status("TEMPO_ESGOTADO")).isEqualTo("Tempo esgotado");
        assertThat(AuditReportPdf.status("OUTRO")).isEqualTo("OUTRO");
    }
}
