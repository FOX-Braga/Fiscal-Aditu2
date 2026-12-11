package com.fiscalaudit.api.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Worker simulado por um jar de teste; nenhum serviço externo é chamado. Dados fictícios. */
class NfeSearchesTest {
    @TempDir
    Path temp;

    private Path fixtureJar() throws IOException {
        Path jar = temp.resolve("nfe-fixture.jar");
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

    private static OpenBaoTokens tokens() {
        return OpenBaoTokens.fixed(URI.create("http://127.0.0.1:8200"), "token-sintetico");
    }

    @Test
    void executaOWorkerSomenteLeituraPorPapelEGuardaOHistoricoSeparado() throws Exception {
        var reports = temp.resolve("reports");
        var audits = new CompanyAudits(fixtureJar().toString(), reports, "0".repeat(40), "token-sintetico",
                mock(CompanyCertificates.class));
        var searches = new NfeSearches(fixtureJar().toString(), reports, tokens(), audits);
        try {
            var company = new AccessStore.Company(UUID.randomUUID(), "11222333000181", "Empresa sintética");
            assertThat(searches.state(company.id()).available()).isTrue();
            var first = searches.start(company, YearMonth.of(2026, 11), List.of("EMITIDAS", "RECEBIDAS"));
            assertThat(first.status()).isEqualTo("EM_EXECUCAO");
            // A vaga do worker é a mesma da auditoria de NFS-e.
            assertThatThrownBy(() -> audits.start(company, YearMonth.of(2026, 11))).hasMessageContaining("409");
            for (int i = 0; i < 300 && (searches.history(company.id()).size() < 2
                    || searches.history(company.id()).stream().anyMatch(r -> r.status().equals("EM_EXECUCAO"))); i++) {
                Thread.sleep(100);
            }
            var runs = searches.history(company.id());
            assertThat(runs).hasSize(2).allMatch(r -> r.status().equals("CONCLUIDA_COM_AVISOS"));
            assertThat(runs).extracting(NfeSearches.Run::papel).containsExactlyInAnyOrder("EMITIDAS", "RECEBIDAS");
            assertThat(runs.getFirst().summary()).isEqualTo(new NfeSearches.Summary(2, "300.30", 1, 1, 0, 0, 2, true));
            var detail = searches.detail(company.id(), runs.getFirst().id());
            assertThat(detail.path("notas")).hasSize(2);
            assertThat(detail.path("sefaz").path("consultada").asBoolean(true)).isFalse();
            // O histórico das auditorias de NFS-e não mistura as pesquisas de NF-e.
            assertThat(audits.history(company.id())).isEmpty();
            assertThat(audits.tryReserveWorker()).isTrue();
            audits.releaseWorker();
            assertThatThrownBy(() -> searches.detail(company.id(), UUID.randomUUID())).hasMessageContaining("404");
            assertThatThrownBy(() -> searches.start(company, YearMonth.of(2026, 11), List.of("VENDAS"))).hasMessageContaining("400");
        } finally {
            searches.close();
            audits.close();
        }
    }

    @Test
    void naAuditoriaCombinadaANfeEsperaNaFilaAteOWorkerFicarLivre() throws Exception {
        var reports = temp.resolve("reports");
        var audits = new CompanyAudits(fixtureJar().toString(), reports, "0".repeat(40), "token-sintetico",
                mock(CompanyCertificates.class));
        var searches = new NfeSearches(fixtureJar().toString(), reports, tokens(), audits);
        try {
            var company = new AccessStore.Company(UUID.randomUUID(), "11222333000181", "Empresa sintética");
            assertThat(audits.tryReserveWorker()).isTrue(); // a auditoria de NFS-e ocupa o worker
            var queued = searches.enqueue(company, YearMonth.of(2026, 11), List.of("EMITIDAS"));
            assertThat(queued.status()).isEqualTo("NA_FILA");
            Thread.sleep(300);
            assertThat(searches.state(company.id()).run().status()).isEqualTo("NA_FILA");
            assertThatThrownBy(() -> searches.checkCanQueue(company.id(), List.of("EMITIDAS"))).hasMessageContaining("409");
            assertThatThrownBy(() -> searches.start(company, YearMonth.of(2026, 11), List.of("EMITIDAS"))).hasMessageContaining("409");
            audits.releaseWorker(); // a NFS-e terminou
            for (int i = 0; i < 300 && (searches.history(company.id()).isEmpty()
                    || !searches.history(company.id()).getFirst().status().equals("CONCLUIDA_COM_AVISOS")); i++) {
                Thread.sleep(100);
            }
            var runs = searches.history(company.id());
            assertThat(runs).hasSize(1).first().satisfies(r -> {
                assertThat(r.id()).isEqualTo(queued.id());
                assertThat(r.status()).isEqualTo("CONCLUIDA_COM_AVISOS");
            });
            for (int i = 0; i < 50 && !audits.tryReserveWorker(); i++) Thread.sleep(100);
            audits.releaseWorker();
        } finally {
            searches.close();
            audits.close();
        }
    }

    @Test
    void semWorkerOuSemCofreNaoInicia() {
        var tokens = mock(OpenBaoTokens.class);
        when(tokens.configured()).thenReturn(false);
        var searches = new NfeSearches("", temp, tokens, mock(CompanyAudits.class));
        var company = new AccessStore.Company(UUID.randomUUID(), "11222333000181", "Empresa sintética");
        assertThat(searches.state(company.id()).available()).isFalse();
        assertThatThrownBy(() -> searches.start(company, YearMonth.of(2026, 11), List.of("EMITIDAS"))).hasMessageContaining("503");
        assertThatThrownBy(() -> searches.enqueue(company, YearMonth.of(2026, 11), List.of("EMITIDAS"))).hasMessageContaining("503");
        searches.close();
    }

    /** Worker de teste: confere os argumentos e as travas de escrita e grava um relatório fictício. */
    public static class Fixture {
        public static void main(String[] args) throws IOException {
            var list = Arrays.asList(args);
            if (!list.containsAll(List.of("--fa.reconcile.cnpj=11222333000181", "--fa.reconcile.month=2026-11",
                    "--spring.profiles.active=reconcile-once,nfe55"))
                    || list.stream().noneMatch(a -> a.matches("--fa[.]reconcile[.]papel=(EMITIDAS|RECEBIDAS)"))
                    || !"false".equals(System.getenv("SIEG_WRITE_ENABLED"))
                    || !"false".equals(System.getenv("FA_EXTERNAL_WRITES_ENABLED"))
                    || System.getenv("ADN_CERT_SECRET_REFS") != null
                    || !"token-sintetico".equals(System.getenv("FA_BAO_TOKEN"))) {
                System.exit(1);
            }
            String prefix = "--fa.reconcile.output-dir=";
            Path output = list.stream().filter(a -> a.startsWith(prefix)).map(a -> Path.of(a.substring(prefix.length())))
                    .findFirst().orElseThrow();
            Files.writeString(output.resolve("pesquisa-nfe55-11222333000181-2026-11-emitidas-1.json"), """
                    {"sieg":{"completo":true,"contagemInformada":2},"sefaz":{"consultada":false},
                     "totais":{"quantidade":2,"valorTotal":"300.30","autorizadas":{"quantidade":1},"canceladas":{"quantidade":1},
                       "denegadas":{"quantidade":0},"semProtocolo":{"quantidade":0}},
                     "notas":[{"chave":"a","situacao":"AUTORIZADA"},{"chave":"b","situacao":"CANCELADA"}],
                     "avisos":["AVISO: ficticio"],"resultado":{"status":"COMPLETA_COM_AVISOS","motivos":[]}}
                    """);
            System.exit(2);
        }
    }
}
