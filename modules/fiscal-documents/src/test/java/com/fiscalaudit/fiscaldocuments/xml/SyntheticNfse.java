package com.fiscalaudit.fiscaldocuments.xml;

import java.nio.charset.StandardCharsets;

/** NFS-e sintética no layout nacional. Todos os dados são fictícios. */
public final class SyntheticNfse {

    public static final String PRESTADOR = "11222333000181";
    public static final String TOMADOR = "44555666000110";

    private SyntheticNfse() {
    }

    public static String chave(int sequence) {
        return String.format("%050d", sequence);
    }

    public static byte[] xml(String chave, String dhEmi, String vServ, String vLiq) {
        String liq = vLiq == null ? "" : "<vLiq>" + vLiq + "</vLiq>";
        return ("""
                <?xml version="1.0" encoding="utf-8"?>
                <NFSe versao="1.00" xmlns="http://www.sped.fazenda.gov.br/nfse">
                  <infNFSe Id="NFS%s">
                    <nNFSe>42</nNFSe>
                    <cStat>100</cStat>
                    <emit><CNPJ>%s</CNPJ><xNome>EMPRESA FICTICIA</xNome></emit>
                    <valores><vTotalRet>0.00</vTotalRet>%s</valores>
                    <DPS versao="1.00">
                      <infDPS Id="DPS0001">
                        <dhEmi>%s</dhEmi>
                        <dCompet>2026-10-01</dCompet>
                        <prest><CNPJ>%s</CNPJ></prest>
                        <toma><CNPJ>%s</CNPJ><xNome>TOMADOR FICTICIO</xNome></toma>
                        <valores><vServPrest><vServ>%s</vServ></vServPrest></valores>
                      </infDPS>
                    </DPS>
                  </infNFSe>
                </NFSe>
                """).formatted(chave, PRESTADOR, liq, dhEmi, PRESTADOR, TOMADOR, vServ)
                .strip().getBytes(StandardCharsets.UTF_8);
    }

    public static byte[] xml(int sequence) {
        return xml(chave(sequence), "2026-10-15T10:30:00-03:00", "1500.00", "1425.00");
    }
}
