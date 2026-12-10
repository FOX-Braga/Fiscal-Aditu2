package com.fiscalaudit.api.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Agenda e execução do lote com banco e worker simulados; empresas e números fictícios. */
class AuditAutomationTest {
    private static final Instant NOW = Instant.parse("2026-12-10T13:00:00Z");
    private static final UUID BATCH = UUID.fromString("7d0c3c9e-0000-4000-8000-000000000001");
    private static final YearMonth NOV = YearMonth.of(2026, 11);

    private final AutomationStore store = mock(AutomationStore.class);
    private final CompanyAudits audits = mock(CompanyAudits.class);
    private AuditAutomation automation;

    @BeforeEach
    void setUp() {
        automation = new AuditAutomation(store, audits, Clock.fixed(NOW, ZoneOffset.UTC), Runnable::run, null);
    }

    private static AutomationSchedule schedule(boolean enabled, Instant next) {
        return new AutomationSchedule(enabled, 7, LocalTime.of(6, 0), 1, "AMBAS", "COMPETENCIA", next, UUID.randomUUID(), NOW);
    }

    private static AutomationStore.Item item(String name, String papel) {
        return new AutomationStore.Item(UUID.nameUUIDFromBytes(name.getBytes()), name, "11222333000181", papel, "PENDENTE",
                null, null, null, null, null, null);
    }

    private static CompanyAudits.Run run(String status, int missing) {
        return new CompanyAudits.Run(UUID.randomUUID(), "2026-11", status,
                new CompanyAudits.Summary(10, 10 - missing, 10 - missing, missing, missing, 0, 0),
                NOW.toString(), NOW.toString(), null, "EMITIDAS", "COMPETENCIA");
    }

    @Test
    void naoDisparaAntesDaDataNemComAAgendaDesligada() {
        when(store.schedule()).thenReturn(Optional.of(schedule(true, NOW.plusSeconds(60))));
        assertThat(automation.tick()).isEmpty();
        when(store.schedule()).thenReturn(Optional.of(schedule(false, null)));
        assertThat(automation.tick()).isEmpty();
        verify(store, never()).claimDue(any(), any());
        verify(store, never()).startBatch(anyString(), anyString(), anyString(), anyString(), any(), any(), any());
    }

    @Test
    void execucaoVencidaReservaAProximaDataEAuditaOMesAnterior() {
        Instant due = Instant.parse("2026-12-10T09:00:00Z");
        when(store.schedule()).thenReturn(Optional.of(schedule(true, due)));
        when(store.claimDue(due, Instant.parse("2026-12-17T09:00:00Z"))).thenReturn(true);
        when(store.startBatch(eq("AGENDADA"), eq("2026-11"), eq("AMBAS"), eq("COMPETENCIA"), isNull(),
                eq(List.of("EMITIDAS", "RECEBIDAS")), eq(NOW))).thenReturn(Optional.of(BATCH));
        when(store.items(BATCH)).thenReturn(List.of());

        assertThat(automation.tick()).contains(BATCH);
        verify(store).finishBatch(BATCH, "CONCLUIDA", NOW);
    }

    @Test
    void quemPerdeAReservaNaoDisparaOutroLote() {
        Instant due = Instant.parse("2026-12-10T09:00:00Z");
        when(store.schedule()).thenReturn(Optional.of(schedule(true, due)));
        when(store.claimDue(any(), any())).thenReturn(false);
        assertThat(automation.tick()).isEmpty();
        verify(store, never()).startBatch(anyString(), anyString(), anyString(), anyString(), any(), any(), any());
    }

