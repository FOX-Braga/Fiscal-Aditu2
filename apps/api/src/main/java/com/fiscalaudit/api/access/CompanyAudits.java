package com.fiscalaudit.api.access;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Executa auditorias ADN × SIEG pelo worker (somente leitura) e guarda o histórico por empresa em
 * {@code <reports>/<empresa>/<execução>/}: {@code execucao.json} (situação), o relatório do worker e o log.
 *
 * <p>Certificados: primeiro o certificado específico da empresa (se houver), depois os certificados do escritório
 * (PJ e PF, por procuração), depois o certificado do Windows. O worker tenta nessa ordem.
 */
@Service
@Profile("identity")
class CompanyAudits {
    private static final Logger LOG = LoggerFactory.getLogger("fiscal-audit.adn-fila");
    private static final String STATUS_FILE = "execucao.json";
    static final String ADN_BASE_FILE = "adn-base.jsonl";
    static final String ADN_NEW_FILE = "adn-novos.jsonl";
    static final String EMITIDAS = "EMITIDAS";
    static final List<String> PAPEIS = List.of(EMITIDAS, "RECEBIDAS");
    static final List<String> BASES = List.of("COMPETENCIA", "EMISSAO");

    private final String workerJar;
    private final Path reports;
    private final boolean configured;
    private final String windowsThumbprint;
    private final CompanyCertificates certificates;
    private final OpenBaoTokens tokens;
    /** Cursor e documentos da fila do ADN (ADR-016); nulo = o worker lê a fila inteira a cada auditoria. */
    private final AdnQueue queue;
    private final Semaphore workerSlot = new Semaphore(1);
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Map<UUID, Run> running = new ConcurrentHashMap<>();
    private final JsonMapper json = JsonMapper.builder().build();
    private volatile boolean portfolioRunning;

    CompanyAudits(String workerJar, Path reports, String certificate, String baoToken, CompanyCertificates certificates) {
        this(workerJar, reports, certificate, baoToken, certificates, null);
    }

    CompanyAudits(String workerJar, Path reports, String certificate, String baoToken, CompanyCertificates certificates,
                  AdnQueue queue) {
        this(workerJar, reports, certificate, OpenBaoTokens.fixed(URI.create("http://127.0.0.1:8200"), baoToken), certificates,
                queue);
    }

    @Autowired
    CompanyAudits(@Value("${FA_ACCESS_AUDIT_WORKER_JAR:}") String workerJar,
                  @Value("${FA_ACCESS_AUDIT_REPORTS:${user.home}/FiscalAudit/execucoes}") Path reports,
                  @Value("${ADN_CERT_THUMBPRINT:}") String certificate,
                  OpenBaoTokens tokens, CompanyCertificates certificates, AdnQueue queue) {
        this.workerJar = workerJar;
        this.queue = queue;
        this.reports = reports.toAbsolutePath();
        this.certificates = certificates;
        this.tokens = tokens;
        this.windowsThumbprint = certificate.matches("[0-9a-fA-F]{40}") ? certificate : "";
        this.configured = !workerJar.isBlank() && tokens.configured();
    }

    State state(UUID company) {
        Run current = running.get(company);
        List<Run> history = history(company);
        Run latest = current != null ? current : history.isEmpty() ? null : history.getFirst();
        if (!workerAvailable()) return new State(false, "O worker de auditoria não está disponível no servidor.", latest);
        if (current != null) return new State(true, null, latest);
        if (certificateReferences(company).isEmpty() && windowsThumbprint.isEmpty()) {
            return new State(false, "Cadastre o certificado A1 do escritório em Integrações → Certificados do escritório.", latest);
        }
        return new State(true, null, latest);
    }

    Run start(AccessStore.Company company, YearMonth month) {
        return start(company, month, List.of(EMITIDAS), "EMISSAO");
    }

