package com.fiscalaudit.api.access;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Persistência da auditoria automática: agenda, lotes e resultado por empresa. O banco garante as regras críticas
 * (um lote em execução por vez, agenda ativa sempre com próxima data); este código não as substitui.
 */
class AutomationStore {
    private final JdbcClient db;

    AutomationStore(JdbcClient db) {
        this.db = db;
    }

    Optional<AutomationSchedule> schedule() {
        return db.sql("SELECT * FROM fiscal_access.audit_schedule WHERE id = 1").query((rs, n) -> new AutomationSchedule(
                rs.getBoolean("enabled"), rs.getInt("interval_days"), rs.getObject("run_time", LocalTime.class),
                rs.getInt("month_offset"), rs.getString("papel"), rs.getString("base"), instant(rs, "next_run_at"),
                rs.getObject("updated_by", UUID.class), instant(rs, "updated_at"))).optional();
    }

    void saveSchedule(AutomationSchedule s) {
        db.sql("""
                INSERT INTO fiscal_access.audit_schedule
                    (id, enabled, interval_days, run_time, month_offset, papel, base, next_run_at, updated_by, updated_at)
                VALUES (1, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET enabled = EXCLUDED.enabled, interval_days = EXCLUDED.interval_days,
                    run_time = EXCLUDED.run_time, month_offset = EXCLUDED.month_offset, papel = EXCLUDED.papel,
                    base = EXCLUDED.base, next_run_at = EXCLUDED.next_run_at, updated_by = EXCLUDED.updated_by,
                    updated_at = EXCLUDED.updated_at""")
                .params(s.enabled(), s.intervalDays(), s.runTime(), s.monthOffset(), s.papel(), s.base(),
                        ts(s.nextRunAt()), s.updatedBy(), ts(s.updatedAt()))
                .update();
    }

    /**
     * Reserva a execução vencida: avança {@code next_run_at} de {@code due} para {@code next} somente se a agenda
     * continua ativa e ninguém a avançou antes. Devolve {@code true} para quem conseguiu a reserva.
     */
    boolean claimDue(Instant due, Instant next) {
        return db.sql("UPDATE fiscal_access.audit_schedule SET next_run_at = ? WHERE id = 1 AND enabled AND next_run_at = ?")
                .params(ts(next), ts(due)).update() == 1;
    }

    /**
     * Cria o lote com um item pendente por empresa cadastrada e tipo de nota, em ordem alfabética. Vazio quando já
     * existe um lote em execução. Os itens entram numa única instrução; se ela falhar, o lote é removido.
     */
    Optional<UUID> startBatch(String origin, String month, String papel, String base, UUID requestedBy,
                              List<String> papeis, Instant now) {
        UUID id = UUID.randomUUID();
        try {
            db.sql("""
                    INSERT INTO fiscal_access.audit_batch (id, origin, month, papel, base, status, requested_by, started_at)
                    VALUES (?, ?, ?, ?, ?, 'EM_EXECUCAO', ?, ?)""")
                    .params(id, origin, month, papel, base, requestedBy, ts(now)).update();
        } catch (DuplicateKeyException running) {
            return Optional.empty();
        }
        try {
            db.sql("""
                    INSERT INTO fiscal_access.audit_batch_item (batch_id, company_id, papel, seq, status)
                    SELECT ?, c.id, p.papel, (row_number() OVER (ORDER BY c.name, c.id, p.ord))::int, 'PENDENTE'
                    FROM fiscal_access.company c CROSS JOIN unnest(?::text[]) WITH ORDINALITY AS p(papel, ord)""")
                    .params(id, "{" + String.join(",", papeis) + "}").update();
        } catch (RuntimeException error) {
            db.sql("DELETE FROM fiscal_access.audit_batch WHERE id = ?").param(id).update();
            throw error;
        }
        return Optional.of(id);
    }

    void itemRunning(UUID batch, UUID company, String papel) {
        db.sql("UPDATE fiscal_access.audit_batch_item SET status = 'EM_EXECUCAO' WHERE batch_id = ? AND company_id = ? AND papel = ?")
                .params(batch, company, papel).update();
    }

