package com.fiscalaudit.worker.reconcile;

import com.fiscalaudit.connectors.adn.AdnDistributionClient;
import com.fiscalaudit.connectors.adn.AdnInventoryReader;
import com.fiscalaudit.connectors.adn.WindowsCertificateStore;
import com.fiscalaudit.connectors.sieg.SiegClient;
import com.fiscalaudit.connectors.sieg.SiegInventoryReader;
import com.fiscalaudit.fiscaldocuments.xml.CompressedPayloads;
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
@Profile("reconcile-once")
class ReconcileOnceRunner implements ApplicationRunner, ExitCodeGenerator {

    private static final Logger LOG = LoggerFactory.getLogger(ReconcileOnceRunner.class);

    private final Environment env;
    private int exitCode;

    ReconcileOnceRunner(Environment env) {
        this.env = env;
    }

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
        CompressedPayloads payloads = CompressedPayloads.defaults();
        NfseNacionalParser parser = new NfseNacionalParser();

        HttpClient adnHttp = HttpClient.newBuilder()
                .sslContext(WindowsCertificateStore.sslContext(required("ADN_CERT_THUMBPRINT")))
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        AdnDistributionClient adnClient = new AdnDistributionClient(URI.create(required("ADN_BASE_URL")), adnHttp,
                Duration.ofSeconds(60), payloads);
        AdnInventoryReader adnReader = new AdnInventoryReader(adnClient, parser, d -> Thread.sleep(d.toMillis()),
                Duration.ofMillis(500), env.getProperty("ADN_MAX_PAGES", Integer.class, 2000));

        // HTTP/1.1: via HTTP/2 o POST vazio de create-jwt sai sem Content-Length e o SIEG responde 411 (09/12/2026).
        HttpClient plainHttp = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        String apiKey = new OpenBaoKv(URI.create(env.getProperty("OPENBAO_ADDR", "http://127.0.0.1:8200")), plainHttp)
                .read(required("FA_BAO_TOKEN"), required("SIEG_SECRET_REF"), required("SIEG_SECRET_FIELD"));
        SiegClient siegClient = new SiegClient(URI.create(required("SIEG_BASE_URL")), apiKey, plainHttp,
                Duration.ofSeconds(120), d -> Thread.sleep(d.toMillis()), Instant::now, payloads);
        SiegInventoryReader siegReader = new SiegInventoryReader(siegClient, parser);

        MonthlyReconciliation reconciliation = new MonthlyReconciliation(
                (c, m, z) -> {
                    LOG.info("ADN: lendo a fila de distribuição de {} ...", c.formatted());
                    return adnReader.read(c, m, z, 0);
                },
                new MonthlyReconciliation.SiegSource() {
                    @Override
                    public com.fiscalaudit.connectors.sieg.SiegInventory read(Cnpj c, YearMonth m, ZoneId z) {
                        LOG.info("SIEG: contando e baixando NFS-e de {} em {} ...", c.formatted(), m);
                        return siegReader.read(c, m, z);
                    }

                    @Override
                    public List<byte[]> byKey(String chave) {
                        return siegClient.baixarNfsePorChave(chave);
                    }
                }, parser, 20);

        Instant inicio = Instant.now();
        MonthlyReconciliation.Outcome outcome = reconciliation.run(empresa, mes, zona);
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
                "empresa", empresa.formatted(), "mes", mes.toString(), "modo", "somente leitura, somente aviso"));
        Map<String, Object> adn = new LinkedHashMap<>();
        adn.put("completo", o.adn().completo());
        adn.put("motivoIncompleto", o.adn().motivoIncompleto());
        adn.put("tipoConsulta", o.adn().tipoConsulta());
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
        sieg.put("foraDoEscopo", o.sieg().foraDoEscopo());
        sieg.put("naoInterpretados", o.sieg().naoInterpretados());
        report.put("sieg", sieg);
        report.put("resultado", o.resultado());
        report.put("confirmacoesPorChave", o.confirmacoes());
        report.put("avisos", o.avisos());
        try {
            Files.createDirectories(dir);
            Path file = dir.resolve("conciliacao-" + empresa.value() + "-" + mes + "-"
                    + DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneId.systemDefault()).format(fim)
                    + ".json");
            JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build().writeValue(file.toFile(), report);
            return file;
        } catch (IOException e) {
            throw new UncheckedIOException("Não foi possível gravar o relatório.", e);
        }
    }

    private static void print(Cnpj empresa, YearMonth mes, MonthlyReconciliation.Outcome o, Path arquivo) {
        ReconciliationResult r = o.resultado();
        StringBuilder out = new StringBuilder(System.lineSeparator())
                .append("==== Conciliação NFS-e emitidas: ").append(empresa.formatted()).append(" | ").append(mes)
                .append(" ====").append(System.lineSeparator())
                .append("Ambiente Nacional: ").append(o.adn().notas().size()).append(" NFS-e no mês; fila lida até NSU ")
                .append(o.adn().ultimoNsu()).append(" em ").append(o.adn().paginas()).append(" página(s); ")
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
