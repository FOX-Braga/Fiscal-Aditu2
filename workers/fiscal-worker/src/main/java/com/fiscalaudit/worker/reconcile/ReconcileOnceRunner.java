package com.fiscalaudit.worker.reconcile;

import com.fiscalaudit.connectors.adn.AdnDistributionClient;
import com.fiscalaudit.connectors.adn.AdnInventoryReader;
import com.fiscalaudit.connectors.adn.WindowsCertificateStore;
import com.fiscalaudit.connectors.sieg.SiegClient;
import com.fiscalaudit.connectors.sieg.SiegInventoryReader;
import com.fiscalaudit.fiscaldocuments.xml.CompressedPayloads;
import com.fiscalaudit.fiscaldocuments.domain.NfseScope;
import com.fiscalaudit.fiscaldocuments.xml.NfseNacionalParser;
import com.fiscalaudit.reconciliation.domain.ReconciliationResult;
import com.fiscalaudit.shared.Cnpj;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Executa uma conciliação ADN × SIEG e encerra (perfil {@code reconcile-once}). Somente leitura.
 *
 * <p>Travas (ADR-011): exige {@code FA_EXTERNAL_CALLS_ENABLED}, {@code ADN_READ_ENABLED} e
 * {@code SIEG_READ_ENABLED} ligados, URLs base preenchidas e modo de demonstração desligado. O token do OpenBao
 * vem de {@code FA_BAO_TOKEN}, definido só no processo pelo script de execução.
 */
@Component
@Profile("reconcile-once & !nfe55")
class ReconcileOnceRunner implements ApplicationRunner, ExitCodeGenerator {

    private static final Logger LOG = LoggerFactory.getLogger(ReconcileOnceRunner.class);

    private final Environment env;
    private int exitCode;
    private String certificadoUsado;

    ReconcileOnceRunner(Environment env) {
        this.env = env;
    }

    private NfseScope escopo = NfseScope.EMITIDAS_POR_EMISSAO;

