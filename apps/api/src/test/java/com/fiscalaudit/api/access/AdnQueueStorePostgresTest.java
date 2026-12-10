package com.fiscalaudit.api.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Fila do ADN no PostgreSQL real (banco descartável): cursor só avança com os documentos gravados, linhas depois da
 * última página são descartadas, repetição não duplica, exportação traz só o que pode ser do mês. Dados fictícios.
 */
@EnabledIfEnvironmentVariable(named = "FA_ACCESS_TEST_DB_URL", matches = ".+")
class AdnQueueStorePostgresTest {
    private static final ZoneId SP = ZoneId.of("America/Sao_Paulo");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String SHA = "a".repeat(64);
    private static final String XML = Base64.getEncoder().encodeToString(new byte[] {31, -117, 8, 0, 1, 2, 3});

    private static String nota(long nsu, String chave, String competencia, String emissao) {
        return """
                {"tipo":"documento","nsu":%d,"categoria":"NFSE","chave":"%s","tipoDocumento":"NFSE","legivel":true,\
                "prestador":"77665544000102","tomador":"11222333000181","competencia":"%s","emissao":"%s",\
                "sha256":"%s","xmlGzip":"%s"}""".formatted(nsu, chave, competencia, emissao, SHA, XML);
    }

    private static String chave(int n) {
        return "%050d".formatted(n);
    }

    @Test
    void cursorAvancaJuntoComOsDocumentosEExportacaoTrazSoOQuePodeSerDoMes(@TempDir Path dir) throws Exception {
        var access = new IdentityConfiguration().accessStore(System.getenv("FA_ACCESS_TEST_DB_URL"),
                System.getenv("FA_ACCESS_TEST_DB_USER"), System.getenv("FA_ACCESS_TEST_DB_PASSWORD"),
                UUID.randomUUID(), Optional.empty());
        access.addCompany("77665544000102", "Gama Fila (ensaio da fila ADN)");
        UUID company = access.jdbc().sql("SELECT id FROM fiscal_access.company WHERE cnpj = '77665544000102'")
                .query(UUID.class).single();
        access.jdbc().sql("DELETE FROM fiscal_access.adn_document WHERE company_id = ?").param(company).update();
        access.jdbc().sql("DELETE FROM fiscal_access.adn_queue_cursor WHERE company_id = ?").param(company).update();
        var store = new AdnQueueStore(access.dataSource());

        // Primeira leitura: duas páginas completas e uma terceira cortada (worker interrompido).
        Path novos = dir.resolve("novos.jsonl");
        Files.writeString(novos, String.join("\n", List.of(
                nota(10, chave(1), "2026-11-01", "2026-11-06T10:00:00-03:00"),
                "{\"tipo\":\"documento\",\"nsu\":11,\"categoria\":\"CANCELAMENTO\",\"chave\":\"" + chave(1)
                        + "\",\"tipoDocumento\":\"EVENTO\",\"tipoEvento\":\"CANCELAMENTO\",\"legivel\":false}",
                "{\"tipo\":\"pagina\",\"ultimoNsu\":11}",
                nota(20, chave(2), "2026-10-01", "2026-10-20T10:00:00-03:00"),
                "{\"tipo\":\"documento\",\"nsu\":21,\"categoria\":\"NFSE\",\"chave\":\"x\",\"tipoDocumento\":\"NFSE\","
                        + "\"legivel\":false,\"erro\":\"Atributo Id fora do formato\",\"sha256\":\"" + SHA
                        + "\",\"xmlGzip\":\"" + XML + "\"}",
                nota(22, chave(3), "2026-10-01", "2026-11-01T01:00:00-03:00"),
                "{\"tipo\":\"pagina\",\"ultimoNsu\":22}",
                nota(30, chave(4), "2026-11-01", "2026-11-30T10:00:00-03:00"),
                "{\"tipo\":\"docum")), StandardCharsets.UTF_8);

        AdnQueue.Ingested first = store.ingest(company, 0, novos);

        assertThat(first).isEqualTo(new AdnQueue.Ingested(5, 1, 22));
        assertThat(store.ingest(company, 0, novos)).isEqualTo(new AdnQueue.Ingested(5, 1, 22));
        assertThat(access.jdbc().sql("SELECT count(*) FROM fiscal_access.adn_document WHERE company_id = ?")
                .param(company).query(Integer.class).single()).isEqualTo(5);

        Path base = dir.resolve("base.jsonl");
        assertThat(store.export(company, YearMonth.of(2026, 11), SP, base)).isEqualTo(22);
        List<JsonNode> lines = Files.readAllLines(base).stream().map(JSON::readTree).toList();
        assertThat(lines.getFirst().path("ultimoNsu").asLong()).isEqualTo(22);
        // NSU 10 (competência 11), 11 (cancelamento dela), 21 (ilegível, pendente) e 22 (emitida em 11). Não o 20.
        assertThat(lines.subList(1, lines.size())).extracting(l -> l.path("nsu").asLong() + ":" + l.path("pendente").asBoolean())
                .containsExactly("10:false", "11:false", "21:true", "22:false");
        assertThat(lines.get(1).path("xmlGzip").asString()).isEqualTo(XML);

        // O NSU 21 passou a ser lido (parser corrigido): a linha da base vira atualização, sem marca de página.
        Path reparsed = dir.resolve("reparsed.jsonl");
        Files.writeString(reparsed, nota(21, chave(5), "2026-11-01", "2026-11-02T10:00:00-03:00"));
        assertThat(store.ingest(company, 22, reparsed)).isEqualTo(new AdnQueue.Ingested(1, 0, 22));
        assertThat(access.jdbc().sql("SELECT readable FROM fiscal_access.adn_document WHERE company_id = ? AND nsu = 21")
                .param(company).query(Boolean.class).single()).isTrue();

        // Linha inválida: nada é gravado e o cursor não se move.
        Path invalid = dir.resolve("invalid.jsonl");
        Files.writeString(invalid, nota(40, "chave com espaço", "2026-11-01", "2026-11-02T10:00:00-03:00")
                + "\n{\"tipo\":\"pagina\",\"ultimoNsu\":40}\n");
        assertThatThrownBy(() -> store.ingest(company, 22, invalid)).hasMessageContaining("chave");
        assertThat(store.export(company, YearMonth.of(2026, 11), SP, base)).isEqualTo(22);
    }
}
