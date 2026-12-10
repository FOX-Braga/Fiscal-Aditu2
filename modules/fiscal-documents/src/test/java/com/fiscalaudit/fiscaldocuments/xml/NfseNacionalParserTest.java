package com.fiscalaudit.fiscaldocuments.xml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fiscalaudit.fiscaldocuments.domain.InvalidFiscalXmlException;
import com.fiscalaudit.fiscaldocuments.domain.NfseDocument;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class NfseNacionalParserTest {

    private final NfseNacionalParser parser = new NfseNacionalParser();

    @Test
    void extraiIdentidadeValoresEDatasDaNfseNacional() {
        byte[] xml = SyntheticNfse.xml(7);

        NfseDocument doc = parser.parse(xml);

        assertThat(doc.chaveAcesso()).isEqualTo(SyntheticNfse.chave(7)).hasSize(50);
        assertThat(doc.numero()).isEqualTo("42");
        assertThat(doc.prestador()).isEqualTo(SyntheticNfse.PRESTADOR);
        assertThat(doc.tomador()).isEqualTo(SyntheticNfse.TOMADOR);
        assertThat(doc.dataEmissao()).isEqualTo(OffsetDateTime.parse("2026-10-15T10:30:00-03:00"));
        assertThat(doc.competencia()).isEqualTo(LocalDate.of(2026, 10, 1));
        assertThat(doc.valorServico()).isEqualByComparingTo(new BigDecimal("1500.00"));
        assertThat(doc.valorLiquido()).isEqualByComparingTo(new BigDecimal("1425.00"));
        assertThat(doc.situacao()).isEqualTo("100");
        assertThat(doc.sha256()).isEqualTo(NfseNacionalParser.sha256(xml)).hasSize(64);
        assertThat(parser.isNfseNacional(xml)).isTrue();
    }

    @Test
    void valorLiquidoAusenteFicaNulo() {
        NfseDocument doc = parser.parse(SyntheticNfse.xml(SyntheticNfse.chave(1), "2026-10-01T00:00:00-03:00", "10.5", null));

        assertThat(doc.valorLiquido()).isNull();
        assertThat(doc.valorServico()).isEqualByComparingTo("10.50");
    }

    @Test
    void recusaDtdParaImpedirXxe() {
        byte[] xxe = """
                <?xml version="1.0"?>
                <!DOCTYPE NFSe [<!ENTITY x SYSTEM "file:///c:/windows/win.ini">]>
                <NFSe xmlns="http://www.sped.fazenda.gov.br/nfse"><infNFSe Id="&x;"/></NFSe>
                """.strip().getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> parser.parse(xxe)).isInstanceOf(InvalidFiscalXmlException.class);
        assertThat(parser.isNfseNacional(xxe)).isFalse();
    }

    @Test
    void recusaLayoutQueNaoEhNfseNacional() {
        byte[] abrasf = "<CompNfse xmlns=\"http://www.abrasf.org.br/nfse.xsd\"><Nfse/></CompNfse>"
                .getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> parser.parse(abrasf))
                .isInstanceOf(InvalidFiscalXmlException.class)
                .hasMessageContaining("CompNfse");
        assertThat(parser.isNfseNacional(abrasf)).isFalse();
    }

    @Test
    void recusaIdForaDoFormato() {
        byte[] xml = new String(SyntheticNfse.xml(1), StandardCharsets.UTF_8)
                .replace("Id=\"NFS", "Id=\"XYZ").getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> parser.parse(xml)).hasMessageContaining("Id");
    }

    @Test
    void aceitaChaveDoLeiaute102ComCodigoNumericoAlfanumerico() {
        // Forma vista em XMLs reais do leiaute 1.02 (10/12/2026): 40 dígitos, código de 9 posições com letras, DV.
        String chave = SyntheticNfse.chave(3).substring(0, 45) + "DIJQ" + SyntheticNfse.chave(3).substring(49);

        NfseDocument doc = parser.parse(SyntheticNfse.xml(chave, "2026-11-06T10:00:00-03:00", "490.00", null));

        assertThat(doc.chaveAcesso()).isEqualTo(chave).hasSize(50);
    }

    @Test
    void recusaChaveComMinusculasSimbolosOuTamanhoErrado() {
        String base = SyntheticNfse.chave(3);
        for (String chave : List.of(base.substring(0, 45) + "dijq" + base.substring(49),
                base.substring(0, 49) + "-", base.substring(1), base + "0")) {
            byte[] xml = SyntheticNfse.xml(chave, "2026-11-06T10:00:00-03:00", "490.00", null);

            assertThatThrownBy(() -> parser.parse(xml)).hasMessageContaining("Id");
        }
    }

    @Test
    void recusaValorMonetarioInvalido() {
        byte[] xml = SyntheticNfse.xml(SyntheticNfse.chave(1), "2026-10-01T00:00:00-03:00", "1.500,00", null);

        assertThatThrownBy(() -> parser.parse(xml)).hasMessageContaining("vServ");
    }

    @Test
    void recusaDataDeEmissaoSemFuso() {
        byte[] xml = SyntheticNfse.xml(SyntheticNfse.chave(1), "2026-10-01T10:00:00", "1.00", null);

        assertThatThrownBy(() -> parser.parse(xml)).hasMessageContaining("dhEmi");
    }

    @Test
    void recusaXmlMalformado() {
        assertThatThrownBy(() -> parser.parse("<NFSe".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(InvalidFiscalXmlException.class);
    }

    @Test
    void usaEmitenteQuandoPrestadorNaoTemDocumento() {
        byte[] xml = new String(SyntheticNfse.xml(1), StandardCharsets.UTF_8)
                .replace("<prest><CNPJ>" + SyntheticNfse.PRESTADOR + "</CNPJ></prest>", "<prest></prest>")
                .getBytes(StandardCharsets.UTF_8);

        assertThat(parser.parse(xml).prestador()).isEqualTo(SyntheticNfse.PRESTADOR);
    }

    @Test
    void tomadorAusenteOuPessoaFisica() {
        String base = new String(SyntheticNfse.xml(1), StandardCharsets.UTF_8);
        String toma = "<toma><CNPJ>" + SyntheticNfse.TOMADOR + "</CNPJ><xNome>TOMADOR FICTICIO</xNome></toma>";

        NfseDocument semTomador = parser.parse(base.replace(toma, "").getBytes(StandardCharsets.UTF_8));
        NfseDocument pessoaFisica = parser.parse(base.replace(toma, "<toma><CPF>12345678909</CPF></toma>")
                .getBytes(StandardCharsets.UTF_8));

        assertThat(semTomador.tomador()).isNull();
        assertThat(pessoaFisica.tomador()).isEqualTo("12345678909");
    }

    @Test
    void competenciaAusenteOuInvalida() {
        String base = new String(SyntheticNfse.xml(1), StandardCharsets.UTF_8);

        assertThat(parser.parse(base.replace("<dCompet>2026-10-01</dCompet>", "")
                .getBytes(StandardCharsets.UTF_8)).competencia()).isNull();
        assertThatThrownBy(() -> parser.parse(base.replace("2026-10-01</dCompet>", "01/10/2026</dCompet>")
                .getBytes(StandardCharsets.UTF_8))).hasMessageContaining("dCompet");
    }

    @Test
    void semGrupoDeValoresDaNfseNaoTemValorLiquido() {
        String base = new String(SyntheticNfse.xml(1), StandardCharsets.UTF_8);
        byte[] xml = base.replace("<valores><vTotalRet>0.00</vTotalRet><vLiq>1425.00</vLiq></valores>", "")
                .getBytes(StandardCharsets.UTF_8);

        assertThat(parser.parse(xml).valorLiquido()).isNull();
    }

    @Test
    void recusaRaizNfseEmOutroNamespace() {
        byte[] xml = new String(SyntheticNfse.xml(1), StandardCharsets.UTF_8)
                .replace("http://www.sped.fazenda.gov.br/nfse", "http://exemplo.test/nfse")
                .getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> parser.parse(xml)).hasMessageContaining("padrão nacional");
        assertThat(parser.isNfseNacional(xml)).isFalse();
    }

    @Test
    void recusaElementoObrigatorioAusente() {
        byte[] semDps = new String(SyntheticNfse.xml(1), StandardCharsets.UTF_8)
                .replaceAll("(?s)<DPS .*</DPS>", "").getBytes(StandardCharsets.UTF_8);
        byte[] semEmissao = new String(SyntheticNfse.xml(1), StandardCharsets.UTF_8)
                .replaceAll("<dhEmi>[^<]*</dhEmi>", "<dhEmi> </dhEmi>").getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> parser.parse(semDps)).hasMessageContaining("DPS");
        assertThatThrownBy(() -> parser.parse(semEmissao)).hasMessageContaining("dhEmi");
    }

    @Test
    void recusaNfseSemPrestador() {
        byte[] xml = new String(SyntheticNfse.xml(1), StandardCharsets.UTF_8)
                .replace("<prest><CNPJ>" + SyntheticNfse.PRESTADOR + "</CNPJ></prest>", "<prest></prest>")
                .replace("<emit><CNPJ>" + SyntheticNfse.PRESTADOR + "</CNPJ>", "<emit>")
                .getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> parser.parse(xml)).hasMessageContaining("prestador");
    }

    @Test
    void extraiCamposDoRelatorioNacionalSemConverter() {
        String xml = new String(SyntheticNfse.xml(1), StandardCharsets.UTF_8)
                .replace("<nNFSe>42</nNFSe>", "<nNFSe>42</nNFSe><xLocEmi>Cidade A</xLocEmi><xLocIncid>Cidade B</xLocIncid>")
                .replace("<vTotalRet>0.00</vTotalRet>", "<vBC>1500.00</vBC><pAliqAplic>2.00</pAliqAplic><vISSQN>30.00</vISSQN><vTotalRet>0.00</vTotalRet>")
                .replace("<prest><CNPJ>11222333000181</CNPJ></prest>", "<prest><CNPJ>11222333000181</CNPJ><xNome>PRESTADOR FICTICIO</xNome></prest>")
                .replace("<valores><vServPrest><vServ>1500.00</vServ></vServPrest></valores>",
                        "<serv><cServ><cTribNac>040101</cTribNac><cNBS>123456789</cNBS></cServ></serv>"
                        + "<valores><vServPrest><vServ>1500.00</vServ></vServPrest>"
                        + "<vDescCondIncond><vDescIncond>5.00</vDescIncond></vDescCondIncond>"
                        + "<trib><tribMun><tribISSQN>1</tribISSQN><tpRetISSQN>1</tpRetISSQN><pAliq>2.00</pAliq></tribMun>"
                        + "<tribFed><piscofins><CST>01</CST><vPis>9.75</vPis><vCofins>45.00</vCofins></piscofins>"
                        + "<vRetIRRF>22.50</vRetIRRF></tribFed></trib></valores>")
                .replace("</DPS>", "</DPS><IBSCBS><totCIBS><gIBS><vIBSUF>0.10</vIBSUF></gIBS><gCBS><vCBS>0.90</vCBS></gCBS></totCIBS></IBSCBS>");
        var campos = parser.parse(xml.getBytes(StandardCharsets.UTF_8)).campos();

        assertThat(campos).containsEntry("nNFSe", "42").containsEntry("xLocIncid", "Cidade B")
                .containsEntry("prestNome", "PRESTADOR FICTICIO").containsEntry("tomaNome", "TOMADOR FICTICIO")
                .containsEntry("tomaDoc", SyntheticNfse.TOMADOR).containsEntry("cTribNac", "040101")
                .containsEntry("cNBS", "123456789").containsEntry("tpRetISSQN", "1").containsEntry("pAliq", "2.00")
                .containsEntry("vISSQN", "30.00").containsEntry("vPis", "9.75").containsEntry("vCofins", "45.00")
                .containsEntry("vRetIRRF", "22.50").containsEntry("vDescIncond", "5.00")
                .containsEntry("vIBSUF", "0.10").containsEntry("vCBS", "0.90").containsEntry("vServ", "1500.00")
                .containsEntry("vLiq", "1425.00").containsEntry("dCompet", "2026-10-01")
                .doesNotContainKey("vRetCSLL").doesNotContainKey("vIBSMun");
        assertThatThrownBy(() -> campos.put("x", "y")).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void nomeDoPrestadorVemDoEmitenteQuandoEhAMesmaPessoa() {
        var campos = parser.parse(SyntheticNfse.xml(1)).campos();
        assertThat(campos).containsEntry("prestNome", "EMPRESA FICTICIA").containsEntry("prestDoc", SyntheticNfse.PRESTADOR);
    }
}
