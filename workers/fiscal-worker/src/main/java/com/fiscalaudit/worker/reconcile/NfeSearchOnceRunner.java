package com.fiscalaudit.worker.reconcile;

import com.fiscalaudit.connectors.sieg.SiegClient;
import com.fiscalaudit.connectors.sieg.SiegNfeInventory;
import com.fiscalaudit.connectors.sieg.SiegNfeReader;
import com.fiscalaudit.fiscaldocuments.xml.CompressedPayloads;
import com.fiscalaudit.fiscaldocuments.xml.NfeParser;
import com.fiscalaudit.shared.Cnpj;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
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
 * Pesquisa as NF-e modelo 55 de uma empresa no mês no SIEG e encerra (perfis {@code reconcile-once,nfe55}).
 * Somente leitura: {@code contar-xmls}, {@code baixar-xmls} e {@code baixar-eventos}; nenhuma rota de envio ou
 * manifestação. Mesmas travas do ADR-011 da auditoria de NFS-e, sem exigir o ADN.
 *
 * <p>Códigos de saída: 0 completa, 2 completa com avisos, 3 incompleta (o SIEG não foi lido por inteiro).
 */
@Component
@Profile("reconcile-once & nfe55")
class NfeSearchOnceRunner implements ApplicationRunner, ExitCodeGenerator {

    private static final Logger LOG = LoggerFactory.getLogger(NfeSearchOnceRunner.class);

    private final Environment env;
    private int exitCode;

    NfeSearchOnceRunner(Environment env) {
        this.env = env;
    }

    @Override
    public void run(ApplicationArguments args) {
        requireTrue("FA_EXTERNAL_CALLS_ENABLED");
        requireTrue("SIEG_READ_ENABLED");
        if (env.getProperty("FA_DEMO_MODE", Boolean.class, true)) {
            throw new IllegalStateException("FA_DEMO_MODE=true: o modo de demonstração não acessa serviços reais.");
        }
        if (env.getProperty("SIEG_WRITE_ENABLED", Boolean.class, false)) {
            throw new IllegalStateException("SIEG_WRITE_ENABLED precisa ser false: a pesquisa de NF-e é somente leitura.");
        }
        Cnpj empresa = Cnpj.of(required("fa.reconcile.cnpj"));
        YearMonth mes = YearMonth.parse(required("fa.reconcile.month"));
        String papel = env.getProperty("fa.reconcile.papel", "EMITIDAS");
        if (!papel.equals("EMITIDAS") && !papel.equals("RECEBIDAS")) {
            throw new IllegalArgumentException("Papel inválido: use EMITIDAS ou RECEBIDAS.");
        }
        boolean recebidas = papel.equals("RECEBIDAS");
        Path saida = Path.of(required("fa.reconcile.output-dir"));
        ZoneId zona = ZoneId.of(env.getProperty("FA_OFFICE_TIMEZONE", "America/Sao_Paulo"));

        HttpClient plainHttp = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NEVER).build();
        var vault = new OpenBaoKv(URI.create(env.getProperty("OPENBAO_ADDR", "http://127.0.0.1:8200")), plainHttp);
        String apiKey = vault.read(required("FA_BAO_TOKEN"), required("SIEG_SECRET_REF"), required("SIEG_SECRET_FIELD"));
        SiegClient client = new SiegClient(URI.create(required("SIEG_BASE_URL")), apiKey, plainHttp, Duration.ofSeconds(120),
                d -> Thread.sleep(d.toMillis()), Instant::now, CompressedPayloads.defaults());

        Instant inicio = Instant.now();
        LOG.info("SIEG: pesquisando NF-e modelo 55 {} de {} em {} ...", recebidas ? "recebidas" : "emitidas",
                empresa.formatted(), mes);
        SiegNfeInventory inventario = new SiegNfeReader(client, new NfeParser()).read(empresa, mes, recebidas, LocalDate.now(zona));
        Instant fim = Instant.now();

        NfeSearchReport.Content content = NfeSearchReport.of(inventario);
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("execucao", Map.of("inicio", inicio.toString(), "fim", fim.toString(), "empresa", empresa.formatted(),
                "mes", mes.toString(), "modo", "somente leitura", "papel", papel, "modelo", "NFE55"));
        report.putAll(content.body());
        Path arquivo = write(saida, empresa, mes, papel, fim, report);
        System.out.printf("%n==== Pesquisa NF-e 55 %s: %s | %s ====%nSIEG: contagem %d, recebidos %d, no escopo %d; %s%n"
                        + "Resultado: %s%nRelatório: %s%n", papel.toLowerCase(Locale.ROOT), empresa.formatted(), mes,
                inventario.contagemInformada(), inventario.xmlsRecebidos(), inventario.notas().size(),
                inventario.completo() ? "completo" : "INCOMPLETO: " + inventario.motivoIncompleto(), content.resultado(), arquivo);
        exitCode = content.exitCode();
    }

    @Override
    public int getExitCode() {
        return exitCode;
    }

    private static Path write(Path dir, Cnpj empresa, YearMonth mes, String papel, Instant fim, Map<String, Object> report) {
        try {
            Files.createDirectories(dir);
            Path file = dir.resolve("pesquisa-nfe55-" + empresa.value() + "-" + mes + "-" + papel.toLowerCase(Locale.ROOT) + "-"
                    + DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneId.systemDefault()).format(fim) + ".json");
            JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build().writeValue(file.toFile(), report);
            return file;
        } catch (IOException e) {
            throw new UncheckedIOException("Não foi possível gravar o relatório.", e);
        }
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
