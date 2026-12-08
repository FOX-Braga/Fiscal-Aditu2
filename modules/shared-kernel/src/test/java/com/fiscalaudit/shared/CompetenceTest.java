package com.fiscalaudit.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class CompetenceTest {

    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

    @Test
    void interpretaFormatoIso() {
        Competence novembro = Competence.parse("2026-11");
        assertThat(novembro).isEqualTo(Competence.of(2026, 11));
        assertThat(novembro.toString()).isEqualTo("2026-11");
        assertThat(novembro.firstDay()).isEqualTo(LocalDate.of(2026, 11, 1));
        assertThat(novembro.lastDay()).isEqualTo(LocalDate.of(2026, 11, 30));
    }

    @Test
    void consideraAnoBissexto() {
        assertThat(Competence.parse("2028-02").lastDay()).isEqualTo(LocalDate.of(2028, 2, 29));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "2026-13", "2026-00", "11/2026", "2026-1", "202611", "2026-11-01"})
    void rejeitaFormatoInvalido(String entrada) {
        assertThatThrownBy(() -> Competence.parse(entrada)).isInstanceOf(DomainValidationException.class);
    }

    @Test
    void rejeitaMesInvalidoENulo() {
        assertThatThrownBy(() -> Competence.of(2026, 13)).isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> new Competence(null)).isInstanceOf(DomainValidationException.class);
    }

    @Test
    void verificaPertinenciaDeData() {
        Competence novembro = Competence.parse("2026-11");
        assertThat(novembro.contains(LocalDate.of(2026, 11, 30))).isTrue();
        assertThat(novembro.contains(LocalDate.of(2026, 12, 1))).isFalse();
        assertThatThrownBy(() -> novembro.contains((LocalDate) null)).isInstanceOf(DomainValidationException.class);
    }

    @Test
    void instanteUtcDeDezembroPertenceANovembroNoFusoDaEmpresa() {
        // 01/12/2026 02:00 UTC = 30/11/2026 23:00 em São Paulo (UTC-3)
        Instant instante = LocalDate.of(2026, 12, 1).atTime(2, 0).toInstant(ZoneOffset.UTC);
        assertThat(Competence.parse("2026-11").contains(instante, SAO_PAULO)).isTrue();
        assertThat(Competence.parse("2026-12").contains(instante, SAO_PAULO)).isFalse();
        assertThat(Competence.parse("2026-12").contains(instante, ZoneOffset.UTC)).isTrue();
    }

    @Test
    void exigeInstanteEFuso() {
        Competence c = Competence.parse("2026-11");
        assertThatThrownBy(() -> c.contains(null, SAO_PAULO)).isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> c.contains(Instant.now(), null)).isInstanceOf(DomainValidationException.class);
    }

    @Test
    void ordenaCronologicamente() {
        assertThat(Competence.parse("2026-11")).isLessThan(Competence.parse("2026-12"));
        assertThat(Competence.parse("2027-01")).isGreaterThan(Competence.parse("2026-12"));
    }
}
