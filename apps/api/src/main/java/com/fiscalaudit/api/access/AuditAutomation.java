package com.fiscalaudit.api.access;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Auditoria automática da carteira. A cada intervalo configurado, audita todas as empresas, uma por vez, com o
 * mesmo worker somente leitura das auditorias manuais. O resultado de cada empresa fica no banco para avisar o gestor
 * sobre as empresas cujas notas não batem.
 *
 * <p>A verificação da agenda roda a cada minuto. A reserva da execução vencida é feita no banco
 * ({@link AutomationStore#claimDue}), e o banco aceita um só lote em execução: duas instâncias da API não disparam
 * o mesmo lote. Se a API ficar desligada, as execuções perdidas não se acumulam; roda uma e a agenda segue.
 */
@Service
@Profile("identity")
class AuditAutomation {
    private static final Logger LOG = LoggerFactory.getLogger("fiscal-audit.automacao");
    private static final List<String> PROBLEMS = List.of("INCONCLUSIVA", "FALHOU", "TEMPO_ESGOTADO", "IGNORADA");
    /**
     * Esperas entre tentativas de gravar o andamento do lote quando o banco cai (cerca de 7 minutos no total, com
     * variação aleatória de até 20%). Uma queda rápida do PostgreSQL não para mais o lote.
     */
    static final List<Long> DB_RETRY_SECONDS = List.of(2L, 5L, 10L, 20L, 40L, 60L, 120L, 180L);

    private final AutomationStore store;
    private final CompanyAudits audits;
    private final Clock clock;
    private final Executor runner;
    private final ScheduledExecutorService ticker;
    private final Sleeper sleeper;
    private volatile UUID current;
    private volatile boolean cancelRequested;

    @Autowired
    AuditAutomation(AutomationStore store, CompanyAudits audits) {
        this(store, audits, Clock.systemUTC(),
                Executors.newSingleThreadExecutor(Thread.ofPlatform().name("auditoria-automatica").daemon().factory()),
                Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().name("agenda-auditoria").daemon().factory()));
    }

    AuditAutomation(AutomationStore store, CompanyAudits audits, Clock clock, Executor runner,
                    ScheduledExecutorService ticker) {
        this(store, audits, clock, runner, ticker, Thread::sleep);
    }

    AuditAutomation(AutomationStore store, CompanyAudits audits, Clock clock, Executor runner,
                    ScheduledExecutorService ticker, Sleeper sleeper) {
        this.sleeper = sleeper;
        this.store = store;
        this.audits = audits;
        this.clock = clock;
        this.runner = runner;
        this.ticker = ticker;
    }

    @PostConstruct
    void start() {
        List<UUID> interrupted = store.interruptRunning(clock.instant());
        if (!interrupted.isEmpty()) LOG.warn("Lotes interrompidos pela parada da API: {}", interrupted);
        if (ticker != null) ticker.scheduleWithFixedDelay(this::safeTick, 30, 60, TimeUnit.SECONDS);
    }

    private void safeTick() {
        try {
            tick();
        } catch (RuntimeException error) {
            // falha transitória do banco: a próxima verificação tenta de novo
            LOG.warn("Falha ao verificar a agenda de auditoria: {}", error.toString());
        }
    }

    /** Dispara o lote agendado se a data venceu. Devolve o lote iniciado, se houver. */
    Optional<UUID> tick() {
        Instant now = clock.instant();
        Optional<AutomationSchedule> found = store.schedule();
        if (found.isEmpty() || !found.get().enabled() || found.get().nextRunAt() == null
                || found.get().nextRunAt().isAfter(now)) {
            return Optional.empty();
        }
        AutomationSchedule s = found.get();
        Instant next = AutomationSchedule.nextAfter(s.nextRunAt(), s.intervalDays(), now);
        if (!store.claimDue(s.nextRunAt(), next)) return Optional.empty();
        YearMonth month = AutomationSchedule.competence(s.nextRunAt(), s.monthOffset());
        Optional<UUID> batch = launch("AGENDADA", month, s.papel(), s.base(), null);
        if (batch.isEmpty()) LOG.warn("Execução agendada de {} pulada: já havia um lote em andamento.", s.nextRunAt());
        return batch;
    }

    /** Salva a agenda. Ativa: primeira execução na data informada (ou na próxima ocorrência do horário). */
    AutomationSchedule saveSchedule(ScheduleRequest request, UUID actor) {
        Instant now = clock.instant();
        LocalTime time = LocalTime.parse(request.runTime());
        Instant first = null;
        if (request.enabled()) {
            if (request.startDate() == null) {
                first = AutomationSchedule.firstRun(time, now);
            } else {
                try {
                    first = LocalDate.parse(request.startDate()).atTime(time).atZone(AutomationSchedule.OFFICE_ZONE).toInstant();
                } catch (java.time.format.DateTimeParseException invalid) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Data de início inválida.");
                }
                if (!first.isAfter(now)) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A primeira execução precisa ser no futuro.");
                }
            }
        }
        var schedule = new AutomationSchedule(request.enabled(), request.intervalDays(), time, request.monthOffset(),
                request.papel(), request.base(), first, actor, now);
        store.saveSchedule(schedule);
        LOG.info("Agenda de auditoria {} por {}: a cada {} dia(s), {}, próxima {}", request.enabled() ? "ativada" : "desativada",
                actor, request.intervalDays(), time, first);
        return schedule;
    }

    /** Auditoria da carteira agora, pedida pelo administrador. */
    UUID runNow(YearMonth month, String papel, String base, UUID actor) {
        if (month.isAfter(YearMonth.now(clock.withZone(AutomationSchedule.OFFICE_ZONE)))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A competência não pode estar no futuro.");
        }
        return launch("MANUAL", month, papel, base, actor).orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                "Já existe uma auditoria da carteira em andamento."));
    }

    /** Pede o cancelamento: a empresa em auditoria termina e as seguintes não começam. */
    boolean cancel(UUID batch) {
        if (!batch.equals(current)) return false;
        cancelRequested = true;
        return true;
    }

    State state() {
        List<AutomationStore.Batch> batches = store.recentBatches(10);
        AutomationStore.Batch running = batches.stream().filter(b -> "EM_EXECUCAO".equals(b.status())).findFirst().orElse(null);
        AutomationStore.Batch latest = batches.stream().filter(b -> !"EM_EXECUCAO".equals(b.status())).findFirst().orElse(null);
        List<AutomationStore.Item> attention = latest == null ? List.of() : store.items(latest.id()).stream()
                .filter(AuditAutomation::needsAttention).toList();
        AutomationStore.Item now = running == null ? null : store.items(running.id()).stream()
                .filter(i -> "EM_EXECUCAO".equals(i.status())).findFirst().orElse(null);
        var schedule = store.schedule();
        return new State(schedule.isPresent(), schedule.orElseGet(AutomationSchedule::defaults), running, now,
                cancelRequested && running != null, latest, attention, batches);
    }

    List<AutomationStore.Item> items(UUID batch) {
        return store.items(batch);
    }

    /** Empresa com nota faltando, divergente ou só no SIEG, ou sem resultado final. */
    static boolean needsAttention(AutomationStore.Item item) {
        if (PROBLEMS.contains(item.status())) return true;
        return n(item.missing()) + n(item.divergent()) + n(item.onlySieg()) > 0;
    }

    private static int n(Integer value) {
        return value == null ? 0 : value;
    }

    private Optional<UUID> launch(String origin, YearMonth month, String papel, String base, UUID actor) {
        Optional<UUID> created = store.startBatch(origin, month.toString(), papel, base, actor,
                AutomationSchedule.papeis(papel), clock.instant());
        created.ifPresent(id -> {
            current = id;
            cancelRequested = false;
            audits.portfolioRunning(true);
            LOG.info("Auditoria da carteira {} iniciada ({}): competência {}, {}, {}", id, origin, month, papel, base);
            try {
                runner.execute(() -> process(id, month, base));
            } catch (RuntimeException error) {
                finish(id, "INTERROMPIDA");
                throw error;
            }
        });
        return created;
    }

    /** Audita os itens do lote em ordem. Uma falha numa empresa fica registrada nela e não para o lote. */
    void process(UUID batch, YearMonth month, String base) {
        String outcome = "CONCLUIDA";
        try {
            for (AutomationStore.Item item : durable("ler os itens do lote", () -> store.items(batch))) {
                if (cancelRequested) {
                    outcome = "CANCELADA";
                    break;
                }
                if (Thread.currentThread().isInterrupted()) {
                    outcome = "INTERROMPIDA";
                    break;
                }
                auditOne(batch, item, month, base);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            outcome = "INTERROMPIDA";
        } catch (RuntimeException error) {
            LOG.error("Auditoria da carteira {} parou: {}", batch, error.toString());
            outcome = "INTERROMPIDA";
        } finally {
            finish(batch, outcome);
        }
    }

    private void auditOne(UUID batch, AutomationStore.Item item, YearMonth month, String base) throws InterruptedException {
        var company = new AccessStore.Company(item.companyId(), item.cnpj(), item.companyName());
        String reason = audits.unavailableReason(company.id());
        if (reason != null) {
            durable("registrar empresa ignorada", () -> store.itemFinished(batch, company.id(), item.papel(), "IGNORADA",
                    null, null, reason, clock.instant()));
            return;
        }
        durable("marcar empresa em auditoria", () -> store.itemRunning(batch, company.id(), item.papel()));
        String status;
        UUID runId = null;
        CompanyAudits.Summary summary = null;
        String message;
        boolean interrupted = false;
        try {
            CompanyAudits.Run run = audits.runNow(company, month, item.papel(), base);
            status = run.status();
            runId = run.id();
            summary = run.summary();
            message = run.message();
        } catch (InterruptedException stop) {
            interrupted = true;
            status = "FALHOU";
            message = "Execução interrompida.";
        } catch (RuntimeException error) {
            status = "FALHOU";
            message = error.getMessage();
        }
        UUID finalRun = runId;
        CompanyAudits.Summary finalSummary = summary;
        String finalStatus = status;
        String finalMessage = message;
        if (interrupted) {
            // parada da API: uma tentativa só; o que não for gravado vira INTERROMPIDA na próxima inicialização
            store.itemFinished(batch, company.id(), item.papel(), finalStatus, null, null, finalMessage, clock.instant());
            Thread.currentThread().interrupt();
            return;
        }
        durable("registrar o resultado da empresa", () -> store.itemFinished(batch, company.id(), item.papel(), finalStatus,
                finalRun, finalSummary, finalMessage, clock.instant()));
    }

    /** Falha do banco que passa sozinha (conexão recusada, banco reiniciando, deadlock, serialização). */
    static boolean transientDatabaseFailure(RuntimeException error) {
        return error instanceof DataAccessResourceFailureException || error instanceof TransientDataAccessException
                || error instanceof RecoverableDataAccessException;
    }

    /**
     * Executa uma gravação do lote repetindo enquanto o banco estiver fora (ver {@link #DB_RETRY_SECONDS}). Erros que
     * não são de disponibilidade do banco sobem na hora. Esgotadas as tentativas, o erro sobe e o lote é interrompido.
     */
    private void durable(String what, Runnable call) throws InterruptedException {
        durable(what, () -> {
            call.run();
            return null;
        });
    }

    private <T> T durable(String what, Supplier<T> call) throws InterruptedException {
        for (int attempt = 0; ; attempt++) {
            try {
                T result = call.get();
                if (attempt > 0) LOG.info("Banco de volta: {} gravado após {} tentativa(s).", what, attempt + 1);
                return result;
            } catch (RuntimeException error) {
                if (!transientDatabaseFailure(error) || attempt >= DB_RETRY_SECONDS.size()) throw error;
                long base = DB_RETRY_SECONDS.get(attempt) * 1000;
                long wait = base + ThreadLocalRandom.current().nextLong(base / 5 + 1);
                LOG.warn("Banco indisponível ao {} (tentativa {} de {}); nova tentativa em {} s: {}", what, attempt + 1,
                        DB_RETRY_SECONDS.size() + 1, wait / 1000, error.toString());
                sleeper.sleep(wait);
            }
        }
    }

    private void finish(UUID batch, String outcome) {
        try {
            if (Thread.currentThread().isInterrupted()) {
                store.finishBatch(batch, outcome, clock.instant());
            } else {
                durable("encerrar o lote", () -> store.finishBatch(batch, outcome, clock.instant()));
            }
        } catch (InterruptedException stop) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException error) {
            // fica EM_EXECUCAO no banco e vira INTERROMPIDA na próxima inicialização da API
            LOG.error("Auditoria da carteira {} não pôde ser encerrada no banco: {}", batch, error.toString());
        } finally {
            current = null;
            cancelRequested = false;
            audits.portfolioRunning(false);
            LOG.info("Auditoria da carteira {} encerrada: {}", batch, outcome);
        }
    }

    @PreDestroy
    void close() {
        if (ticker != null) ticker.shutdownNow();
        if (runner instanceof ExecutorService service) service.shutdownNow();
    }

    /** Espera entre tentativas; substituível nos testes. */
    @FunctionalInterface
    interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    /** {@code runTime} HH:mm; {@code startDate} AAAA-MM-DD opcional; {@code monthOffset} 1 = mês anterior. */
    record ScheduleRequest(boolean enabled, int intervalDays, String runTime, String startDate, int monthOffset, String papel,
                           String base) {}

    record State(boolean configured, AutomationSchedule schedule, AutomationStore.Batch running, AutomationStore.Item current,
                 boolean cancelRequested, AutomationStore.Batch latest, List<AutomationStore.Item> attention,
                 List<AutomationStore.Batch> batches) {}
}
