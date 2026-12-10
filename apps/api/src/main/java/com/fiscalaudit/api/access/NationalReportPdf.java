package com.fiscalaudit.api.access;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import tools.jackson.databind.JsonNode;

/**
 * "Relatório de NFSe" no leiaute do Portal Nacional (notas emitidas ou recebidas), montado a partir dos XMLs
 * originais distribuídos pelo ADN e gravados pelo worker em {@code relatorioNacional}. O ADN não oferece o PDF do
 * portal por API; este relatório reproduz as mesmas colunas e resumos e diz de onde vieram os dados.
 */
final class NationalReportPdf {

    private static final PDRectangle PAGE = new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth());
    private static final float MARGIN = 36;
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm:ss")
            .withZone(ZoneId.of("America/Sao_Paulo"));
    private static final float[] WIDTHS = {34, 40, 44, 90, 64, 54, 36, 30, 28, 48, 50, 46, 48, 40, 62, 56};
    private static final float SIZE = 6.5f;

    private final PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    private final PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
    private final PDDocument document = new PDDocument();
    private PDPageContentStream out;
    private float y;
    private int pages;
    private String[] head;

    private NationalReportPdf() {
    }

    /** {@code papel}: EMITIDAS ou RECEBIDAS (nulo em execuções antigas = EMITIDAS). */
    static byte[] render(String companyName, String cnpj, String papel, JsonNode detail) {
        var pdf = new NationalReportPdf();
        try (pdf.document) {
            pdf.write(companyName, cnpj, !"RECEBIDAS".equals(papel), detail);
            var bytes = new ByteArrayOutputStream();
            pdf.document.save(bytes);
            return bytes.toByteArray();
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private void write(String companyName, String cnpj, boolean emitidas, JsonNode d) throws IOException {
        JsonNode report = d.path("relatorioNacional");
        JsonNode resumo = report.path("resumo");
        JsonNode run = d.path("execucao");
        String tipo = emitidas ? "Emitidas" : "Recebidas";
        document.getDocumentInformation().setTitle("Relatório de NFSe - Notas " + tipo + " - " + companyName);
        document.getDocumentInformation().setCreator("Fiscal Audit");
        head = new String[] {"Nº", "Compet.", "Emissão", emitidas ? "Tomador" : "Prestador", "CNPJ/CPF", "Local incid.",
            "cTribNac", "Ret. ISS", "Alíq.", "ISSQN", "PIS/COFINS", "IBS/CBS", "Ret. CP/IR/CSLL", "Desc./Ded.",
            "Serviço", "Líquido"};
        newPage();
        text(bold, 14, "Relatório de NFSe — Notas " + tipo);
        text(regular, 10, companyName + " · " + cnpj + " · competência " + month(run.path("month").asString("")));
        text(regular, 9, "Total de " + resumo.path("quantidade").asInt() + " nota(s) fiscal(is) | Gerado em "
                + WHEN.format(Instant.now()));
        text(regular, 7.5f, "Montado pelo Fiscal Audit a partir dos XMLs originais distribuídos pelo Ambiente Nacional (ADN)"
                + " na execução " + run.path("id").asString("") + ". Mesmas colunas e resumos do relatório do Portal"
                + " Nacional; não é DANFSe nem documento emitido pelo portal.");
        if (!d.path("ambienteNacional").path("completo").asBoolean(false)) {
            text(bold, 8, "ATENÇÃO: a leitura do Ambiente Nacional ficou incompleta — "
                    + d.path("ambienteNacional").path("motivoIncompleto").asString("") + ". Os totais podem estar menores.");
        }
        y -= 6;
        row(bold, head);
        for (JsonNode l : report.path("linhas")) {
            boolean cancelada = l.path("cancelada").asBoolean(false);
            String nome = emitidas ? l.path("tomaNome").asString("") : l.path("prestNome").asString("");
            String doc = emitidas ? l.path("tomaDoc").asString("") : l.path("prestDoc").asString("");
            row(cancelada ? bold : regular,
                    l.path("nNFSe").asString("") + (cancelada ? " C" : ""),
                    month(l.path("dCompet").asString("")),
                    date(l.path("dhEmi").asString("")),
                    (cancelada ? "[CANCELADA] " : "") + nome,
                    doc,
                    l.path("xLocIncid").asString(""),
                    l.path("cTribNac").asString(""),
                    retencao(l.path("tpRetISSQN").asString("")),
                    l.path("pAliq").asString(""),
                    num(l, "vISSQN"),
                    sum(l, "vPis", "vCofins"),
                    sum(l, "vIBSUF", "vIBSMun", "vCBS", "vIBSSN", "vCBSSN"),
                    sum(l, "vRetCP", "vRetIRRF", "vRetCSLL"),
                    sum(l, "vDescIncond", "vDescCond", "vDR"),
                    num(l, "vServ"),
                    num(l, "vLiq"));
        }
        if (resumo.path("quantidadeCanceladas").asInt() > 0) {
            y -= 4;
            text(regular, 7.5f, resumo.path("quantidadeCanceladas").asInt() + " nota(s) cancelada(s), marcadas com C,"
                    + " ficaram fora dos resumos abaixo.");
        }

        if (y < MARGIN + 220) newPage();
        y -= 10;
        JsonNode t = resumo.path("totais");
        block("RESUMO DE TOTAIS", List.of(
                new String[] {"Valor dos serviços (vServ)", money(t.path("vServ"))},
                new String[] {"Total retido (vTotalRet)", money(t.path("vTotalRet"))},
                new String[] {"Descontos e deduções", money(t.path("descontos"))},
                new String[] {"Valor líquido (vLiq)", money(t.path("vLiq"))}));
        JsonNode r = resumo.path("retencoes");
        block("RESUMO DE RETENÇÕES", List.of(
                new String[] {"Contribuição previdenciária (vRetCP)", money(r.path("vRetCP"))},
                new String[] {"IRRF (vRetIRRF)", money(r.path("vRetIRRF"))},
                new String[] {"CSLL (vRetCSLL)", money(r.path("vRetCSLL"))},
                new String[] {"ISSQN retido", money(r.path("issqnRetido"))}));
        JsonNode i = resumo.path("impostos");
        block("RESUMO DE IMPOSTOS", List.of(
                new String[] {"ISSQN não retido", money(i.path("issqnNaoRetido"))},
                new String[] {"PIS/COFINS", money(i.path("pisCofins"))},
                new String[] {"IBS UF (vIBSUF)", money(i.path("vIBSUF"))},
                new String[] {"IBS Município (vIBSMun)", money(i.path("vIBSMun"))},
                new String[] {"CBS (vCBS)", money(i.path("vCBS"))},
                new String[] {"IBS Simples Nacional (vIBSSN)", money(i.path("vIBSSN"))},
                new String[] {"CBS Simples Nacional (vCBSSN)", money(i.path("vCBSSN"))},
                new String[] {"Total IBS/CBS", money(i.path("totalIbsCbs"))}));
        out.close();
        footer();
    }

    private void block(String title, List<String[]> lines) throws IOException {
        if (y < MARGIN + 30 + lines.size() * 12) newPage();
        text(bold, 9, title);
        for (String[] line : lines) {
            draw(regular, 8, MARGIN + 8, y, line[0]);
            String value = line[1];
            draw(regular, 8, MARGIN + 260 - width(regular, 8, value), y, value);
            y -= 12;
        }
        y -= 6;
    }

    private void row(PDType1Font font, String... cells) throws IOException {
        if (y - SIZE - 6 < MARGIN + 14) {
            newPage();
            if (cells != head) row(bold, head);
        }
        float x = MARGIN;
        for (int c = 0; c < cells.length; c++) {
            List<String> l = AuditReportPdf.wrap(cells[c], font, SIZE, WIDTHS[c] - 3);
            String cell = l.isEmpty() ? "" : l.getFirst();
            boolean right = c >= 8 && c != 7;
            draw(font, SIZE, right ? x + WIDTHS[c] - 3 - width(font, SIZE, cell) : x, y, cell);
            x += WIDTHS[c];
        }
        y -= SIZE + 5;
        out.setStrokingColor(0.85f, 0.85f, 0.85f);
        out.moveTo(MARGIN, y + 2);
        out.lineTo(PAGE.getWidth() - MARGIN, y + 2);
        out.stroke();
        out.setStrokingColor(0f, 0f, 0f);
    }

    private void text(PDType1Font font, float size, String value) throws IOException {
        for (String line : AuditReportPdf.wrap(value, font, size, PAGE.getWidth() - 2 * MARGIN)) {
            if (y - size < MARGIN + 14) newPage();
            draw(font, size, MARGIN, y, line);
            y -= size + 4;
        }
    }

    private void draw(PDType1Font font, float size, float x, float baseline, String value) throws IOException {
        out.beginText();
        out.setFont(font, size);
        out.newLineAtOffset(x, baseline - size);
        out.showText(AuditReportPdf.safe(font, value));
        out.endText();
    }

    private void newPage() throws IOException {
        if (out != null) out.close();
        var page = new PDPage(PAGE);
        document.addPage(page);
        out = new PDPageContentStream(document, page);
        y = PAGE.getHeight() - MARGIN;
        pages++;
    }

    private void footer() throws IOException {
        int n = 0;
        for (PDPage page : document.getPages()) {
            n++;
            try (var s = new PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true)) {
                s.beginText();
                s.setFont(regular, 7);
                s.newLineAtOffset(MARGIN, MARGIN - 12);
                s.showText(AuditReportPdf.safe(regular, "Fiscal Audit · relatório de NFSe (dados do ADN) · página " + n + " de " + pages));
                s.endText();
            }
        }
    }

    private static float width(PDType1Font font, float size, String value) throws IOException {
        return font.getStringWidth(AuditReportPdf.safe(font, value)) / 1000 * size;
    }

    private static String retencao(String tpRet) {
        return switch (tpRet) {
            case "1" -> "Não";
            case "2" -> "Tomador";
            case "3" -> "Interm.";
            default -> tpRet;
        };
    }

    private static String num(JsonNode line, String field) {
        String value = line.path(field).asString("");
        return value.isBlank() ? "" : format(new BigDecimal(value));
    }

    private static String sum(JsonNode line, String... fields) {
        BigDecimal total = BigDecimal.ZERO;
        boolean any = false;
        for (String f : fields) {
            String value = line.path(f).asString("");
            if (!value.isBlank()) {
                total = total.add(new BigDecimal(value));
                any = true;
            }
        }
        return any ? format(total) : "";
    }

    private static String format(BigDecimal value) {
        NumberFormat f = NumberFormat.getNumberInstance(Locale.forLanguageTag("pt-BR"));
        f.setMinimumFractionDigits(2);
        f.setMaximumFractionDigits(Math.max(2, value.scale()));
        return f.format(value);
    }

    private static String money(JsonNode value) {
        return AuditReportPdf.money(value.asString("0"));
    }

    private static String month(String iso) {
        return iso.matches("\\d{4}-\\d{2}.*") ? iso.substring(5, 7) + "/" + iso.substring(0, 4) : iso;
    }

    private static String date(String iso) {
        return iso.matches("\\d{4}-\\d{2}-\\d{2}.*") ? iso.substring(8, 10) + "/" + iso.substring(5, 7) + "/" + iso.substring(0, 4) : iso;
    }
}
