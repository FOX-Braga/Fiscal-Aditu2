package com.fiscalaudit.fiscaldocuments.xml;

import com.fiscalaudit.fiscaldocuments.domain.ChaveNfe;
import java.nio.charset.StandardCharsets;

/** NF-e modelo 55 e eventos sintéticos no leiaute 4.00. Todos os dados são fictícios. */
public final class SyntheticNfe {

    public static final String EMITENTE = "11222333000181";
    public static final String DESTINATARIO = "44555666000110";

    private SyntheticNfe() {
    }

    /** Chave válida (DV calculado) de MS, novembro de 2026, série 1. */
    public static String chave(String emitente, String modelo, long numero) {
        String base = "50" + "2611" + emitente + modelo + "001" + String.format("%09d", numero) + "1" + "12345678";
        return base + ChaveNfe.digitoVerificador(base);
    }

    public static String chave(long numero) {
        return chave(EMITENTE, "55", numero);
    }

    public static byte[] nfeProc(String chave, String dhEmi, String vNF, String cStat) {
        long numero = Long.parseLong(chave.substring(25, 34));
        String prot = cStat == null ? "" : """
                <protNFe versao="4.00"><infProt><tpAmb>1</tpAmb><chNFe>%s</chNFe><dhRecbto>%s</dhRecbto>
                <nProt>150260000000001</nProt><cStat>%s</cStat><xMotivo>Autorizado o uso da NF-e</xMotivo></infProt></protNFe>
                """.formatted(chave, dhEmi, cStat);
        String nfe = """
                <NFe xmlns="http://www.portalfiscal.inf.br/nfe"><infNFe versao="4.00" Id="NFe%s">
                  <ide><cUF>50</cUF><natOp>VENDA FICTICIA</natOp><mod>%s</mod><serie>1</serie><nNF>%d</nNF>
                    <dhEmi>%s</dhEmi><tpNF>1</tpNF></ide>
                  <emit><CNPJ>%s</CNPJ><xNome>EMITENTE FICTICIO LTDA</xNome><enderEmit><UF>MS</UF></enderEmit></emit>
                  <dest><CNPJ>%s</CNPJ><xNome>DESTINATARIO FICTICIO LTDA</xNome><enderDest><UF>MT</UF></enderDest></dest>
                  <total><ICMSTot><vProd>%s</vProd><vNF>%s</vNF></ICMSTot></total>
                </infNFe></NFe>""".formatted(chave, chave.substring(20, 22), numero, dhEmi, chave.substring(6, 20),
                DESTINATARIO, vNF, vNF);
        String xml = cStat == null ? "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" + nfe
                : "<?xml version=\"1.0\" encoding=\"UTF-8\"?><nfeProc xmlns=\"http://www.portalfiscal.inf.br/nfe\" versao=\"4.00\">"
                        + nfe + prot + "</nfeProc>";
        return xml.getBytes(StandardCharsets.UTF_8);
    }

    public static byte[] nfeProc(long numero) {
        return nfeProc(chave(numero), "2026-11-10T09:15:00-04:00", "1234.56", "100");
    }

    public static byte[] procEvento(String chave, String tpEvento, String cStat) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <procEventoNFe xmlns="http://www.portalfiscal.inf.br/nfe" versao="1.00">
                  <evento versao="1.00"><infEvento Id="ID%s%s01"><cOrgao>50</cOrgao><tpAmb>1</tpAmb>
                    <CNPJ>%s</CNPJ><chNFe>%s</chNFe><dhEvento>2026-11-11T08:00:00-04:00</dhEvento>
                    <tpEvento>%s</tpEvento><nSeqEvento>1</nSeqEvento><verEvento>1.00</verEvento>
                    <detEvento versao="1.00"><descEvento>Cancelamento</descEvento><nProt>150260000000001</nProt>
                    <xJust>Teste ficticio de cancelamento</xJust></detEvento></infEvento></evento>
                  <retEvento versao="1.00"><infEvento><tpAmb>1</tpAmb><cStat>%s</cStat>
                    <xMotivo>Evento registrado e vinculado a NF-e</xMotivo><chNFe>%s</chNFe><tpEvento>%s</tpEvento>
                    <nProt>150260000000002</nProt></infEvento></retEvento>
                </procEventoNFe>
                """.formatted(tpEvento, chave, chave.substring(6, 20), chave, tpEvento, cStat, chave, tpEvento)
                .strip().getBytes(StandardCharsets.UTF_8);
    }
}