    @Test
    void cadaEmpresaTemSeuResultadoEUmaFalhaNaoParaOLote() throws Exception {
        var semCertificado = item("Empresa Sem Certificado (teste)", "EMITIDAS");
        var comFaltas = item("Empresa Com Faltas (teste)", "EMITIDAS");
        var quebrada = item("Empresa Quebrada (teste)", "RECEBIDAS");
        when(store.items(BATCH)).thenReturn(List.of(semCertificado, comFaltas, quebrada));
        when(audits.unavailableReason(semCertificado.companyId())).thenReturn("Cadastre o certificado.");
        CompanyAudits.Run faltas = run("CONCLUIDA", 3);
        when(audits.runNow(any(), eq(NOV), eq("EMITIDAS"), eq("COMPETENCIA"))).thenReturn(faltas);
        when(audits.runNow(any(), eq(NOV), eq("RECEBIDAS"), eq("COMPETENCIA"))).thenThrow(new IllegalStateException("disco cheio"));

        automation.process(BATCH, NOV, "COMPETENCIA");

        verify(store).itemFinished(BATCH, semCertificado.companyId(), "EMITIDAS", "IGNORADA", null, null,
                "Cadastre o certificado.", NOW);
        verify(store).itemFinished(BATCH, comFaltas.companyId(), "EMITIDAS", "CONCLUIDA", faltas.id(), faltas.summary(), null, NOW);
        verify(store).itemFinished(BATCH, quebrada.companyId(), "RECEBIDAS", "FALHOU", null, null, "disco cheio", NOW);
        verify(store).finishBatch(BATCH, "CONCLUIDA", NOW);
        verify(audits, never()).runNow(eq(new AccessStore.Company(semCertificado.companyId(), semCertificado.cnpj(),
                semCertificado.companyName())), any(), anyString(), anyString());
    }

    @Test
    void quedaRapidaDoBancoNaoParaOLoteNemPerdeOResultado() throws Exception {
        var waits = new java.util.ArrayList<Long>();
        automation = new AuditAutomation(store, audits, Clock.fixed(NOW, ZoneOffset.UTC), Runnable::run, null, waits::add);
        var primeira = item("Primeira (teste)", "EMITIDAS");
        var segunda = item("Segunda (teste)", "EMITIDAS");
        var down = new org.springframework.jdbc.CannotGetJdbcConnectionException("the database system is in recovery mode");
        when(store.items(BATCH)).thenThrow(down).thenReturn(List.of(primeira, segunda));
        CompanyAudits.Run ok = run("CONCLUIDA", 0);
        when(audits.runNow(any(), eq(NOV), eq("EMITIDAS"), eq("COMPETENCIA"))).thenReturn(ok);
        doThrow(down).doThrow(down).doNothing().when(store)
                .itemFinished(BATCH, primeira.companyId(), "EMITIDAS", "CONCLUIDA", ok.id(), ok.summary(), null, NOW);
        doThrow(down).doNothing().when(store).finishBatch(BATCH, "CONCLUIDA", NOW);

        automation.process(BATCH, NOV, "COMPETENCIA");

        verify(store, times(3)).itemFinished(BATCH, primeira.companyId(), "EMITIDAS", "CONCLUIDA", ok.id(), ok.summary(), null, NOW);
        verify(store).itemFinished(BATCH, segunda.companyId(), "EMITIDAS", "CONCLUIDA", ok.id(), ok.summary(), null, NOW);
        verify(store, times(2)).finishBatch(BATCH, "CONCLUIDA", NOW);
        verify(store, never()).finishBatch(BATCH, "INTERROMPIDA", NOW);
        // uma espera por falha, crescentes, com variação de até 20%
        assertThat(waits).hasSize(4);
        assertThat(waits.get(0)).isBetween(2000L, 2400L);
        assertThat(waits.get(2)).isBetween(5000L, 6000L);
    }

    @Test
    void bancoForaPorMuitoTempoInterrompeOLoteEErroDeProgramaNaoERepetido() throws Exception {
        var waits = new java.util.ArrayList<Long>();
        automation = new AuditAutomation(store, audits, Clock.fixed(NOW, ZoneOffset.UTC), Runnable::run, null, waits::add);
        var down = new org.springframework.jdbc.CannotGetJdbcConnectionException("connection refused");
        when(store.items(BATCH)).thenThrow(down);
        doThrow(down).when(store).finishBatch(any(), anyString(), any());

        automation.process(BATCH, NOV, "COMPETENCIA");

        int attempts = AuditAutomation.DB_RETRY_SECONDS.size() + 1;
        verify(store, times(attempts)).items(BATCH);
        verify(store, times(attempts)).finishBatch(BATCH, "INTERROMPIDA", NOW);
        assertThat(waits).hasSize(2 * AuditAutomation.DB_RETRY_SECONDS.size());
        verify(audits).portfolioRunning(false);

        var bug = new org.springframework.jdbc.BadSqlGrammarException("x", "select", new java.sql.SQLException("syntax"));
        org.mockito.Mockito.reset(store);
        waits.clear();
        when(store.items(BATCH)).thenThrow(bug);

        automation.process(BATCH, NOV, "COMPETENCIA");

        verify(store, times(1)).items(BATCH);
        verify(store).finishBatch(BATCH, "INTERROMPIDA", NOW);
        assertThat(waits).isEmpty();
    }

