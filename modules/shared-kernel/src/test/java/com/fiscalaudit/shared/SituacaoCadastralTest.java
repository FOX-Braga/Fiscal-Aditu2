package com.fiscalaudit.shared;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class SituacaoCadastralTest {

    @ParameterizedTest
    @CsvSource({
        "ATIVA, ATIVA",
        "Ativa, ATIVA",
        "' ativa ', ATIVA",
        "SUSPENSA, SUSPENSA",
        "INAPTA, INAPTA",
        "BAIXADA, BAIXADA",
        "baixada, BAIXADA",
        "NULA, NULA"
    })
    void reconheceRotulosDaReceita(String rotulo, SituacaoCadastral esperada) {
        assertThat(SituacaoCadastral.fromRotulo(rotulo)).isEqualTo(esperada);
    }

    @ParameterizedTest
    @CsvSource({
        "01, NULA", "1, NULA",
        "2, ATIVA", "02, ATIVA", "' 2 ', ATIVA",
        "3, SUSPENSA", "03, SUSPENSA",
        "4, INAPTA", "04, INAPTA",
        "08, BAIXADA", "8, BAIXADA"
    })
    void reconheceCodigosDoLayoutOficial(String codigo, SituacaoCadastral esperada) {
        assertThat(SituacaoCadastral.fromCodigoRfb(codigo)).isEqualTo(esperada);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "0", "00", "5", "6", "7", "9", "10", "008", "-2", "2.0", "A", "ATIVA"})
    void codigoForaDaTabelaNuncaViraAtiva(String codigo) {
        assertThat(SituacaoCadastral.fromCodigoRfb(codigo)).isEqualTo(SituacaoCadastral.DESCONHECIDA);
    }

    @Test
    void ignoraAcentos() {
        assertThat(SituacaoCadastral.fromRotulo("ÁTIVA")).isEqualTo(SituacaoCadastral.ATIVA);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "ATIVO", "BAIXADO", "02", "08", "ATIVA SUSPENSA", "INATIVA"})
    void rotuloAusenteOuDesconhecidoNuncaViraAtiva(String rotulo) {
        SituacaoCadastral situacao = SituacaoCadastral.fromRotulo(rotulo);

        assertThat(situacao).isEqualTo(SituacaoCadastral.DESCONHECIDA);
        assertThat(situacao.ativa()).isFalse();
        assertThat(situacao.exigeAtencao()).isTrue();
    }

    @Test
    void somenteAtivaEstaAtivaENaoExigeAtencao() {
        for (SituacaoCadastral situacao : SituacaoCadastral.values()) {
            boolean ehAtiva = situacao == SituacaoCadastral.ATIVA;
            assertThat(situacao.ativa()).as(situacao.name()).isEqualTo(ehAtiva);
            assertThat(situacao.exigeAtencao()).as(situacao.name()).isEqualTo(!ehAtiva);
        }
    }

    @Test
    void baixadaEhEncerradaENaoAtiva() {
        SituacaoCadastral baixada = SituacaoCadastral.fromRotulo("BAIXADA");

        assertThat(baixada.baixada()).isTrue();
        assertThat(baixada.encerrada()).isTrue();
        assertThat(baixada.ativa()).isFalse();
    }

    @Test
    void encerradaAbrangeSomenteBaixadaENula() {
        assertThat(SituacaoCadastral.NULA.encerrada()).isTrue();
        assertThat(SituacaoCadastral.NULA.baixada()).isFalse();
        assertThat(SituacaoCadastral.SUSPENSA.encerrada()).isFalse();
        assertThat(SituacaoCadastral.INAPTA.encerrada()).isFalse();
        assertThat(SituacaoCadastral.ATIVA.encerrada()).isFalse();
        assertThat(SituacaoCadastral.DESCONHECIDA.encerrada()).isFalse();
    }
}
