package com.fiscalaudit.fiscaldocuments.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class NfseScopeTest {

    private static final String EMPRESA = "11222333000181";
    private static final String OUTRA = "44555666000110";
    private static final YearMonth OUTUBRO = YearMonth.of(2026, 10);
    private static final ZoneId SP = ZoneId.of("America/Sao_Paulo");

    private static NfseDocument nota(String prestador, String tomador, String dhEmi, LocalDate competencia) {
        return new NfseDocument("0".repeat(50), "1", prestador, tomador, OffsetDateTime.parse(dhEmi), competencia,
                new BigDecimal("10.00"), null, "100", "h");
    }

    @Test
    void emitidasSaoAsDaEmpresaComoPrestadoraERecebidasComoTomadora() {
        NfseDocument emitida = nota(EMPRESA, OUTRA, "2026-10-10T10:00:00-03:00", LocalDate.of(2026, 10, 1));
        NfseDocument recebida = nota(OUTRA, EMPRESA, "2026-10-10T10:00:00-03:00", LocalDate.of(2026, 10, 1));
        NfseScope emitidas = NfseScope.of("emitidas", "emissao");
        NfseScope recebidas = NfseScope.of(" RECEBIDAS ", "COMPETENCIA");

        assertThat(emitidas.pertence(emitida, EMPRESA, OUTUBRO, SP)).isTrue();
        assertThat(emitidas.pertence(recebida, EMPRESA, OUTUBRO, SP)).isFalse();
        assertThat(recebidas.pertence(recebida, EMPRESA, OUTUBRO, SP)).isTrue();
        assertThat(recebidas.pertence(emitida, EMPRESA, OUTUBRO, SP)).isFalse();
    }

    @Test
    void competenciaUsaDCompetEEmissaoUsaDhEmiNoFusoDoEscritorio() {
        // Emitida em 01/11 00:30 em Brasília (03:30Z), serviço de outubro.
        NfseDocument tardia = nota(EMPRESA, OUTRA, "2026-11-01T03:30:00Z", LocalDate.of(2026, 10, 1));
        assertThat(new NfseScope(NfseScope.Papel.EMITIDAS, NfseScope.Base.COMPETENCIA).pertence(tardia, EMPRESA, OUTUBRO, SP)).isTrue();
        assertThat(NfseScope.EMITIDAS_POR_EMISSAO.pertence(tardia, EMPRESA, OUTUBRO, SP)).isFalse();
        // Às 02:30Z ainda é 31/10 em Brasília.
        NfseDocument noLimite = nota(EMPRESA, OUTRA, "2026-11-01T02:30:00Z", null);
        assertThat(NfseScope.EMITIDAS_POR_EMISSAO.pertence(noLimite, EMPRESA, OUTUBRO, SP)).isTrue();
        // Sem dCompet, a competência cai para a emissão.
        assertThat(new NfseScope(NfseScope.Papel.EMITIDAS, NfseScope.Base.COMPETENCIA).pertence(noLimite, EMPRESA, OUTUBRO, SP)).isTrue();
    }

    @Test
    void municipalUsaCompetenciaQuandoExiste() {
        MunicipalNfse m = new MunicipalNfse("5", "X", OUTRA, EMPRESA, LocalDate.of(2026, 11, 2), BigDecimal.ONE,
                BigDecimal.ONE, false, false, "h", LocalDate.of(2026, 10, 1));
        assertThat(NfseScope.of("RECEBIDAS", "COMPETENCIA").pertence(m, EMPRESA, OUTUBRO)).isTrue();
        assertThat(NfseScope.of("RECEBIDAS", "EMISSAO").pertence(m, EMPRESA, OUTUBRO)).isFalse();
        assertThat(NfseScope.of("EMITIDAS", "COMPETENCIA").pertence(m, EMPRESA, OUTUBRO)).isFalse();
        assertThat(NfseScope.of("RECEBIDAS", "EMISSAO").noMes(OUTUBRO, null, null)).isFalse();
    }

    @Test
    void janelaDeEmissaoIncluiMesSeguinteSoPorCompetenciaENaoPassaDeHoje() {
        NfseScope comp = NfseScope.of("EMITIDAS", "COMPETENCIA");
        assertThat(comp.janelaDeEmissao(OUTUBRO, LocalDate.of(2026, 12, 9)))
                .containsExactly(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 30));
        assertThat(comp.janelaDeEmissao(YearMonth.of(2026, 11), LocalDate.of(2026, 12, 9)))
                .containsExactly(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 9));
        assertThat(NfseScope.EMITIDAS_POR_EMISSAO.janelaDeEmissao(OUTUBRO, LocalDate.of(2026, 12, 9)))
                .containsExactly(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 31));
        assertThat(comp.descricao()).isEqualTo("emitidas por competência");
        assertThat(NfseScope.of("RECEBIDAS", "EMISSAO").descricao()).isEqualTo("recebidas por data de emissão");
    }

    @Test
    void recusaValoresDesconhecidos() {
        assertThatThrownBy(() -> NfseScope.of("VENDAS", "EMISSAO")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new NfseScope(null, NfseScope.Base.EMISSAO)).isInstanceOf(NullPointerException.class);
    }
}