    @Override
    public void run(ApplicationArguments args) {
        requireTrue("FA_EXTERNAL_CALLS_ENABLED");
        requireTrue("ADN_READ_ENABLED");
        requireTrue("SIEG_READ_ENABLED");
        if (env.getProperty("FA_DEMO_MODE", Boolean.class, true)) {
            throw new IllegalStateException("FA_DEMO_MODE=true: o modo de demonstração não acessa serviços reais.");
        }
        Cnpj empresa = Cnpj.of(required("fa.reconcile.cnpj"));
        YearMonth mes = YearMonth.parse(required("fa.reconcile.month"));
        ZoneId zona = ZoneId.of(env.getProperty("FA_OFFICE_TIMEZONE", "America/Sao_Paulo"));
        Path saida = Path.of(required("fa.reconcile.output-dir"));
        escopo = NfseScope.of(env.getProperty("fa.reconcile.papel", "EMITIDAS"), env.getProperty("fa.reconcile.base", "EMISSAO"));
        CompressedPayloads payloads = CompressedPayloads.defaults();
        NfseNacionalParser parser = new NfseNacionalParser();

        // HTTP/1.1 preserva o Content-Length exigido pelo POST vazio de create-jwt no SIEG.
        HttpClient plainHttp = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        var vault = new OpenBaoKv(URI.create(env.getProperty("OPENBAO_ADDR", "http://127.0.0.1:8200")), plainHttp);
        // Certificados do escritório (procuração), em ordem de tentativa: ADN_CERT_SECRET_REFS="ref1,ref2".
        List<String> certRefs = new java.util.ArrayList<>();
        for (String ref : (env.getProperty("ADN_CERT_SECRET_REFS", "") + "," + env.getProperty("ADN_CERT_SECRET_REF", ""))
                .split(",")) {
            if (!ref.isBlank() && !certRefs.contains(ref.trim())) certRefs.add(ref.trim());
        }
        if (certRefs.isEmpty()) certRefs.add("windows:" + required("ADN_CERT_THUMBPRINT"));
        int maxPages = env.getProperty("ADN_MAX_PAGES", Integer.class, 2000);
        URI adnBase = URI.create(required("ADN_BASE_URL"));

        String apiKey = vault.read(required("FA_BAO_TOKEN"), required("SIEG_SECRET_REF"), required("SIEG_SECRET_FIELD"));
        SiegClient siegClient = new SiegClient(URI.create(required("SIEG_BASE_URL")), apiKey, plainHttp,
                Duration.ofSeconds(120), d -> Thread.sleep(d.toMillis()), Instant::now, payloads);
        SiegInventoryReader siegReader = new SiegInventoryReader(siegClient, parser);

        // Leitura incremental (ADR-016): a API exporta o que já guardou e o cursor; o que chegar de novo vai para
        // adn-novos.jsonl, que a API grava antes de avançar o cursor.
        String basePath = env.getProperty("fa.reconcile.adn-base", "");
        AdnInventoryReader.Base guardados = AdnQueueFiles.readBase(basePath.isBlank() ? null : Path.of(basePath), payloads);
        String novosPath = env.getProperty("fa.reconcile.adn-novos", "");
        AdnQueueFiles.Novos novos = novosPath.isBlank() ? null : new AdnQueueFiles.Novos(Path.of(novosPath));
        AdnInventoryReader.Destino destino = novos == null ? AdnInventoryReader.Destino.NENHUM : novos;
        if (guardados.ultimoNsu() > 0) {
            LOG.info("ADN: {} documento(s) guardado(s); a fila continua do NSU {}.", guardados.documentos().size(),
                    guardados.ultimoNsu());
        }

        MonthlyReconciliation reconciliation = new MonthlyReconciliation(
                (c, m, z) -> {
                    com.fiscalaudit.connectors.adn.AdnInventory last = null;
                    for (String ref : certRefs) {
                        String label = ref.startsWith("windows:") ? "certificado do Windows" : ref.substring(ref.lastIndexOf('/') + 1);
                        LOG.info("ADN: lendo a fila de distribuição de {} com {} ...", c.formatted(), label);
                        try {
                            var ssl = ref.startsWith("windows:")
                                    ? WindowsCertificateStore.sslContext(ref.substring("windows:".length()))
                                    : StoredCertificate.sslContext(vault.readData(required("FA_BAO_CERT_TOKEN"), ref));
                            HttpClient adnHttp = HttpClient.newBuilder().sslContext(ssl)
                                    .connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NEVER).build();
                            var reader = new AdnInventoryReader(new AdnDistributionClient(adnBase, adnHttp,
                                    Duration.ofSeconds(60), payloads), parser, d -> Thread.sleep(d.toMillis()),
                                    Duration.ofMillis(500), maxPages);
                            last = reader.read(c, m, z, escopo, guardados, destino);
                        } catch (RuntimeException e) {
                            last = new com.fiscalaudit.connectors.adn.AdnInventory(false, label + ": " + e.getMessage(),
                                    List.of(), java.util.Set.of(), 0, 0, guardados.ultimoNsu(), List.of(), null,
                                    guardados.ultimoNsu(), 0);
                        }
                        // Recusa logo na primeira página (sem procuração para este CNPJ): tenta o próximo certificado.
                        if (last.completo() || last.documentosLidos() > 0) {
                            certificadoUsado = label;
                            return last;
                        }
                        LOG.warn("ADN: {} não obteve a fila de {}: {}", label, c.formatted(), last.motivoIncompleto());
                    }
                    return last;
                },
                new MonthlyReconciliation.SiegSource() {
                    @Override
                    public com.fiscalaudit.connectors.sieg.SiegInventory read(Cnpj c, YearMonth m, ZoneId z) {
                        LOG.info("SIEG: contando e baixando NFS-e {} de {} em {} ...", escopo.descricao(), c.formatted(), m);
                        return siegReader.read(c, m, z, escopo, java.time.LocalDate.now(z));
                    }

                    @Override
                    public List<byte[]> byKey(String chave) {
                        return siegClient.baixarNfsePorChave(chave);
                    }
                }, parser, 20).comRotulo(escopo.descricao() + ", mês");

        Instant inicio = Instant.now();
        MonthlyReconciliation.Outcome outcome;
        try {
            outcome = reconciliation.run(empresa, mes, zona);
        } finally {
            if (novos != null) novos.close();
        }
        Instant fim = Instant.now();

