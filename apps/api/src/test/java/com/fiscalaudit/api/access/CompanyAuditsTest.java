package com.fiscalaudit.api.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.UUID;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CompanyAuditsTest {
    @TempDir
    Path temp;

    @Test
    void startsReadOnlyWorkerAndPublishesItsSummary() throws Exception {
        Path jar = temp.resolve("fixture.jar");
        var manifest = new Manifest();
        manifest.getMainAttributes().putValue("Manifest-Version", "1.0");
        manifest.getMainAttributes().putValue("Main-Class", Fixture.class.getName());
        String entry = Fixture.class.getName().replace('.', '/') + ".class";
        try (var output = new JarOutputStream(Files.newOutputStream(jar), manifest);
             var fixture = Fixture.class.getResourceAsStream("/" + entry)) {
            output.putNextEntry(new JarEntry(entry));
            fixture.transferTo(output);
        }

        var audits = new CompanyAudits(jar.toString(), temp.resolve("reports"), "0".repeat(40), "token-sintetico",
                mock(CompanyCertificates.class));
        try {
            var company = new AccessStore.Company(UUID.randomUUID(), "11222333000181", "Empresa sintética");
            assertThat(audits.start(company, YearMonth.of(2025, 10)).status()).isEqualTo("EM_EXECUCAO");
            for (int attempt = 0; attempt < 100 && audits.state(company.id()).run().status().equals("EM_EXECUCAO"); attempt++) {
                Thread.sleep(100);
            }
            var run = audits.state(company.id()).run();
            assertThat(run.status()).isEqualTo("CONCLUIDA_COM_AVISOS");
            assertThat(run.month()).isEqualTo("2025-10");
            assertThat(run.summary()).isEqualTo(new CompanyAudits.Summary(4, 3, 3, 1, 1, 0, 0));
            assertThat(audits.history(company.id())).extracting(CompanyAudits.Run::id).containsExactly(run.id());
            var detail = audits.detail(company.id(), run.id());
            assertThat(detail.path("resultado").path("totalReferencia").asInt()).isEqualTo(4);
            assertThat(detail.path("notas")).hasSize(1);
            assertThat(detail.path("execucao").path("status").asString()).isEqualTo("CONCLUIDA_COM_AVISOS");
        } finally {
            audits.close();
        }
    }

    public static class Fixture {
        public static void main(String[] args) throws IOException {
            if (!Arrays.asList(args).containsAll(Arrays.asList("--fa.reconcile.cnpj=11222333000181",
                    "--fa.reconcile.month=2025-10", "--spring.profiles.active=reconcile-once"))
                    || !"false".equals(System.getenv("SIEG_WRITE_ENABLED"))) System.exit(1);
            String prefix = "--fa.reconcile.output-dir=";
            Path output = Arrays.stream(args).filter(arg -> arg.startsWith(prefix))
                    .map(arg -> Path.of(arg.substring(prefix.length()))).findFirst().orElseThrow();
            Files.writeString(output.resolve("fixture.json"), """
                    {"resultado":{"totalReferencia":4,"totalDestino":3,"emComum":3,"diferencas":[{"tipo":"AUSENTE_NO_DESTINO"}]},"notas":[{"chave":"x","situacao":"FALTA_NO_SIEG"}]}
                    """);
            System.exit(2);
        }
    }
}
