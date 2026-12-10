package com.fiscalaudit.api.access;

import java.time.Instant;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Agenda da auditoria automática da carteira: a cada {@code intervalDays} dias, no horário {@code runTime} de Brasília,
 * audita todas as empresas na competência escolhida. As datas são calculadas no fuso do escritório, então o horário
 * de parede se mantém.
 */
record AutomationSchedule(boolean enabled, int intervalDays, LocalTime runTime, int monthOffset, String papel, String base,
                          Instant nextRunAt, UUID updatedBy, Instant updatedAt) {

    static final ZoneId OFFICE_ZONE = ZoneId.of("America/Sao_Paulo");
    static final List<String> PAPEIS = List.of("EMITIDAS", "RECEBIDAS", "AMBAS");

    /** Padrão sugerido na tela antes do primeiro cadastro: semanal, 06:00, mês anterior, emitidas e recebidas. */
    static AutomationSchedule defaults() {
        return new AutomationSchedule(false, 7, LocalTime.of(6, 0), 1, "AMBAS", "COMPETENCIA", null, null, null);
    }

    /** Primeira ocorrência do horário estritamente depois de {@code now}: hoje, se ainda não passou; senão, amanhã. */
    static Instant firstRun(LocalTime time, Instant now) {
        ZonedDateTime local = now.atZone(OFFICE_ZONE);
        ZonedDateTime candidate = local.toLocalDate().atTime(time).atZone(OFFICE_ZONE);
        return (candidate.toInstant().isAfter(now) ? candidate : candidate.plusDays(1)).toInstant();
    }

    /**
     * Próxima execução depois de {@code previous}, em passos de {@code intervalDays}, pulando as que ficaram no passado
     * (por exemplo, com a API desligada por dias). Nunca devolve um instante anterior ou igual a {@code now}.
     */
    static Instant nextAfter(Instant previous, int intervalDays, Instant now) {
        if (intervalDays < 1) throw new IllegalArgumentException("intervalo inválido");
        ZonedDateTime next = previous.atZone(OFFICE_ZONE).plusDays(intervalDays);
        while (!next.toInstant().isAfter(now)) next = next.plusDays(intervalDays);
        return next.toInstant();
    }

    /** Competência auditada numa execução: o mês da execução ou o anterior, no fuso do escritório. */
    static YearMonth competence(Instant runAt, int monthOffset) {
        return YearMonth.from(runAt.atZone(OFFICE_ZONE)).minusMonths(monthOffset);
    }

    /** Tipos de nota auditados por empresa: um ou os dois. */
    static List<String> papeis(String papel) {
        return "AMBAS".equals(papel) ? List.of("EMITIDAS", "RECEBIDAS") : List.of(papel);
    }
}
