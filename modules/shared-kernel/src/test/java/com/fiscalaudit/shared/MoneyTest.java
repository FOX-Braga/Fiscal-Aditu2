package com.fiscalaudit.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MoneyTest {

    @Test
    void normalizaParaDuasCasasSemAlterarOValor() {
        assertThat(Money.of(new BigDecimal("10")).amount()).isEqualByComparingTo("10.00");
        assertThat(Money.of(new BigDecimal("10")).amount().scale()).isEqualTo(2);
        assertThat(Money.of(new BigDecimal("10.5")).toString()).isEqualTo("10.50");
    }

    @Test
    void valoresNumericamenteIguaisSaoIguaisIndependenteDaEscala() {
        Money a = Money.of(new BigDecimal("100.0"));
        Money b = Money.of(new BigDecimal("100.00"));
        assertThat(a).isEqualTo(b);
        assertThat(a).hasSameHashCodeAs(b);
        assertThat(a.compareTo(b)).isZero();
    }

    @Test
    void zerosAlemDaSegundaCasaNaoSaoArredondamento() {
        assertThat(Money.of(new BigDecimal("90.000")).amount()).isEqualByComparingTo("90.00");
    }

    @Test
    void rejeitaTerceiraCasaDecimalSignificativaEmVezDeArredondar() {
        assertThatThrownBy(() -> Money.of(new BigDecimal("90.005")))
                .isInstanceOf(DomainValidationException.class)
                .hasMessageContaining("casas decimais");
    }

    @Test
    void diferencaDeUmCentavoEDetectada() {
        Money referencia = Money.parse("90.00");
        Money sieg = Money.parse("90.01");
        assertThat(referencia).isNotEqualTo(sieg);
        assertThat(sieg.minus(referencia)).isEqualTo(Money.parse("0.01"));
    }

    @Test
    void somaESubtraiComPrecisaoExata() {
        Money total = Money.zero();
        for (int i = 0; i < 10; i++) {
            total = total.plus(Money.parse("0.10"));
        }
        assertThat(total).isEqualTo(Money.parse("1.00"));
        assertThat(Money.parse("90.00").minus(Money.parse("95.00"))).isEqualTo(Money.parse("-5.00"));
    }

    @Test
    void informaSinal() {
        assertThat(Money.zero().isZero()).isTrue();
        assertThat(Money.parse("0.00").isZero()).isTrue();
        assertThat(Money.parse("-0.01").isNegative()).isTrue();
        assertThat(Money.parse("0.01").isNegative()).isFalse();
        assertThat(Money.parse("0.01").isZero()).isFalse();
    }

    @Test
    void ordenaPorValor() {
        List<Money> valores = new ArrayList<>(List.of(Money.parse("300.00"), Money.parse("-1.00"), Money.parse("90.00")));
        Collections.sort(valores);
        assertThat(valores).containsExactly(Money.parse("-1.00"), Money.parse("90.00"), Money.parse("300.00"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "1.234,56", "1,50", "R$ 10,00", "10.", ".5", "1e3", "10.123", "abc", "--1"})
    void parseRejeitaFormatosAmbiguosOuRegionais(String texto) {
        assertThatThrownBy(() -> Money.parse(texto)).isInstanceOf(DomainValidationException.class);
    }

    @Test
    void parseAceitaEspacosNasBordas() {
        assertThat(Money.parse(" 250.5 ")).isEqualTo(Money.parse("250.50"));
    }

    @Test
    void rejeitaNulos() {
        assertThatThrownBy(() -> Money.of(null)).isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> Money.parse(null)).isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> Money.zero().plus(null)).isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> Money.zero().minus(null)).isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> Money.zero().compareTo(null)).isInstanceOf(DomainValidationException.class);
    }

    @Test
    void naoEIgualAOutrosTipos() {
        assertThat(Money.zero()).isNotEqualTo(BigDecimal.ZERO);
        assertThat(Money.zero().equals(null)).isFalse();
    }
}
