package com.fiscalaudit.api.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;

import org.junit.jupiter.api.Test;

class AutomationScheduleTest {
    // 10/12/2026 10:00 em Brasília (UTC-3, sem horário de verão).
    private static final Instant NOW = Instant.parse("2026-12-10T13:00:00Z");

    @Test
    void primeiraExecucaoEHojeSeOHorarioAindaNaoPassouSenaoAmanha() {
        assertThat(AutomationSchedule.firstRun(LocalTime.of(18, 30), NOW)).isEqualTo(Instant.parse("2026-12-10T21:30:00Z"));
        assertThat(AutomationSchedule.firstRun(LocalTime.of(6, 0), NOW)).isEqualTo(Instant.parse("2026-12-11T09:00:00Z"));
        assertThat(AutomationSchedule.firstRun(LocalTime.of(10, 0), NOW)).isEqualTo(Instant.parse("2026-12-11T13:00:00Z"));
    }

    @Test
    void proximaExecucaoAvancaEmPassosDoIntervaloEPulaAsPerdidas() {
        Instant due = Instant.parse("2026-12-10T09:00:00Z");
        assertThat(AutomationSchedule.nextAfter(due, 7, NOW)).isEqualTo(Instant.parse("2026-12-17T09:00:00Z"));
        // API desligada por 20 dias: não acumula execuções; a próxima fica no futuro, mantendo o passo de 7 dias.
        Instant stale = Instant.parse("2026-11-20T09:00:00Z");
        assertThat(AutomationSchedule.nextAfter(stale, 7, NOW)).isEqualTo(Instant.parse("2026-12-11T09:00:00Z"));
        assertThatThrownBy(() -> AutomationSchedule.nextAfter(due, 0, NOW)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void competenciaUsaOFusoDoEscritorioEViraOAno() {
        // 01/01/2027 01:00 UTC ainda é 31/12/2026 em Brasília.
        Instant virada = Instant.parse("2027-01-01T01:00:00Z");
        assertThat(AutomationSchedule.competence(virada, 0)).isEqualTo(YearMonth.of(2026, 12));
        assertThat(AutomationSchedule.competence(virada, 1)).isEqualTo(YearMonth.of(2026, 11));
        assertThat(AutomationSchedule.competence(Instant.parse("2027-01-05T12:00:00Z"), 1)).isEqualTo(YearMonth.of(2026, 12));
    }

    @Test
    void ambasAuditaEmitidasERecebidas() {
        assertThat(AutomationSchedule.papeis("AMBAS")).containsExactly("EMITIDAS", "RECEBIDAS");
        assertThat(AutomationSchedule.papeis("RECEBIDAS")).isEqualTo(List.of("RECEBIDAS"));
    }
}
