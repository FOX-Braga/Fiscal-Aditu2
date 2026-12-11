package com.fiscalaudit.api.access;

import java.io.IOException;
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
import java.util.concurrent.TimeUnit;

import jakarta.annotation.PreDestroy;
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
 * Pesquisa de NF-e modelo 55 no SIEG pelo worker (perfis {@code reconcile-once,nfe55}), somente leitura. O histórico
 * fica em {@code <reports>/<empresa>/nfe55/<execução>/}, fora do histórico das auditorias de NFS-e.
 *
 * <p>Usa a mesma vaga única do worker que as auditorias de NFS-e ({@link CompanyAudits#tryReserveWorker()}).
 * Não usa certificado: o SIEG é lido com a chave da API guardada no OpenBao.
 */
@Service
@Profile("identity")
class NfeSearches {
    static final String FOLDER = "nfe55";
    static final List<String> PAPEIS = List.of("EMITIDAS", "RECEBIDAS");
    private static final String STATUS_FILE = "execucao.json";
    private static final long TIMEOUT_MINUTES = 60;

    private final String workerJar;
    private final Path reports;
    private final OpenBaoTokens tokens;
    private final CompanyAudits audits;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Map<UUID, Run> running = new ConcurrentHashMap<>();
    private final JsonMapper json = JsonMapper.builder().build();

    @Autowired
    NfeSearches(@Value("${FA_ACCESS_AUDIT_WORKER_JAR:}") String workerJar,
                @Value("${FA_ACCESS_AUDIT_REPORTS:${user.home}/FiscalAudit/execucoes}") Path reports,
                OpenBaoTokens tokens, CompanyAudits audits) {
        this.workerJar = workerJar;
        this.reports = reports.toAbsolutePath();
        this.tokens = tokens;
        this.audits = audits;
    }

    State state(UUID company) {
        Run current = running.get(company);
        List<Run> history = history(company);
        Run latest = current != null ? current : history.isEmpty() ? null : history.getFirst();
        if (workerJar.isBlank() || !Files.isRegularFile(Path.of(workerJar)) || !tokens.configured()) {
            return new State(false, "O worker de pesquisa não está disponível no servidor.", latest);
        }
        return new State(true, null, latest);
    }

    /** Inicia uma execução por papel, uma depois da outra. Devolve a primeira. */
    Run start(AccessStore.Company company, YearMonth month, List<String> papeis) {
        if (papeis.isEmpty() || !PAPEIS.containsAll(papeis)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        State state = state(company.id());
        if (!state.available()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, state.reason());
        if (running.containsKey(company.id())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Já existe uma pesquisa de NF-e desta empresa em andamento.");
        }
        if (!audits.tryReserveWorker()) throw new ResponseStatusException(HttpStatus.CONFLICT, audits.busyReason());
        Run first = newRun(month, papeis.getFirst());
        running.put(company.id(), first);
        try {
            executor.execute(() -> {
                try {
                    Run current = first;
                    for (int i = 0; i < papeis.size(); i++) {
                        if (i > 0) {
                            current = newRun(month, papeis.get(i));
                            running.put(company.id(), current);
                        }
                        execute(company, month, current);
                    }
                } finally {
                    running.remove(company.id());
                    audits.releaseWorker();
                }
            });
        } catch (RuntimeException error) {
            running.remove(company.id(), first);
            audits.releaseWorker();
            throw error;
        }
        return first;
    }

    /**
     * Confere, antes de iniciar a auditoria combinada, se a pesquisa de NF-e pode entrar na fila: worker disponível
     * e nenhuma pesquisa da empresa já em andamento ou aguardando.
     */
    void checkCanQueue(UUID company, List<String> papeis) {
        if (papeis.isEmpty() || !PAPEIS.containsAll(papeis)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        State state = state(company);
        if (!state.available()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, state.reason());
        if (running.containsKey(company)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Já existe uma pesquisa de NF-e desta empresa em andamento.");
        }
    }

    /**
     * Coloca a pesquisa na fila da vaga única do worker: ela começa quando a execução em andamento (normalmente a
     * auditoria de NFS-e iniciada junto) terminar. Enquanto espera, a situação é {@code NA_FILA}.
     */
    Run enqueue(AccessStore.Company company, YearMonth month, List<String> papeis) {
        checkCanQueue(company.id(), papeis);
        Run queued = new Run(UUID.randomUUID(), month.toString(), papeis.getFirst(), "NA_FILA", Instant.now().toString(),
                null, null, null);
        if (running.putIfAbsent(company.id(), queued) != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Já existe uma pesquisa de NF-e desta empresa em andamento.");
        }
        try {
            executor.execute(() -> {
                try {
                    audits.acquireWorker();
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    running.remove(company.id());
                    return;
                }
                try {
                    for (int i = 0; i < papeis.size(); i++) {
                        Run current = i == 0 ? new Run(queued.id(), queued.month(), queued.papel(), "EM_EXECUCAO",
                                Instant.now().toString(), null, null, null) : newRun(month, papeis.get(i));
                        running.put(company.id(), current);
                        execute(company, month, current);
                    }
                } finally {
                    running.remove(company.id());
                    audits.releaseWorker();
                }
            });
        } catch (RuntimeException error) {
            running.remove(company.id(), queued);
            throw error;
        }
        return queued;
    }

    private static Run newRun(YearMonth month, String papel) {
        return new Run(UUID.randomUUID(), month.toString(), papel, "EM_EXECUCAO", Instant.now().toString(), null, null, null);
    }

    /** Execuções da empresa, da mais recente para a mais antiga. */
    List<Run> history(UUID company) {
        Path dir = reports.resolve(company.toString()).resolve(FOLDER);
        List<Run> runs = new ArrayList<>();
        if (Files.isDirectory(dir)) {
            try (var children = Files.list(dir)) {
                for (Path child : children.toList()) {
                    Path status = child.resolve(STATUS_FILE);
                    if (!Files.isRegularFile(status)) continue;
                    try {
                        runs.add(json.readValue(status.toFile(), Run.class));
                    } catch (RuntimeException ignored) {
                        // situação corrompida: a execução fica fora do histórico
                    }
                }
            } catch (IOException error) {
                throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR);
            }
        }
        Run current = running.get(company);
        if (current != null) {
            runs.removeIf(r -> r.id().equals(current.id()));
            runs.add(current);
        }
        runs.sort(Comparator.comparing(Run::startedAt).reversed());
        return runs;
    }

    /** Situação e relatório da execução (notas, totais, avisos). */
    JsonNode detail(UUID company, UUID run) {
        Path dir = reports.resolve(company.toString()).resolve(FOLDER).resolve(run.toString());
        if (!Files.isRegularFile(dir.resolve(STATUS_FILE))) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        ObjectNode out = json.createObjectNode();
        out.set("execucao", json.readTree(dir.resolve(STATUS_FILE).toFile()));
        Path report = report(dir);
        if (report != null) {
            JsonNode body = json.readTree(report.toFile());
            for (String field : List.of("sieg", "sefaz", "totais", "porUf", "notas", "avisos", "resultado")) {
                if (body.has(field)) out.set(field, body.get(field));
            }
        }
        return out;
    }

    private Run execute(AccessStore.Company company, YearMonth month, Run run) {
        Process process = null;
        Path output = reports.resolve(company.id().toString()).resolve(FOLDER).resolve(run.id().toString());
        String status = "FALHOU";
        Summary summary = null;
        String message = null;
        try {
            Files.createDirectories(output);
            write(output, run);
            String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
            var command = new ProcessBuilder(List.of(java, "-jar", workerJar, "--spring.profiles.active=reconcile-once,nfe55",
                    "--spring.config.location=classpath:/", "--fa.reconcile.cnpj=" + company.cnpj(),
                    "--fa.reconcile.month=" + month, "--fa.reconcile.papel=" + run.papel(),
                    "--fa.reconcile.output-dir=" + output));
            var env = command.environment();
            env.putAll(Map.of("FA_EXTERNAL_CALLS_ENABLED", "true", "FA_EXTERNAL_WRITES_ENABLED", "false",
                    "FA_DEMO_MODE", "false", "ADN_READ_ENABLED", "false", "SIEG_READ_ENABLED", "true",
                    "SIEG_WRITE_ENABLED", "false", "SIEG_BASE_URL", "https://api.sieg.com/api/v1"));
            env.put("OPENBAO_ADDR", tokens.address().toString());
            // Token de curta duração obtido pela API (AppRole); o worker nunca recebe role_id/secret_id.
            env.put("FA_BAO_TOKEN", tokens.token());
            for (String key : List.of("FA_BAO_ROLE_ID", "FA_BAO_SECRET_ID", "FA_BAO_APPROLE_FILE", "FA_BAO_CERT_TOKEN",
                    "ADN_CERT_SECRET_REF", "ADN_CERT_SECRET_REFS", "ADN_CERT_THUMBPRINT", "SPRING_APPLICATION_JSON",
                    "FA_ACCESS_DB_PASSWORD", "FA_OIDC_CLIENT_SECRET")) {
                env.remove(key);
            }
            env.putIfAbsent("SIEG_SECRET_REF", "kv/SIEG");
            env.putIfAbsent("SIEG_SECRET_FIELD", "TOKEN_TESTE");
            Path log = output.resolve("worker.log");
            process = command.redirectErrorStream(true).redirectOutput(log.toFile()).start();
            if (!process.waitFor(TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
                status = "TEMPO_ESGOTADO";
                message = "A pesquisa passou de " + TIMEOUT_MINUTES + " minutos e foi interrompida.";
            } else {
                status = switch (process.exitValue()) {
                    case 0 -> "CONCLUIDA";
                    case 2 -> "CONCLUIDA_COM_AVISOS";
                    case 3 -> "INCONCLUSIVA";
                    default -> "FALHOU";
                };
                if ("FALHOU".equals(status)) {
                    message = failure(log);
                } else {
                    JsonNode body = readReport(output);
                    summary = summary(body);
                    if ("INCONCLUSIVA".equals(status) && body != null) {
                        List<String> reasons = new ArrayList<>();
                        body.path("resultado").path("motivos").forEach(r -> reasons.add(r.asString()));
                        message = reasons.isEmpty() ? null : String.join(" | ", reasons);
                    }
                }
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            message = "Pesquisa interrompida.";
        } catch (IOException | RuntimeException error) {
            message = error.getMessage();
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly().onExit().join();
        }
        Run done = new Run(run.id(), run.month(), run.papel(), status, run.startedAt(), Instant.now().toString(), message, summary);
        try {
            write(output, done);
        } catch (RuntimeException ignored) {
            // sem disco: o histórico perde esta execução, mas a vaga do worker é liberada
        }
        return done;
    }

    private void write(Path dir, Run run) {
        json.writeValue(dir.resolve(STATUS_FILE).toFile(), run);
    }

    private static Path report(Path dir) {
        try (var files = Files.list(dir)) {
            return files.filter(f -> f.getFileName().toString().startsWith("pesquisa-nfe55-")).findFirst().orElse(null);
        } catch (IOException error) {
            return null;
        }
    }

    private JsonNode readReport(Path dir) {
        Path report = report(dir);
        return report == null ? null : json.readTree(report.toFile());
    }

    static Summary summary(JsonNode body) {
        if (body == null) return null;
        JsonNode t = body.path("totais");
        return new Summary(t.path("quantidade").asInt(), t.path("valorTotal").asString("0"),
                t.path("autorizadas").path("quantidade").asInt(), t.path("canceladas").path("quantidade").asInt(),
                t.path("denegadas").path("quantidade").asInt(), t.path("semProtocolo").path("quantidade").asInt(),
                body.path("sieg").path("contagemInformada").asInt(-1), body.path("sieg").path("completo").asBoolean(false));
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
    record Run(UUID id, String month, String papel, String status, String startedAt, String finishedAt, String message,
               Summary summary) {}
    /** {@code valorTotal}: soma exata (texto decimal) de todas as notas do escopo, inclusive canceladas. */
    record Summary(int notas, String valorTotal, int autorizadas, int canceladas, int denegadas, int semProtocolo,
                   int contagemSieg, boolean siegCompleto) {}
}