        Path arquivo = write(saida, empresa, mes, inicio, fim, outcome);
        print(empresa, mes, outcome, arquivo);
        ReconciliationResult r = outcome.resultado();
        exitCode = r.status() == ReconciliationResult.Status.INCONCLUSIVA ? 3 : r.alertas().isEmpty() ? 0 : 2;
    }

    @Override
    public int getExitCode() {
        return exitCode;
    }

    private Path write(Path dir, Cnpj empresa, YearMonth mes, Instant inicio, Instant fim,
            MonthlyReconciliation.Outcome o) {
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("execucao", Map.of("inicio", inicio.toString(), "fim", fim.toString(),
                "empresa", empresa.formatted(), "mes", mes.toString(), "modo", "somente leitura, somente aviso",
                "papel", escopo.papel().name(), "base", escopo.base().name()));
        Map<String, Object> adn = new LinkedHashMap<>();
        adn.put("completo", o.adn().completo());
        adn.put("motivoIncompleto", o.adn().motivoIncompleto());
        adn.put("tipoConsulta", o.adn().tipoConsulta());
        adn.put("certificadoUsado", certificadoUsado);
        adn.put("nsuInicial", o.adn().nsuInicial());
        adn.put("documentosDaBase", o.adn().documentosDaBase());
        adn.put("paginas", o.adn().paginas());
        adn.put("documentosLidos", o.adn().documentosLidos());
        adn.put("ultimoNsu", o.adn().ultimoNsu());
        adn.put("nfseEmitidasNoMes", o.adn().notas().size());
        adn.put("cancelamentosNaFila", o.adn().chavesCanceladas().size());
        adn.put("naoInterpretados", o.adn().naoInterpretados());
        report.put("ambienteNacional", adn);
        Map<String, Object> sieg = new LinkedHashMap<>();
        sieg.put("completo", o.sieg().completo());
        sieg.put("motivoIncompleto", o.sieg().motivoIncompleto());
        sieg.put("contagemInformada", o.sieg().contagemInformada());
        sieg.put("xmlsRecebidos", o.sieg().xmlsRecebidos());
        sieg.put("paginas", o.sieg().paginas());
        sieg.put("nfseNoEscopo", o.sieg().notas().size());
        sieg.put("espelhosMunicipais", o.sieg().municipais().size());
        sieg.put("municipaisSemCorrespondente", o.municipaisSemPar().size());
        sieg.put("foraDoEscopo", o.sieg().foraDoEscopo());
        sieg.put("naoInterpretados", o.sieg().naoInterpretados());
        report.put("sieg", sieg);
        report.put("totais", AuditTotals.of(o));
        report.put("resultado", o.resultado());
        report.put("confirmacoesPorChave", o.confirmacoes());
        report.put("avisos", o.avisos());
        report.put("notas", AuditNotes.rows(o, ZoneId.of(env.getProperty("FA_OFFICE_TIMEZONE", "America/Sao_Paulo"))));
        report.put("relatorioNacional", PortalReport.of(o.adn().notas(), o.adn().chavesCanceladas()));
        try {
            Files.createDirectories(dir);
            Path file = dir.resolve("conciliacao-" + empresa.value() + "-" + mes + "-" + escopo.papel().name().toLowerCase(java.util.Locale.ROOT) + "-"
                    + DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneId.systemDefault()).format(fim)
                    + ".json");
            JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build().writeValue(file.toFile(), report);
            return file;
        } catch (IOException e) {
            throw new UncheckedIOException("Não foi possível gravar o relatório.", e);
        }
    }

    private void print(Cnpj empresa, YearMonth mes, MonthlyReconciliation.Outcome o, Path arquivo) {
        ReconciliationResult r = o.resultado();
        StringBuilder out = new StringBuilder(System.lineSeparator())
                .append("==== Conciliação NFS-e ").append(escopo.descricao()).append(": ").append(empresa.formatted()).append(" | ").append(mes)
                .append(" ====").append(System.lineSeparator())
                .append("Ambiente Nacional: ").append(o.adn().notas().size()).append(" NFS-e no mês; fila lida até NSU ")
                .append(o.adn().ultimoNsu()).append(" em ").append(o.adn().paginas()).append(" página(s)")
                .append(o.adn().nsuInicial() > 0 ? " a partir do NSU " + o.adn().nsuInicial() + " (" + o.adn().documentosDaBase()
                        + " documento(s) guardado(s))" : "").append("; ")
                .append(o.adn().completo() ? "completo" : "INCOMPLETO: " + o.adn().motivoIncompleto())
                .append(System.lineSeparator())
                .append("SIEG: contagem ").append(o.sieg().contagemInformada()).append(", recebidos ")
                .append(o.sieg().xmlsRecebidos()).append(", no escopo ").append(o.sieg().notas().size()).append("; ")
                .append(o.sieg().completo() ? "completo" : "INCOMPLETO: " + o.sieg().motivoIncompleto())
                .append(System.lineSeparator())
                .append("Resultado: ").append(r.status()).append(" | em comum ").append(r.emComum())
                .append(" | alertas ").append(r.alertas().size()).append(System.lineSeparator());
        o.avisos().forEach(a -> out.append(a).append(System.lineSeparator()));
        out.append("Relatório: ").append(arquivo).append(System.lineSeparator());
        System.out.print(out);
    }

    private String required(String key) {
        String value = env.getProperty(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Configuração obrigatória ausente: " + key + ".");
        }
        return value.trim();
    }

    private void requireTrue(String key) {
        if (!env.getProperty(key, Boolean.class, false)) {
            throw new IllegalStateException(key + " precisa ser true para esta execução de leitura.");
        }
    }
}
