package com.fiscalaudit.api.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
            assertThat(run.papel()).isEqualTo("EMITIDAS");
            assertThatThrownBy(() -> audits.nationalPdf(company, run.id()))
                    .hasMessageContaining("anterior ao relatório nacional");

            // Ambas: emitidas e depois recebidas, cada uma com sua execução.
            var first = audits.start(company, YearMonth.of(2025, 10), java.util.List.of("EMITIDAS", "RECEBIDAS"), "COMPETENCIA");
            for (int attempt = 0; attempt < 200 && (audits.history(company.id()).size() < 3 || audits.history(company.id())
                    .stream().anyMatch(r -> r.status().equals("EM_EXECUCAO"))); attempt++) {
                Thread.sleep(100);
            }
            var runs = audits.history(company.id());
            assertThat(runs).hasSize(3).allMatch(r -> r.status().equals("CONCLUIDA_COM_AVISOS"));
            assertThat(runs.subList(0, 2)).extracting(CompanyAudits.Run::papel).containsExactlyInAnyOrder("EMITIDAS", "RECEBIDAS");
            assertThat(runs.subList(0, 2)).extracting(CompanyAudits.Run::base).containsOnly("COMPETENCIA");
            assertThat(runs).extracting(CompanyAudits.Run::id).contains(first.id());
            assertThatThrownBy(() -> audits.start(company, YearMonth.of(2025, 10), java.util.List.of("VENDAS"), "EMISSAO"))
                    .hasMessageContaining("400");
        } finally {
            audits.close();
        }
    }

    @Test
    void exportaABaseDoAdnAoWorkerEGravaOsDocumentosNovosDepois() throws Exception {
        Path jar = fixtureJar();
        var calls = new java.util.ArrayList<String>();
        AdnQueue queue = new AdnQueue() {
            @Override
            public long export(UUID company, YearMonth month, java.time.ZoneId zone, Path file) {
                calls.add("export " + month + " " + zone);
                try {
                    Files.writeString(file, "{\"tipo\":\"cursor\",\"ultimoNsu\":7}");
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
                return 7;
            }

            @Override
            public Ingested ingest(UUID company, long exportedCursor, Path file) {
                try {
                    calls.add("ingest " + exportedCursor + " " + Files.readString(file).strip());
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
                return new Ingested(1, 0, 9);
            }
        };
        var audits = new CompanyAudits(jar.toString(), temp.resolve("reports"), "0".repeat(40), "token-sintetico",
                mock(CompanyCertificates.class), queue);
        try {
            var company = new AccessStore.Company(UUID.randomUUID(), "11222333000181", "Empresa sintética");

            var run = audits.runNow(company, YearMonth.of(2025, 10), "RECEBIDAS", "COMPETENCIA");

            assertThat(run.status()).isEqualTo("CONCLUIDA_COM_AVISOS");
            assertThat(calls).containsExactly("export 2025-10 America/Sao_Paulo", "ingest 7 novos-da-fixture base-recebida");
            Path dir = temp.resolve("reports").resolve(company.id().toString()).resolve(run.id().toString());
            assertThat(dir.resolve(CompanyAudits.ADN_BASE_FILE)).doesNotExist();
            assertThat(dir.resolve(CompanyAudits.ADN_NEW_FILE)).doesNotExist();
        } finally {
            audits.close();
        }
    }

    private Path fixtureJar() throws IOException {
        Path jar = temp.resolve("fixture-queue.jar");
        var manifest = new Manifest();
        manifest.getMainAttributes().putValue("Manifest-Version", "1.0");
        manifest.getMainAttributes().putValue("Main-Class", Fixture.class.getName());
        String entry = Fixture.class.getName().replace('.', '/') + ".class";
        try (var output = new JarOutputStream(Files.newOutputStream(jar), manifest);
             var fixture = Fixture.class.getResourceAsStream("/" + entry)) {
            output.putNextEntry(new JarEntry(entry));
            fixture.transferTo(output);
        }
        return jar;
    }

    public static class Fixture {
        public static void main(String[] args) throws IOException {
            if (!Arrays.asList(args).containsAll(Arrays.asList("--fa.reconcile.cnpj=11222333000181",
                    "--fa.reconcile.month=2025-10", "--spring.profiles.active=reconcile-once"))
                    || Arrays.stream(args).noneMatch(a -> a.matches("--fa[.]reconcile[.]papel=(EMITIDAS|RECEBIDAS)"))
                    || Arrays.stream(args).noneMatch(a -> a.matches("--fa[.]reconcile[.]base=(EMISSAO|COMPETENCIA)"))
                    || !"false".equals(System.getenv("SIEG_WRITE_ENABLED"))) System.exit(1);
            String prefix = "--fa.reconcile.output-dir=";
            Path output = Arrays.stream(args).filter(arg -> arg.startsWith(prefix))
                    .map(arg -> Path.of(arg.substring(prefix.length()))).findFirst().orElseThrow();
            String novos = Arrays.stream(args).filter(a -> a.startsWith("--fa.reconcile.adn-novos="))
                    .map(a -> a.substring("--fa.reconcile.adn-novos=".length())).findFirst().orElse(null);
            String base = Arrays.stream(args).filter(a -> a.startsWith("--fa.reconcile.adn-base="))
                    .map(a -> a.substring("--fa.reconcile.adn-base=".length())).findFirst().orElse(null);
            if (novos != null) {
                Files.writeString(Path.of(novos), "novos-da-fixture" + (base != null && Files.readString(Path.of(base))
                        .contains("\"ultimoNsu\":7") ? " base-recebida" : " sem-base"));
            }
            Files.writeString(output.resolve("fixture.json"), """
                    {"resultado":{"totalReferencia":4,"totalDestino":3,"emComum":3,"diferencas":[{"tipo":"AUSENTE_NO_DESTINO"}]},"notas":[{"chave":"x","situacao":"FALTA_NO_SIEG"}]}
                    """);
            System.exit(2);
        }
    }
}
