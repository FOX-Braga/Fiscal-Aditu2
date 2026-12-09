package com.fiscalaudit.fiscaldocuments.xml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fiscalaudit.fiscaldocuments.domain.InvalidFiscalXmlException;
import com.fiscalaudit.fiscaldocuments.domain.NfseDocument;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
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
}
