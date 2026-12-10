package com.fiscalaudit.api.access;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** Regras da automação no PostgreSQL real (banco descartável): reserva única, lote único, itens e contagens. */
@EnabledIfEnvironmentVariable(named = "FA_ACCESS_TEST_DB_URL", matches = ".+")
class AutomationStorePostgresTest {
    @Test
    void reservaUnicaLoteUnicoEContagensDoLote() {
        var access = new IdentityConfiguration().accessStore(System.getenv("FA_ACCESS_TEST_DB_URL"),
                System.getenv("FA_ACCESS_TEST_DB_USER"), System.getenv("FA_ACCESS_TEST_DB_PASSWORD"),
                UUID.randomUUID(), Optional.empty());
        var store = new AutomationStore(access.jdbc());
        access.jdbc().sql("DELETE FROM fiscal_access.audit_batch").update();
        access.jdbc().sql("DELETE FROM fiscal_access.audit_schedule").update();
        access.addCompany("99887766000105", "Beta Serviços (teste)");
        access.addCompany("88776655000105", "Alfa Comércio (teste)");
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant due = now.minusSeconds(60);

        store.saveSchedule(new AutomationSchedule(true, 7, LocalTime.of(6, 0), 1, "AMBAS", "COMPETENCIA", due, UUID.randomUUID(), now));
        assertThat(store.schedule()).get().extracting(AutomationSchedule::nextRunAt).isEqualTo(due);
        Instant next = due.plus(7, ChronoUnit.DAYS);
        assertThat(store.claimDue(due, next)).isTrue();
        assertThat(store.claimDue(due, next)).isFalse();
        assertThat(store.schedule()).get().extracting(AutomationSchedule::nextRunAt).isEqualTo(next);

        UUID batch = store.startBatch("AGENDADA", "2026-11", "AMBAS", "COMPETENCIA", null, List.of("EMITIDAS", "RECEBIDAS"), now)
                .orElseThrow();
        assertThat(store.startBatch("MANUAL", "2026-11", "AMBAS", "COMPETENCIA", null, List.of("EMITIDAS"), now)).isEmpty();
        // O banco descartável pode ter empresas de outros testes; aqui só importam as deste teste.
        List<AutomationStore.Item> all = store.items(batch);
        List<AutomationStore.Item> items = all.stream().filter(i -> i.companyName().endsWith("(teste)")).toList();
        assertThat(items).extracting(i -> i.companyName() + "/" + i.papel()).containsExactly(
                "Alfa Comércio (teste)/EMITIDAS", "Alfa Comércio (teste)/RECEBIDAS",
                "Beta Serviços (teste)/EMITIDAS", "Beta Serviços (teste)/RECEBIDAS");

        UUID alfa = items.getFirst().companyId();
        UUID beta = items.getLast().companyId();
        store.itemRunning(batch, alfa, "EMITIDAS");
        store.itemFinished(batch, alfa, "EMITIDAS", "CONCLUIDA", UUID.randomUUID(),
                new CompanyAudits.Summary(10, 8, 8, 2, 2, 0, 0), null, now);
        store.itemFinished(batch, alfa, "RECEBIDAS", "CONCLUIDA", UUID.randomUUID(),
                new CompanyAudits.Summary(5, 5, 5, 0, 0, 0, 0), null, now);
        store.itemFinished(batch, beta, "EMITIDAS", "INCONCLUSIVA", UUID.randomUUID(), null, "x".repeat(600), now);
        store.finishBatch(batch, "CONCLUIDA", now);

        var summary = store.recentBatches(5).getFirst();
        assertThat(summary.id()).isEqualTo(batch);
        assertThat(summary.status()).isEqualTo("CONCLUIDA");
        assertThat(summary.total()).isEqualTo(all.size());
        assertThat(summary.done()).isEqualTo(all.size());
        assertThat(summary.mismatched()).isEqualTo(1);
        assertThat(summary.unresolved()).isEqualTo(1);
        var after = store.items(batch).stream().filter(i -> i.companyName().endsWith("(teste)")).toList();
        assertThat(after.getLast().status()).isEqualTo("CANCELADA");
        assertThat(after.get(2).message()).hasSize(500);
        assertThat(after.getFirst().missing()).isEqualTo(2);

        UUID second = store.startBatch("MANUAL", "2026-11", "EMITIDAS", "COMPETENCIA", null, List.of("EMITIDAS"),
                now.plusSeconds(1)).orElseThrow();
        assertThat(store.interruptRunning(now)).containsExactly(second);
        assertThat(store.recentBatches(1).getFirst().status()).isEqualTo("INTERROMPIDA");
    }
}
