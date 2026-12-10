package com.fiscalaudit.api.access;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import javax.sql.DataSource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cursor e documentos da fila de distribuição do ADN por empresa (ADR-016), em JDBC direto para que a gravação dos
 * documentos e o avanço do cursor fiquem na mesma transação.
 *
 * <p>Troca de arquivos com o worker (JSON Lines, ver {@code AdnQueueFiles} no worker): antes da auditoria a API
 * exporta {@code adn-base.jsonl}; depois, grava o {@code adn-novos.jsonl}. A API não interpreta XML fiscal: guarda os
 * bytes recebidos e os campos de filtro que o worker extraiu.
 */
class AdnQueueStore implements AdnQueue {
    static final int MAX_XML_GZIP_BYTES = 2 * 1024 * 1024;
    private static final int BATCH = 500;
    private static final Pattern SHA256 = Pattern.compile("^[0-9a-f]{64}$");
    private static final Pattern KEY = Pattern.compile("^[0-9A-Za-z]{1,60}$");
    private static final Set<String> CATEGORIES = Set.of("NFSE", "CANCELAMENTO");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final DataSource dataSource;

    AdnQueueStore(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public long export(UUID company, YearMonth month, ZoneId zone, Path file) {
        LocalDate first = month.atDay(1);
        LocalDate last = month.atEndOfMonth();
        Timestamp from = Timestamp.from(first.atStartOfDay(zone).toInstant());
        Timestamp until = Timestamp.from(last.plusDays(1).atStartOfDay(zone).toInstant());
        try (Connection c = dataSource.getConnection()) {
            c.setAutoCommit(false);
            c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            c.setReadOnly(true);
            long cursor = 0;
            try (PreparedStatement s = c.prepareStatement(
                    "SELECT last_nsu FROM fiscal_access.adn_queue_cursor WHERE company_id = ?")) {
                s.setObject(1, company);
                try (ResultSet rs = s.executeQuery()) {
                    if (rs.next()) cursor = rs.getLong(1);
                }
            }
            try (BufferedWriter out = Files.newBufferedWriter(file, StandardCharsets.UTF_8);
                 PreparedStatement s = c.prepareStatement("""
                         WITH notas AS (
                             SELECT * FROM fiscal_access.adn_document
                             WHERE company_id = ? AND category = 'NFSE'
                               AND (NOT readable OR competence BETWEEN ? AND ? OR (issued_at >= ? AND issued_at < ?)))
                         SELECT nsu, access_key, document_type, event_type, generated_at, xml_gzip, NOT readable AS pending
                         FROM notas
                         UNION ALL
                         SELECT d.nsu, d.access_key, d.document_type, d.event_type, d.generated_at, NULL, false
                         FROM fiscal_access.adn_document d
                         WHERE d.company_id = ? AND d.category = 'CANCELAMENTO'
                           AND d.access_key IN (SELECT access_key FROM notas WHERE readable)
                         ORDER BY nsu""")) {
                s.setObject(1, company);
                s.setObject(2, first);
                s.setObject(3, last);
                s.setTimestamp(4, from);
                s.setTimestamp(5, until);
                s.setObject(6, company);
                s.setFetchSize(200);
                out.write(JSON.writeValueAsString(Map.of("tipo", "cursor", "ultimoNsu", cursor)));
                out.newLine();
                try (ResultSet rs = s.executeQuery()) {
                    while (rs.next()) {
                        Map<String, Object> line = new LinkedHashMap<>();
                        line.put("tipo", "documento");
                        line.put("nsu", rs.getLong("nsu"));
                        line.put("chave", rs.getString("access_key"));
                        line.put("tipoDocumento", rs.getString("document_type"));
                        line.put("tipoEvento", rs.getString("event_type"));
                        line.put("dataHoraGeracao", rs.getString("generated_at"));
                        byte[] xml = rs.getBytes("xml_gzip");
                        line.put("xmlGzip", xml == null ? null : Base64.getEncoder().encodeToString(xml));
                        line.put("pendente", rs.getBoolean("pending"));
                        out.write(JSON.writeValueAsString(line));
                        out.newLine();
                    }
                }
            }
            c.commit();
            return cursor;
        } catch (SQLException | IOException e) {
            throw new IllegalStateException("Não foi possível exportar a base do ADN: " + e.getMessage(), e);
        }
    }

    @Override
    public Ingested ingest(UUID company, long exportedCursor, Path file) {
        if (!Files.isRegularFile(file)) return new Ingested(0, 0, exportedCursor);
        List<Doc> confirmed = new ArrayList<>();
        List<Doc> pending = new ArrayList<>();
        long cursor = exportedCursor;
        try (BufferedReader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            for (String text = in.readLine(); text != null; text = in.readLine()) {
                if (text.isBlank()) continue;
                JsonNode line;
                try {
                    line = JSON.readTree(text);
                } catch (RuntimeException truncated) {
                    break; // última linha cortada por interrupção do worker: o que vem depois da última página é descartado
                }
                switch (line.path("tipo").asString("")) {
                    case "documento" -> {
                        Doc doc = Doc.of(line);
                        // NSU até o cursor exportado: documento já guardado que agora pôde ser lido (atualização).
                        if (doc.nsu() <= exportedCursor) confirmed.add(doc);
                        else pending.add(doc);
                    }
                    case "pagina" -> {
                        long nsu = line.path("ultimoNsu").asLong(-1);
                        if (nsu <= cursor) throw new IllegalStateException("marca de página sem avanço de NSU");
                        for (Doc doc : pending) {
                            if (doc.nsu() > nsu) throw new IllegalStateException("documento além da marca de página");
                        }
                        confirmed.addAll(pending);
                        pending.clear();
                        cursor = nsu;
                    }
                    default -> throw new IllegalStateException("linha desconhecida");
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("Não foi possível ler os documentos novos do ADN: " + e.getMessage(), e);
        }
        if (confirmed.isEmpty() && cursor == exportedCursor) return new Ingested(0, pending.size(), cursor);
        save(company, confirmed, cursor);
        return new Ingested(confirmed.size(), pending.size(), cursor);
    }

    private void save(UUID company, List<Doc> docs, long cursor) {
        Timestamp now = Timestamp.from(Instant.now());
        try (Connection c = dataSource.getConnection()) {
            c.setAutoCommit(false);
            try {
                try (PreparedStatement s = c.prepareStatement("""
                        INSERT INTO fiscal_access.adn_document (company_id, nsu, category, access_key, document_type,
                            event_type, generated_at, readable, read_error, provider, taker, competence, issued_at,
                            xml_gzip, xml_sha256, stored_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        ON CONFLICT (company_id, nsu) DO UPDATE SET access_key = EXCLUDED.access_key,
                            readable = true, read_error = NULL, provider = EXCLUDED.provider, taker = EXCLUDED.taker,
                            competence = EXCLUDED.competence, issued_at = EXCLUDED.issued_at,
                            xml_gzip = EXCLUDED.xml_gzip, xml_sha256 = EXCLUDED.xml_sha256, stored_at = EXCLUDED.stored_at
                        WHERE NOT fiscal_access.adn_document.readable AND EXCLUDED.readable""")) {
                    int pendingRows = 0;
                    for (Doc d : docs) {
                        s.setObject(1, company);
                        s.setLong(2, d.nsu());
                        s.setString(3, d.category());
                        s.setString(4, d.key());
                        s.setString(5, d.documentType());
                        s.setString(6, d.eventType());
                        s.setString(7, d.generatedAt());
                        s.setBoolean(8, d.readable());
                        s.setString(9, d.error());
                        s.setString(10, d.provider());
                        s.setString(11, d.taker());
                        s.setObject(12, d.competence());
                        if (d.issuedAt() == null) s.setNull(13, Types.TIMESTAMP_WITH_TIMEZONE);
                        else s.setObject(13, d.issuedAt());
                        s.setBytes(14, d.xmlGzip());
                        s.setString(15, d.sha256());
                        s.setTimestamp(16, now);
                        s.addBatch();
                        if (++pendingRows == BATCH) {
                            s.executeBatch();
                            pendingRows = 0;
                        }
                    }
                    if (pendingRows > 0) s.executeBatch();
                }
                try (PreparedStatement s = c.prepareStatement("""
                        INSERT INTO fiscal_access.adn_queue_cursor (company_id, last_nsu, updated_at) VALUES (?, ?, ?)
                        ON CONFLICT (company_id) DO UPDATE
                        SET last_nsu = GREATEST(fiscal_access.adn_queue_cursor.last_nsu, EXCLUDED.last_nsu),
                            updated_at = EXCLUDED.updated_at""")) {
                    s.setObject(1, company);
                    s.setLong(2, cursor);
                    s.setTimestamp(3, now);
                    s.executeUpdate();
                }
                c.commit();
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Não foi possível gravar os documentos do ADN: " + e.getMessage(), e);
        }
    }

    /** Linha de documento validada; os textos vêm do worker, mas são conferidos antes de ir ao banco. */
    record Doc(long nsu, String category, String key, String documentType, String eventType, String generatedAt,
               boolean readable, String error, String provider, String taker, LocalDate competence,
               OffsetDateTime issuedAt, byte[] xmlGzip, String sha256) {

        static Doc of(JsonNode n) {
            long nsu = n.path("nsu").asLong(-1);
            String category = text(n, "categoria", 12);
            if (nsu <= 0 || !CATEGORIES.contains(category)) throw new IllegalStateException("documento inválido");
            String key = text(n, "chave", Integer.MAX_VALUE);
            if (key != null && !KEY.matcher(key).matches()) throw new IllegalStateException("chave inválida");
            boolean cancel = "CANCELAMENTO".equals(category);
            boolean readable = cancel || n.path("legivel").asBoolean(false);
            String sha = text(n, "sha256", 64);
            if (sha != null && !SHA256.matcher(sha).matches()) throw new IllegalStateException("SHA-256 inválido");
            String xml = n.path("xmlGzip").isString() ? n.path("xmlGzip").asString() : null;
            byte[] gzip = xml == null ? null : Base64.getDecoder().decode(xml);
            if (gzip != null && gzip.length > MAX_XML_GZIP_BYTES) throw new IllegalStateException("XML grande demais");
            if ((gzip == null) != (sha == null)) throw new IllegalStateException("XML sem SHA-256");
            String competence = text(n, "competencia", 10);
            String issued = text(n, "emissao", 40);
            String documentType = text(n, "tipoDocumento", 40);
            if (documentType == null) throw new IllegalStateException("documento sem tipo");
            return new Doc(nsu, category, key, documentType, text(n, "tipoEvento", 120),
                    text(n, "dataHoraGeracao", 40), readable, text(n, "erro", 500),
                    readable && !cancel ? text(n, "prestador", 20) : null, readable && !cancel ? text(n, "tomador", 40) : null,
                    readable && competence != null ? LocalDate.parse(competence) : null,
                    readable && issued != null ? OffsetDateTime.parse(issued) : null, gzip, sha);
        }

        private static String text(JsonNode n, String field, int max) {
            JsonNode value = n.get(field);
            if (value == null || value.isNull()) return null;
            String s = value.asString();
            return s.length() > max ? s.substring(0, max) : s;
        }
    }
}
