package com.fiscalaudit.fiscaldocuments.xml;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fiscalaudit.fiscaldocuments.domain.InvalidFiscalXmlException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** Dados fictícios (CNPJ de teste); não representam documento fiscal real. */
class AbrasfNfseParserTest {

    private final AbrasfNfseParser parser = new AbrasfNfseParser();

    private static String comp(String numero, String valor, String outras, String cancel) {
        return "<CompNfse><Nfse><InfNfse><Numero>" + numero + "</Numero><CodigoVerificacao>ABC123</CodigoVerificacao>"
                + "<DataEmissao>2026-10-02T10:00:00</DataEmissao>"
                + (outras == null ? "" : "<OutrasInformacoes>" + outras + "</OutrasInformacoes>")
                + "<Servico><Valores><ValorServicos>" + valor + "</ValorServicos><ValorLiquidoNfse>" + valor
                + "</ValorLiquidoNfse></Valores></Servico>"
                + "<PrestadorServico><IdentificacaoPrestador><Cnpj>11222333000181</Cnpj></IdentificacaoPrestador></PrestadorServico>"
                + "<TomadorServico><IdentificacaoTomador><CpfCnpj><Cpf>12345678909</Cpf></CpfCnpj></IdentificacaoTomador></TomadorServico>"
                + "</InfNfse></Nfse>" + cancel + "</CompNfse>";
    }

    private static byte[] resposta(String... comps) {
        return ("<ConsultarNfseResposta xmlns=\"http://www.abrasf.org.br/nfse\"><ListaNfse>" + String.join("", comps)
                + "</ListaNfse></ConsultarNfseResposta>").getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void leEspelhoMunicipalDaNotaNacional() {
        byte[] xml = resposta(comp("2908", "1569.40", "Nota emitida pelo sistema Nota Nacional de Serviço", ""));
        assertThat(parser.isAbrasf(xml)).isTrue();
        var notas = parser.parse(xml);
        assertThat(notas).hasSize(1);
        var n = notas.getFirst();
        assertThat(n.numero()).isEqualTo("2908");
        assertThat(n.codigoVerificacao()).isEqualTo("ABC123");
        assertThat(n.prestador()).isEqualTo("11222333000181");
        assertThat(n.tomador()).isEqualTo("12345678909");
        assertThat(n.dataEmissao()).isEqualTo(LocalDate.of(2026, 10, 2));
        assertThat(n.valorServico()).isEqualByComparingTo(new BigDecimal("1569.40"));
        assertThat(n.valorLiquido()).isEqualByComparingTo(new BigDecimal("1569.40"));
        assertThat(n.espelhoNacional()).isTrue();
        assertThat(n.cancelada()).isFalse();
        assertThat(n.sha256()).hasSize(64);
    }

    @Test
    void reconheceCancelamentoEVariasNotas() {
        String cancel = "<NfseCancelamento><Confirmacao><InfConfirmacaoCancelamento><Sucesso>true</Sucesso>"
                + "</InfConfirmacaoCancelamento></Confirmacao></NfseCancelamento>";
        var notas = parser.parse(resposta(comp("1", "10.00", null, cancel), comp("2", "20.00", "Outra", "")));
        assertThat(notas).extracting(m -> m.cancelada()).containsExactly(true, false);
        assertThat(notas).extracting(m -> m.espelhoNacional()).containsExactly(false, false);
    }

    @Test
    void recusaXmlSemNotaOuInvalido() {
        assertThat(parser.isAbrasf("<NFSe/>".getBytes(StandardCharsets.UTF_8))).isFalse();
        assertThat(parser.isAbrasf("não é xml".getBytes(StandardCharsets.UTF_8))).isFalse();
        assertThatThrownBy(() -> parser.parse(resposta())).isInstanceOf(InvalidFiscalXmlException.class);
        assertThatThrownBy(() -> parser.parse(resposta(comp("3", "1,00", null, ""))))
                .isInstanceOf(InvalidFiscalXmlException.class);
        assertThatThrownBy(() -> parser.parse(resposta("<CompNfse><Nfse/></CompNfse>")))
                .isInstanceOf(InvalidFiscalXmlException.class);
    }

    @Test
    void recusaEntidadeExterna() {
        byte[] xxe = ("<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY e SYSTEM \"file:///c:/windows/win.ini\">]>"
                + "<ConsultarNfseResposta>&e;</ConsultarNfseResposta>").getBytes(StandardCharsets.UTF_8);
        assertThat(parser.isAbrasf(xxe)).isFalse();
        assertThatThrownBy(() -> parser.parse(xxe)).isInstanceOf(InvalidFiscalXmlException.class);
    }
}
