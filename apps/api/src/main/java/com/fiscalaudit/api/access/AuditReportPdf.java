package com.fiscalaudit.api.access;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import tools.jackson.databind.JsonNode;

/**
 * Relatório em PDF de uma auditoria: totais por fonte, resumo, avisos e a tabela nota a nota do Ambiente Nacional.
 *
 * <p>É um relatório do Fiscal Audit montado a partir dos dados extraídos dos XMLs originais; não é DANFSe nem
 * substitui documento fiscal. A API do ADN para contribuintes não oferece PDF das notas.
 */
final class AuditReportPdf {

    private static final PDRectangle PAGE = new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth());
    private static final float MARGIN = 36;
    private static final ZoneId BRASIL = ZoneId.of("America/Sao_Paulo");
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(BRASIL);
    private static final String[] HEAD = {"Nº", "Emissão", "Valor do serviço", "Valor líquido", "Tomador", "Situação", "Chave de acesso"};
    private static final float[] WIDTHS = {50, 62, 90, 90, 100, 150, 228};

    private final PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    private final PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
    private final PDDocument document = new PDDocument();
    private PDPageContentStream out;
    private float y;
    private int pages;

    private AuditReportPdf() {
    }

    static byte[] render(String companyName, String cnpj, JsonNode detail) {
        var pdf = new AuditReportPdf();
        try (pdf.document) {
            pdf.write(companyName, cnpj, detail);
            var bytes = new ByteArrayOutputStream();
            pdf.document.save(bytes);
            return bytes.toByteArray();
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private void write(String companyName, String cnpj, JsonNode d) throws IOException {
        JsonNode run = d.path("execucao");
        PDDocumentInformation info = document.getDocumentInformation();
        info.setTitle("Auditoria NFS-e " + month(run.path("month").asString("")) + " - " + companyName);
        info.setCreator("Fiscal Audit");
        newPage();
        String tipo = "RECEBIDAS".equals(run.path("papel").asString("")) ? "recebidas" : "emitidas";
        String base = "COMPETENCIA".equals(run.path("base").asString("")) ? "competência" : "data de emissão";
        text(bold, 15, "Relatório de auditoria de NFS-e " + tipo + " — Ambiente Nacional × SIEG");
        y -= 4;
        text(regular, 10, companyName + " · CNPJ " + formatCnpj(cnpj) + " · mês " + month(run.path("month").asString("")) + " por " + base);
        text(regular, 9, "Situação: " + status(run.path("status").asString("")) + " · iniciada " + when(run.path("startedAt"))
                + " · concluída " + when(run.path("finishedAt")) + " · execução " + run.path("id").asString(""));
        text(regular, 8, "Relatório gerado pelo Fiscal Audit em " + WHEN.format(Instant.now())
                + " a partir dos XMLs originais das fontes. Não é DANFSe nem documento fiscal. Consulta somente leitura.");
        y -= 8;

        section("Fontes");
        source("Ambiente Nacional", d.path("ambienteNacional"));
        source("SIEG", d.path("sieg"));
        if (d.path("resultado").path("motivosInconclusiva").size() > 0) {
            text(bold, 9, "Resultado provisório — motivos:");
            for (JsonNode m : d.path("resultado").path("motivosInconclusiva")) paragraph("• " + m.asString(""), 9);
        }

        section("Totais");
        JsonNode t = d.path("totais");
        if (t.isMissingNode()) {
            paragraph("Esta auditoria foi executada antes do cálculo de totais. Execute-a de novo para obter os valores.", 9);
        } else {
            float[] w = {200, 80, 130, 130, 110, 130};
            row(bold, 9, w, "Fonte", "Notas", "Valor do serviço", "Valor líquido", "Canceladas", "Serviço sem canceladas");
            totals(w, "Ambiente Nacional", t.path("ambienteNacional"));
            totals(w, "SIEG (padrão nacional)", t.path("sieg"));
            JsonNode m = t.path("espelhosMunicipais");
            if (m.path("quantidade").asInt() > 0) {
                row(regular, 9, w, "SIEG (espelho municipal)", m.path("quantidade").asString(""),
                        money(m.path("valorServico").asString(null)), "—", m.path("quantidadeCanceladas").asString(""), "—");
            }
            JsonNode a = t.path("ambienteNacional");
            JsonNode s = t.path("sieg");
            if (a.has("valorServico") && s.has("valorServico")) {
                BigDecimal diff = new BigDecimal(a.path("valorServico").asString("0"))
                        .subtract(new BigDecimal(s.path("valorServico").asString("0")));
                text(bold, 9, "Diferença de valor do serviço (Ambiente Nacional − SIEG): " + money(diff.toPlainString()));
            }
        }

        section("Resumo da comparação");
        JsonNode sum = run.path("summary");
        List<JsonNode> notes = new ArrayList<>();
        d.path("notas").forEach(notes::add);
        float[] w = {170, 90};
        row(bold, 9, w, "Situação", "Notas");
        for (String[] s : new String[][] {{"CONFERE", "Conferem"}, {"FALTA_NO_SIEG", "Faltam no SIEG"},
                {"DIVERGENTE", "Valores divergentes"}, {"SO_NO_SIEG", "Só no SIEG"},
                {"CANCELADA_FORA_DO_SIEG", "Canceladas (fora do SIEG)"}}) {
            long n = notes.stream().filter(x -> s[0].equals(x.path("situacao").asString(""))).count();
            row(regular, 9, w, s[1], String.valueOf(notes.isEmpty() && sum.has("matched") && s[0].equals("CONFERE")
                    ? sum.path("matched").asInt() : n));
        }

        if (d.path("avisos").size() > 0) {
            section("Avisos");
            for (JsonNode a : d.path("avisos")) paragraph("• " + a.asString(""), 8);
        }

        section("Notas do Ambiente Nacional e do SIEG (" + notes.size() + ")");
        header();
        for (JsonNode n : notes) {
            String situacao = situation(n.path("situacao").asString(""));
            List<String> detalhes = new ArrayList<>();
            n.path("detalhes").forEach(x -> detalhes.add(x.asString("")));
            if (!detalhes.isEmpty()) situacao += " — " + String.join("; ", detalhes);
            String tomador = n.path("tomador").asString(null);
            String[] cells = {n.path("numero").asString("—"), date(n.path("emissao").asString("")),
                    money(n.path("valorServico").asString(null)), money(n.path("valorLiquido").asString(null)),
                    tomador == null ? "—" : tomador.length() == 14 ? formatCnpj(tomador) : tomador, situacao,
                    n.path("chave").asString("")};
            List<List<String>> wrapped = new ArrayList<>();
            int lines = 1;
            for (int i = 0; i < cells.length; i++) {
                var l = wrap(cells[i], regular, 7.5f, WIDTHS[i] - 4);
                wrapped.add(l);
                lines = Math.max(lines, l.size());
            }
            float height = lines * 9.5f + 3;
            if (y - height < MARGIN + 14) {
                newPage();
                header();
            }
            float x = MARGIN;
            for (int i = 0; i < cells.length; i++) {
                float ly = y;
                for (String line : wrapped.get(i)) {
                    draw(regular, 7.5f, x, ly, line);
                    ly -= 9.5f;
                }
                x += WIDTHS[i];
            }
            y -= height;
            rule();
        }
        if (notes.isEmpty()) paragraph("Nenhuma nota nesta auditoria.", 9);
        out.close();
        footer();
    }

    private void totals(float[] w, String label, JsonNode t) throws IOException {
        if (t.isMissingNode()) return;
        row(regular, 9, w, label, t.path("quantidade").asString(""), money(t.path("valorServico").asString(null)),
                money(t.path("valorLiquido").asString(null)),
                t.path("quantidadeCanceladas").asString("0") + " · " + money(t.path("valorServicoCanceladas").asString(null)),
                money(t.path("valorServicoValidas").asString(null)));
    }

    private void source(String label, JsonNode s) throws IOException {
        String state = s.isMissingNode() ? "sem dados" : s.path("completo").asBoolean(false) ? "lido por completo"
                : "incompleto: " + s.path("motivoIncompleto").asString("");
        paragraph(label + ": " + state, 9);
    }

    private void header() throws IOException {
        row(bold, 8, WIDTHS, HEAD);
    }

    private void row(PDType1Font font, float size, float[] widths, String... cells) throws IOException {
        if (y - size - 6 < MARGIN + 14) newPage();
        float x = MARGIN;
        for (int i = 0; i < cells.length; i++) {
            List<String> l = wrap(cells[i], font, size, widths[i] - 4);
            draw(font, size, x, y, l.isEmpty() ? "" : l.getFirst());
            x += widths[i];
        }
        y -= size + 5;
        rule();
    }

    private void section(String title) throws IOException {
        if (y < MARGIN + 80) newPage();
        y -= 8;
        text(bold, 11, title);
        y -= 2;
    }

    private void paragraph(String value, float size) throws IOException {
        for (String line : wrap(value, regular, size, PAGE.getWidth() - 2 * MARGIN)) text(regular, size, line);
    }

    private void text(PDType1Font font, float size, String value) throws IOException {
        if (y - size < MARGIN + 14) newPage();
        draw(font, size, MARGIN, y, value);
        y -= size + 4;
    }

    private void draw(PDType1Font font, float size, float x, float baseline, String value) throws IOException {
        out.beginText();
        out.setFont(font, size);
        out.newLineAtOffset(x, baseline - size);
        out.showText(safe(font, value));
        out.endText();
    }

    private void rule() throws IOException {
        out.setStrokingColor(0.85f, 0.85f, 0.85f);
        out.moveTo(MARGIN, y + 2);
        out.lineTo(PAGE.getWidth() - MARGIN, y + 2);
        out.stroke();
        out.setStrokingColor(0f, 0f, 0f);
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
        int i = 0;
        for (PDPage page : document.getPages()) {
            i++;
            try (var s = new PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true)) {
                s.beginText();
                s.setFont(regular, 7);
                s.newLineAtOffset(MARGIN, MARGIN - 12);
                s.showText(safe(regular, "Fiscal Audit · relatório de auditoria · página " + i + " de " + pages));
                s.endText();
            }
        }
    }

    /** Quebra o texto em linhas que cabem na largura; palavras longas (chaves) são cortadas. */
    static List<String> wrap(String value, PDType1Font font, float size, float width) throws IOException {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : safe(font, value == null ? "" : value).split(" ")) {
            String candidate = line.isEmpty() ? word : line + " " + word;
            if (width(font, size, candidate) <= width) {
                line.setLength(0);
                line.append(candidate);
                continue;
            }
            if (!line.isEmpty()) lines.add(line.toString());
            line.setLength(0);
            String rest = word;
            while (width(font, size, rest) > width) {
                int cut = rest.length();
                while (cut > 1 && width(font, size, rest.substring(0, cut)) > width) cut--;
                lines.add(rest.substring(0, cut));
                rest = rest.substring(cut);
            }
            line.append(rest);
        }
        if (!line.isEmpty()) lines.add(line.toString());
        return lines;
    }

    private static float width(PDType1Font font, float size, String value) throws IOException {
        return font.getStringWidth(value) / 1000 * size;
    }

    /** Troca caracteres que a fonte padrão (WinAnsi) não tem e remove controles. */
    static String safe(PDType1Font font, String value) {
        StringBuilder s = new StringBuilder(value.length());
        value.codePoints().forEach(cp -> {
            String ch = Character.isISOControl(cp) ? " " : cp == 0x2192 ? "->" : cp == 0x2212 ? "-" : new String(Character.toChars(cp));
            try {
                font.encode(ch);
                s.append(ch);
            } catch (IOException | IllegalArgumentException unsupported) {
                s.append('?');
            }
        });
        return s.toString();
    }

    static String money(String value) {
        if (value == null || value.isBlank()) return "—";
        try {
            return NumberFormat.getCurrencyInstance(Locale.forLanguageTag("pt-BR")).format(new BigDecimal(value)).replace('\u00a0', ' ');
        } catch (NumberFormatException error) {
            return value;
        }
    }

    private static String formatCnpj(String cnpj) {
        return cnpj.matches("\\d{14}") ? cnpj.replaceFirst("(\\d{2})(\\d{3})(\\d{3})(\\d{4})(\\d{2})", "$1.$2.$3/$4-$5") : cnpj;
    }

    private static String month(String month) {
        return month.matches("\\d{4}-\\d{2}") ? month.substring(5) + "/" + month.substring(0, 4) : month;
    }

    private static String date(String iso) {
        return iso.matches("\\d{4}-\\d{2}-\\d{2}.*") ? iso.substring(8, 10) + "/" + iso.substring(5, 7) + "/" + iso.substring(0, 4) : iso;
    }

    private static String when(JsonNode value) {
        try {
            return value.isNull() || value.isMissingNode() ? "—" : WHEN.format(Instant.parse(value.asString("")));
        } catch (RuntimeException error) {
            return "—";
        }
    }

    static String status(String status) {
        return switch (status) {
            case "CONCLUIDA" -> "Concluída";
            case "CONCLUIDA_COM_AVISOS" -> "Concluída com avisos";
            case "INCONCLUSIVA" -> "Inconclusiva";
            case "FALHOU" -> "Falhou";
            case "TEMPO_ESGOTADO" -> "Tempo esgotado";
            case "EM_EXECUCAO" -> "Em execução";
            default -> status;
        };
    }

    private static String situation(String s) {
        return switch (s) {
            case "CONFERE" -> "Confere";
            case "FALTA_NO_SIEG" -> "Falta no SIEG";
            case "CANCELADA_FORA_DO_SIEG" -> "Cancelada (fora do SIEG)";
            case "DIVERGENTE" -> "Valores divergentes";
            case "SO_NO_SIEG" -> "Só no SIEG";
            default -> s;
        };
    }
}