    /**
     * Inicia uma execução por tipo de nota ({@code EMITIDAS}, {@code RECEBIDAS}), uma depois da outra, com a mesma
     * base de período ({@code COMPETENCIA} ou {@code EMISSAO}). Devolve a primeira; as seguintes entram no histórico
     * quando começam.
     */
    Run start(AccessStore.Company company, YearMonth month, List<String> papeis, String base) {
        if (papeis.isEmpty() || !papeis.stream().allMatch(PAPEIS::contains) || !BASES.contains(base)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        State state = state(company.id());
        if (!state.available()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, state.reason());
        if (!workerSlot.tryAcquire()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, busyReason());
        }
        Run first = newRun(month, papeis.getFirst(), base);
        running.put(company.id(), first);
        try {
            executor.execute(() -> {
                try {
                    Run current = first;
                    for (int i = 0; i < papeis.size(); i++) {
                        if (i > 0) {
                            current = newRun(month, papeis.get(i), base);
                            running.put(company.id(), current);
                        }
                        execute(company, month, current);
                    }
                } finally {
                    running.remove(company.id());
                    workerSlot.release();
                }
            });
        } catch (RuntimeException error) {
            running.remove(company.id(), first);
            workerSlot.release();
            throw error;
        }
        return first;
    }

    /** Motivo pelo qual a empresa não pode ser auditada agora (sem worker ou sem certificado); nulo se pode. */
    String unavailableReason(UUID company) {
        State state = state(company);
        return state.available() ? null : state.reason();
    }

    /**
     * Executa uma auditoria e espera o fim, para a auditoria automática da carteira. Aguarda a vez do worker
     * (auditorias manuais em andamento terminam antes) e devolve a execução com a situação final.
     */
    Run runNow(AccessStore.Company company, YearMonth month, String papel, String base) throws InterruptedException {
        if (!PAPEIS.contains(papel) || !BASES.contains(base)) throw new IllegalArgumentException("escopo inválido");
        workerSlot.acquire();
        Run run = newRun(month, papel, base);
        running.put(company.id(), run);
        try {
            return execute(company, month, run);
        } finally {
            running.remove(company.id());
            workerSlot.release();
        }
    }

    /**
     * Reserva a vaga única do worker para outra execução (pesquisa de NF-e), sem esperar: o servidor tem pouca
     * memória e só um processo do worker roda por vez. Falso quando ocupada.
     */
    boolean tryReserveWorker() {
        return workerSlot.tryAcquire();
    }

    void releaseWorker() {
        workerSlot.release();
    }

    /** Espera a vez na vaga única do worker (a pesquisa de NF-e da auditoria combinada roda depois da NFS-e). */
    void acquireWorker() throws InterruptedException {
        workerSlot.acquire();
    }

    /** Explica por que a vaga do worker está ocupada (auditoria automática da carteira ou outra execução). */
    String busyReason() {
        return portfolioRunning ? "A auditoria automática da carteira está em andamento. Tente de novo quando ela terminar."
                : "Outra auditoria ou pesquisa está em execução. Tente de novo em alguns minutos.";
    }

    /** Sinaliza que a auditoria automática ocupa o worker, para explicar o 409 das auditorias manuais. */
    void portfolioRunning(boolean value) {
        portfolioRunning = value;
    }

    private static Run newRun(YearMonth month, String papel, String base) {
        return new Run(UUID.randomUUID(), month.toString(), "EM_EXECUCAO", null, Instant.now().toString(), null, null,
                papel, base);
    }

