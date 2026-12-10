package com.fiscalaudit.api.access;

import static org.assertj.core.api.Assertions.assertThat;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** Dados fictícios. */
class NationalReportPdfTest {

    private final JsonMapper json = JsonMapper.builder().build();

    private static String linha(int n, boolean cancelada) {
        return """
                {"chave":"%050d","cancelada":%s,"nNFSe":"%d","dCompet":"2026-10-01","dhEmi":"2026-10-05T09:00:00-03:00",
                 "prestNome":"PRESTADOR FICTICIO %d","prestDoc":"44555666000110","tomaNome":"EMPRESA DEMO","tomaDoc":"11222333000181",
                 "xLocIncid":"Cidade Ficticia","cTribNac":"040101","tpRetISSQN":"%s","pAliq":"2.00","vISSQN":"20.00",
                 "vPis":"1.00","vCofins":"2.00","vIBSUF":"0.10","vCBS":"0.90","vRetIRRF":"1.50","vServ":"1000.00","vLiq":"998.50"}"""
                .formatted(n, cancelada, n, n, n % 2 == 0 ? "2" : "1");
    }

    private String detail(String papel, int notas, boolean completo) {
        StringBuilder linhas = new StringBuilder();
        for (int i = 1; i <= notas; i++) {
            if (i > 1) linhas.append(',');
            linhas.append(linha(i, i == 3));
        }
        return """
                {"execucao":{"id":"9d2758db-0ea5-4b90-81af-d3d128b8dfe7","month":"2026-10","status":"CONCLUIDA","papel":"%s"},
                 "ambienteNacional":{"completo":%s,"motivoIncompleto":"fila interrompida"},
                 "relatorioNacional":{"resumo":{"quantidade":%d,"quantidadeValidas":%d,"quantidadeCanceladas":1,
                   "totais":{"vServ":"197621.32","vTotalRet":"0.00","descontos":"0.00","vLiq":"197621.32"},
                   "retencoes":{"vRetCP":"0.00","vRetIRRF":"0.00","vRetCSLL":"0.00","issqnRetido":"0.00"},
                   "impostos":{"issqnNaoRetido":"1474.72","pisCofins":"0.00","vIBSUF":"10.52","vIBSMun":"0.00","vCBS":"94.68",
                     "vIBSSN":"0.00","vCBSSN":"0.00","totalIbsCbs":"105.20"}},
                  "linhas":[%s]}}""".formatted(papel, completo, notas, notas - 1, linhas);
    }

    @Test
    void recebidasMostramPrestadorResumosDoPortalEVariasPaginas() throws Exception {
        byte[] pdf = NationalReportPdf.render("Empresa Demonstrativa A", "11222333000181", "RECEBIDAS",
                json.readTree(detail("RECEBIDAS", 90, true)));
        try (var doc = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(doc);
            assertThat(doc.getNumberOfPages()).isGreaterThan(1);
            assertThat(text).contains("Relatório de NFSe — Notas Recebidas").contains("Total de 90 nota(s) fiscal(is)")
                    .contains("Prestador").contains("PRESTADOR FICTICIO 1").contains("[CANCELADA]")
                    .contains("RESUMO DE TOTAIS").contains("R$ 197.621,32").contains("RESUMO DE RETENÇÕES")
                    .contains("RESUMO DE IMPOSTOS").contains("R$ 1.474,72").contains("R$ 105,20")
                    .contains("1.000,00").contains("998,50").contains("Tomador").contains("Não")
                    .contains("XMLs originais distribuídos pelo Ambiente Nacional")
                    .contains("página 1 de " + doc.getNumberOfPages()).doesNotContain("ATENÇÃO");
        }
    }

    @Test
    void emitidasMostramTomadorEAvisamLeituraIncompleta() throws Exception {
        byte[] pdf = NationalReportPdf.render("Empresa", "11222333000181", null, json.readTree(detail("EMITIDAS", 3, false)));
        try (var doc = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(doc);
            assertThat(text).contains("Notas Emitidas").contains("EMPRESA DEMO").doesNotContain("PRESTADOR FICTICIO")
                    .contains("ATENÇÃO").contains("fila interrompida").contains("1 nota(s) cancelada(s)");
        }
    }
}