    @Test
    void cancelarTerminaAEmpresaAtualENaoComecaAsSeguintes() throws Exception {
        var primeira = item("Primeira (teste)", "EMITIDAS");
        var segunda = item("Segunda (teste)", "EMITIDAS");
        when(store.startBatch(anyString(), anyString(), anyString(), anyString(), any(), any(), any()))
                .thenReturn(Optional.of(BATCH));
        when(store.items(BATCH)).thenReturn(List.of(primeira, segunda));
        when(audits.runNow(any(), any(), anyString(), anyString())).thenAnswer(call -> {
            assertThat(automation.cancel(BATCH)).isTrue();
            return run("CONCLUIDA", 0);
        });

        automation.runNow(NOV, "EMITIDAS", "COMPETENCIA", UUID.randomUUID());

        verify(audits).runNow(eq(new AccessStore.Company(primeira.companyId(), primeira.cnpj(), primeira.companyName())),
                eq(NOV), eq("EMITIDAS"), eq("COMPETENCIA"));
        verify(store, never()).itemRunning(BATCH, segunda.companyId(), "EMITIDAS");
        verify(store).finishBatch(BATCH, "CANCELADA", NOW);
        var order = inOrder(audits);
        order.verify(audits).portfolioRunning(true);
        order.verify(audits).portfolioRunning(false);
        assertThat(automation.cancel(BATCH)).isFalse();
    }

    @Test
    void loteManualRecusaCompetenciaFuturaELoteSimultaneo() {
        assertThatThrownBy(() -> automation.runNow(YearMonth.of(2027, 1), "AMBAS", "COMPETENCIA", UUID.randomUUID()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        when(store.startBatch(anyString(), anyString(), anyString(), anyString(), any(), any(), any())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> automation.runNow(NOV, "AMBAS", "COMPETENCIA", UUID.randomUUID()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void agendaAtivaSemDataComecaNoProximoHorarioEDataPassadaERecusada() {
        var request = new AuditAutomation.ScheduleRequest(true, 7, "06:00", null, 1, "AMBAS", "COMPETENCIA");
        assertThat(automation.saveSchedule(request, UUID.randomUUID()).nextRunAt()).isEqualTo(Instant.parse("2026-12-11T09:00:00Z"));
        var passada = new AuditAutomation.ScheduleRequest(true, 7, "06:00", "2026-12-10", 1, "AMBAS", "COMPETENCIA");
        assertThatThrownBy(() -> automation.saveSchedule(passada, UUID.randomUUID()))
                .isInstanceOf(ResponseStatusException.class);
        var invalida = new AuditAutomation.ScheduleRequest(true, 7, "06:00", "2026-02-31", 1, "AMBAS", "COMPETENCIA");
        assertThatThrownBy(() -> automation.saveSchedule(invalida, UUID.randomUUID()))
                .isInstanceOf(ResponseStatusException.class);
        var desligada = new AuditAutomation.ScheduleRequest(false, 7, "06:00", null, 1, "AMBAS", "COMPETENCIA");
        assertThat(automation.saveSchedule(desligada, UUID.randomUUID()).nextRunAt()).isNull();
    }

    @Test
    void precisaDeAtencaoQuemTemDiferencaOuFicouSemResultado() {
        var ok = new AutomationStore.Item(UUID.randomUUID(), "A", "1", "EMITIDAS", "CONCLUIDA", null, 0, 0, 0, null, NOW);
        var faltando = new AutomationStore.Item(UUID.randomUUID(), "B", "1", "EMITIDAS", "CONCLUIDA", null, 2, 0, 0, null, NOW);
        var soSieg = new AutomationStore.Item(UUID.randomUUID(), "C", "1", "EMITIDAS", "CONCLUIDA_COM_AVISOS", null, 0, 0, 1, null, NOW);
        var inconclusiva = new AutomationStore.Item(UUID.randomUUID(), "D", "1", "EMITIDAS", "INCONCLUSIVA", null, null, null, null, null, NOW);
        assertThat(AuditAutomation.needsAttention(ok)).isFalse();
        assertThat(AuditAutomation.needsAttention(faltando)).isTrue();
        assertThat(AuditAutomation.needsAttention(soSieg)).isTrue();
        assertThat(AuditAutomation.needsAttention(inconclusiva)).isTrue();
    }
}