    /** Execuções da empresa, da mais recente para a mais antiga. */
    List<Run> history(UUID company) {
        Path dir = reports.resolve(company.toString());
        List<Run> runs = new ArrayList<>();
        if (!Files.isDirectory(dir)) return runs;
        try (var children = Files.list(dir)) {
            for (Path child : children.toList()) {
                Path status = child.resolve(STATUS_FILE);
                if (!Files.isRegularFile(status)) continue;
                try {
                    runs.add(json.readValue(status.toFile(), Run.class));
                } catch (RuntimeException ignored) {
                    // arquivo de situação corrompido: a execução fica fora do histórico
                }
            }
        } catch (IOException error) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR);
        }
        Run current = running.get(company);
        if (current != null) runs.removeIf(r -> r.id().equals(current.id()));
        if (current != null) runs.add(current);
        runs.sort(Comparator.comparing(Run::startedAt).reversed());
        return runs;
    }

    /** Relatório da execução, sem dados de execução internos; inclui a tabela nota a nota. */
    JsonNode detail(UUID company, UUID run) {
        Path dir = reports.resolve(company.toString()).resolve(run.toString());
        if (!Files.isRegularFile(dir.resolve(STATUS_FILE))) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        ObjectNode out = json.createObjectNode();
        out.set("execucao", json.readTree(dir.resolve(STATUS_FILE).toFile()));
        Path report = report(dir);
        if (report != null) {
            JsonNode body = json.readTree(report.toFile());
            for (String field : List.of("ambienteNacional", "sieg", "totais", "avisos", "notas", "confirmacoesPorChave",
                    "relatorioNacional")) {
                if (body.has(field)) out.set(field, body.get(field));
            }
            JsonNode result = body.path("resultado");
            ObjectNode resumo = out.putObject("resultado");
            for (String field : List.of("status", "motivosInconclusiva", "totalReferencia", "totalDestino", "emComum")) {
                if (result.has(field)) resumo.set(field, result.get(field));
            }
        }
        return out;
    }

    /** PDF do relatório da execução (somente execuções terminadas). */
    byte[] pdf(AccessStore.Company company, UUID run) {
        JsonNode detail = detail(company.id(), run);
        if ("EM_EXECUCAO".equals(detail.path("execucao").path("status").asString(""))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        return AuditReportPdf.render(company.name(), company.cnpj(), detail);
    }

    /**
     * "Relatório de NFSe" no leiaute do Portal Nacional, com os dados dos XMLs do ADN desta execução. 404 quando a
     * execução é anterior a esse recurso (sem {@code relatorioNacional}).
     */
    byte[] nationalPdf(AccessStore.Company company, UUID run) {
        JsonNode detail = detail(company.id(), run);
        if ("EM_EXECUCAO".equals(detail.path("execucao").path("status").asString(""))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT);
        }
        if (!detail.has("relatorioNacional")) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "Esta execução é anterior ao relatório nacional. Execute a auditoria novamente.");
        }
        return NationalReportPdf.render(company.name(), company.cnpj(),
                detail.path("execucao").path("papel").asString(EMITIDAS), detail);
    }

    private boolean workerAvailable() {
        return configured && Files.isRegularFile(Path.of(workerJar));
    }

    private List<String> certificateReferences(UUID company) {
        List<String> refs = new ArrayList<>();
        try {
            certificates.find(company).filter(CompanyCertificates.Certificate::valid)
                    .ifPresent(c -> refs.add(CompanyCertificates.reference(company)));
            List<String> office = certificates.validOfficeReferences();
            if (office != null) refs.addAll(office);
        } catch (ResponseStatusException unavailable) {
            // cofre indisponível: sem certificados do cofre
        }
        return refs;
    }

    private Run execute(AccessStore.Company company, YearMonth month, Run run) {
        Process process = null;
        Path output = reports.resolve(company.id().toString()).resolve(run.id().toString());
        String status = "FALHOU";
        Summary summary = null;
        String message = null;
        long exportedCursor = -1;
        try {
            Files.createDirectories(output);
            write(output, run);
            List<String> refs = certificateReferences(company.id());
            String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
            List<String> args = new ArrayList<>(List.of(java, "-jar", workerJar, "--spring.profiles.active=reconcile-once",
                    "--spring.config.location=classpath:/", "--fa.reconcile.cnpj=" + company.cnpj(),
                    "--fa.reconcile.month=" + month, "--fa.reconcile.output-dir=" + output,
                    "--fa.reconcile.papel=" + (run.papel() == null ? EMITIDAS : run.papel()),
                    "--fa.reconcile.base=" + (run.base() == null ? "EMISSAO" : run.base())));
            if (queue != null) {
                exportedCursor = exportQueue(company, month, output.resolve(ADN_BASE_FILE));
                if (exportedCursor >= 0) args.add("--fa.reconcile.adn-base=" + output.resolve(ADN_BASE_FILE));
                args.add("--fa.reconcile.adn-novos=" + output.resolve(ADN_NEW_FILE));
            }
            var command = new ProcessBuilder(args);
            var env = command.environment();
            env.putAll(Map.of(
                    "FA_EXTERNAL_CALLS_ENABLED", "true", "FA_EXTERNAL_WRITES_ENABLED", "false",
                    "FA_DEMO_MODE", "false", "ADN_READ_ENABLED", "true", "SIEG_READ_ENABLED", "true",
                    "SIEG_WRITE_ENABLED", "false", "ADN_BASE_URL", "https://adn.nfse.gov.br/contribuintes",
                    "SIEG_BASE_URL", "https://api.sieg.com/api/v1"));
            env.put("OPENBAO_ADDR", tokens.address().toString());
            // Token de curta duração obtido pela própria API (AppRole); o worker nunca recebe role_id/secret_id.
            String token = tokens.token();
            env.put("FA_BAO_TOKEN", token);
            env.put("FA_BAO_CERT_TOKEN", token);
            for (String key : List.of("FA_BAO_ROLE_ID", "FA_BAO_SECRET_ID", "FA_BAO_APPROLE_FILE", "ADN_CERT_SECRET_REF",
                    "SPRING_APPLICATION_JSON", "FA_ACCESS_DB_PASSWORD", "FA_OIDC_CLIENT_SECRET")) {
                env.remove(key);
            }
            env.put("ADN_CERT_SECRET_REFS", String.join(",", refs));
            if (!windowsThumbprint.isEmpty()) env.put("ADN_CERT_THUMBPRINT", windowsThumbprint);
            else env.remove("ADN_CERT_THUMBPRINT");
            env.putIfAbsent("SIEG_SECRET_REF", "kv/SIEG");
            env.putIfAbsent("SIEG_SECRET_FIELD", "TOKEN_TESTE");
            Path log = output.resolve("worker.log");
            process = command.redirectErrorStream(true).redirectOutput(log.toFile()).start();
            if (!process.waitFor(45, TimeUnit.MINUTES)) {
                status = "TEMPO_ESGOTADO";
                message = "A execução passou de 45 minutos e foi interrompida.";
            } else {
                status = switch (process.exitValue()) {
                    case 0 -> "CONCLUIDA";
                    case 2 -> "CONCLUIDA_COM_AVISOS";
                    case 3 -> "INCONCLUSIVA";
                    default -> "FALHOU";
                };
                if ("FALHOU".equals(status)) message = failure(log);
                else summary = summary(output);
                if ("INCONCLUSIVA".equals(status)) message = inconclusive(output);
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            message = "Execução interrompida.";
        } catch (IOException | RuntimeException error) {
            message = error.getMessage();
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly().onExit().join();
            if (queue != null && process != null) storeQueue(company, Math.max(exportedCursor, 0), output);
        }
        return finish(output, run, status, summary, message);
    }

    /** Exporta a base do ADN para o worker; -1 quando falha (o worker então lê a fila inteira). */
    private long exportQueue(AccessStore.Company company, YearMonth month, Path file) {
        try {
            return queue.export(company.id(), month, AutomationSchedule.OFFICE_ZONE, file);
        } catch (RuntimeException error) {
            LOG.warn("Base do ADN da empresa {} não exportada; a fila será lida desde o início: {}", company.id(),
                    error.getMessage());
            try {
                Files.deleteIfExists(file);
            } catch (IOException ignored) {
                // o worker só lê a base quando o argumento é passado
            }
            return -1;
        }
    }

    /**
     * Grava o que o worker leu de novo e avança o cursor (mesmo em execução interrompida: vale até a última página
     * completa). Falha aqui não muda o resultado da auditoria; o cursor fica onde estava e a fila é lida de novo.
     */
    private void storeQueue(AccessStore.Company company, long exportedCursor, Path output) {
        Path novos = output.resolve(ADN_NEW_FILE);
        try {
            AdnQueue.Ingested result = queue.ingest(company.id(), exportedCursor, novos);
            LOG.info("Fila do ADN da empresa {}: {} documento(s) gravado(s), cursor {} -> {}{}", company.id(),
                    result.stored(), exportedCursor, result.cursor(),
                    result.discarded() > 0 ? ", " + result.discarded() + " descartado(s) após a última página" : "");
            Files.deleteIfExists(novos);
        } catch (RuntimeException | IOException error) {
            LOG.warn("Documentos novos do ADN da empresa {} não gravados; o cursor continua em {}: {}", company.id(),
                    exportedCursor, error.getMessage());
        }
        try {
            Files.deleteIfExists(output.resolve(ADN_BASE_FILE));
        } catch (IOException ignored) {
            // arquivo temporário; a próxima execução usa outra pasta
        }
    }

    /** Grava a situação final da execução e a devolve. */
    private Run finish(Path output, Run run, String status, Summary summary, String message) {
        Run done = new Run(run.id(), run.month(), status, summary, run.startedAt(), Instant.now().toString(), message,
                run.papel(), run.base());
        try {
            write(output, done);
        } catch (RuntimeException ignored) {
            // sem disco: o histórico perde esta execução, mas a trava é liberada
        }
        return done;
    }

    private void write(Path dir, Run run) {
        json.writeValue(dir.resolve(STATUS_FILE).toFile(), run);
    }

    private static Path report(Path dir) {
        try (var files = Files.list(dir)) {
            return files.filter(f -> f.getFileName().toString().startsWith("conciliacao-")
                    || f.getFileName().toString().equals("fixture.json")).findFirst().orElse(null);
        } catch (IOException error) {
            return null;
        }
    }

    private Summary summary(Path output) {
        Path report = report(output);
        if (report == null) return null;
        var root = json.readTree(report.toFile());
        var result = root.path("resultado");
        int missing = 0;
        int divergent = 0;
        int onlySieg = 0;
        for (JsonNode d : result.path("diferencas")) {
            switch (d.path("tipo").asString("")) {
                case "AUSENTE_NO_DESTINO" -> missing++;
                case "CAMPO_DIVERGENTE" -> divergent++;
                case "EXCLUSIVO_DO_DESTINO" -> onlySieg++;
                default -> { }
            }
        }
        JsonNode totals = root.path("totais");
        return new Summary(result.path("totalReferencia").asInt(), result.path("totalDestino").asInt(),
                result.path("emComum").asInt(), result.path("diferencas").size(), missing, divergent, onlySieg,
                totals.path("ambienteNacional").path("valorServico").asString(null),
                totals.path("sieg").path("valorServico").asString(null));
    }

    private String inconclusive(Path output) {
        Path report = report(output);
        if (report == null) return null;
        List<String> reasons = new ArrayList<>();
        json.readTree(report.toFile()).path("resultado").path("motivosInconclusiva").forEach(r -> reasons.add(r.asString()));
        return reasons.isEmpty() ? null : String.join(" | ", reasons);
    }

    /** Última mensagem de erro do worker (linha de exceção), sem pilha. */
    private static String failure(Path log) {
        try {
            List<String> lines = Files.readAllLines(log, StandardCharsets.UTF_8);
            for (int i = lines.size() - 1; i >= 0; i--) {
                String line = lines.get(i);
                int at = line.indexOf("Exception: ");
                if (at >= 0 && !line.startsWith("\tat ")) return line.substring(at + "Exception: ".length()).strip();
            }
        } catch (IOException | RuntimeException ignored) {
            // sem log legível
        }
        return "O worker encerrou com erro. Veja worker.log na pasta da execução.";
    }

    @PreDestroy
    void close() {
        executor.shutdownNow();
    }

    record State(boolean available, String reason, Run run) {}
    /** {@code papel}/{@code base}: escopo da execução; nulos em execuções antigas (emitidas por data de emissão). */
    record Run(UUID id, String month, String status, Summary summary, String startedAt, String finishedAt, String message,
               String papel, String base) {
        Run(UUID id, String month, String status, Summary summary, String startedAt, String finishedAt, String message) {
            this(id, month, status, summary, startedAt, finishedAt, message, null, null);
        }
    }
    /** {@code adnValue}/{@code siegValue}: soma do valor do serviço (texto decimal); nulos em execuções antigas. */
    record Summary(int adn, int sieg, int matched, int differences, int missing, int divergent, int onlySieg,
                   String adnValue, String siegValue) {
        Summary(int adn, int sieg, int matched, int differences, int missing, int divergent, int onlySieg) {
            this(adn, sieg, matched, differences, missing, divergent, onlySieg, null, null);
        }
    }
}