    void itemFinished(UUID batch, UUID company, String papel, String status, UUID run, CompanyAudits.Summary summary,
                      String message, Instant now) {
        db.sql("""
                UPDATE fiscal_access.audit_batch_item SET status = ?, run_id = ?, missing = ?, divergent = ?, only_sieg = ?,
                    message = ?, finished_at = ? WHERE batch_id = ? AND company_id = ? AND papel = ?""")
                .params(status, run, summary == null ? null : summary.missing(), summary == null ? null : summary.divergent(),
                        summary == null ? null : summary.onlySieg(), truncate(message), ts(now), batch, company, papel)
                .update();
    }

    /** Encerra o lote; itens que não chegaram a rodar ficam como cancelados. */
    void finishBatch(UUID batch, String status, Instant now) {
        db.sql("UPDATE fiscal_access.audit_batch_item SET status = 'CANCELADA', finished_at = ? WHERE batch_id = ? AND status IN ('PENDENTE', 'EM_EXECUCAO')")
                .params(ts(now), batch).update();
        db.sql("UPDATE fiscal_access.audit_batch SET status = ?, finished_at = ? WHERE id = ? AND status = 'EM_EXECUCAO'")
                .params(status, ts(now), batch).update();
    }

    /** Lotes que estavam rodando quando a API parou: marcados como interrompidos na inicialização. */
    List<UUID> interruptRunning(Instant now) {
        List<UUID> running = db.sql("SELECT id FROM fiscal_access.audit_batch WHERE status = 'EM_EXECUCAO'").query(UUID.class).list();
        running.forEach(id -> finishBatch(id, "INTERROMPIDA", now));
        return running;
    }

    List<Batch> recentBatches(int limit) {
        return db.sql("""
                SELECT b.*,
                    count(i.*) AS total,
                    count(i.*) FILTER (WHERE i.status NOT IN ('PENDENTE', 'EM_EXECUCAO')) AS done,
                    count(DISTINCT i.company_id) FILTER (WHERE i.status IN ('CONCLUIDA', 'CONCLUIDA_COM_AVISOS')
                        AND coalesce(i.missing, 0) + coalesce(i.divergent, 0) + coalesce(i.only_sieg, 0) > 0) AS mismatched,
                    count(DISTINCT i.company_id) FILTER (WHERE i.status IN ('INCONCLUSIVA', 'FALHOU', 'TEMPO_ESGOTADO')) AS unresolved,
                    count(DISTINCT i.company_id) FILTER (WHERE i.status = 'IGNORADA') AS skipped
                FROM fiscal_access.audit_batch b LEFT JOIN fiscal_access.audit_batch_item i ON i.batch_id = b.id
                GROUP BY b.id ORDER BY b.started_at DESC LIMIT ?""")
                .param(limit)
                .query((rs, n) -> new Batch(rs.getObject("id", UUID.class), rs.getString("origin"), rs.getString("month"),
                        rs.getString("papel"), rs.getString("base"), rs.getString("status"), instant(rs, "started_at"),
                        instant(rs, "finished_at"), rs.getInt("total"), rs.getInt("done"), rs.getInt("mismatched"),
                        rs.getInt("unresolved"), rs.getInt("skipped")))
                .list();
    }

    List<Item> items(UUID batch) {
        return db.sql("""
                SELECT i.*, c.name, c.cnpj FROM fiscal_access.audit_batch_item i
                JOIN fiscal_access.company c ON c.id = i.company_id WHERE i.batch_id = ? ORDER BY i.seq""")
                .param(batch)
                .query((rs, n) -> new Item(rs.getObject("company_id", UUID.class), rs.getString("name"), rs.getString("cnpj"),
                        rs.getString("papel"), rs.getString("status"), rs.getObject("run_id", UUID.class),
                        (Integer) rs.getObject("missing"), (Integer) rs.getObject("divergent"), (Integer) rs.getObject("only_sieg"),
                        rs.getString("message"), instant(rs, "finished_at")))
                .list();
    }

    record Batch(UUID id, String origin, String month, String papel, String base, String status, Instant startedAt,
                 Instant finishedAt, int total, int done, int mismatched, int unresolved, int skipped) {}

    record Item(UUID companyId, String companyName, String cnpj, String papel, String status, UUID runId,
                Integer missing, Integer divergent, Integer onlySieg, String message, Instant finishedAt) {}

    private static OffsetDateTime ts(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static String truncate(String message) {
        return message == null || message.length() <= 500 ? message : message.substring(0, 497) + "...";
    }
}
