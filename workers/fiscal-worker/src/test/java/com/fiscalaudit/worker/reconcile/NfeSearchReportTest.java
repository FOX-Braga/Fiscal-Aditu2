package com.fiscalaudit.worker.reconcile;

import static org.assertj.core.api.Assertions.assertThat;

import com.fiscalaudit.connectors.sieg.SiegNfeInventory;
import com.fiscalaudit.fiscaldocuments.domain.ChaveNfe;
import com.fiscalaudit.fiscaldocuments.domain.NfeDocument;
import com.fiscalaudit.fiscaldocuments.domain.NfeEvento;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Dados fictícios. */
class NfeSearchReportTest {

    private static final String EMPRESA = "11222333000181";

    private static ChaveNfe chave(String uf, long numero) {
        String base = uf + "2611" + EMPRESA + "55001" + String.format("%09d", numero) + "112345678";
        return ChaveNfe.of(base + ChaveNfe.digitoVerificador(base));
    }

    private static NfeDocument nota(ChaveNfe chave, String valor, Integer cStat, String dia) {
        return new NfeDocument(chave, 1, chave.numero(), OffsetDateTime.parse("2026-11-" + dia + "T10:00:00-04:00"), 1,
                "VENDA", EMPRESA, "EMITENTE FICTICIO", "MS", "44555666000110", "DESTINATARIO FICTICIO", "GO",
                new BigDecimal(valor), cStat, null, "1", null, "a".repeat(64));
    }

    private static NfeEvento cancelamento(ChaveNfe chave, int cStat) {
        return new NfeEvento(chave, "110111", 1, "Cancelamento", OffsetDateTime.parse("2026-11-20T10:00:00-04:00"),
                cStat, "2", "b".repeat(64));
    }

    private static SiegNfeInventory inventario(boolean completo, boolean eventosCompletos, List<NfeDocument> notas,
            List<NfeEvento> eventos, List<String> duplicadas) {
        return new SiegNfeInventory(completo, completo ? null : "o SIEG contou 4 NF-e e entregou 3 XMLs", 3, 3, 1, notas,
                eventosCompletos, eventosCompletos ? null : "HTTP 503", eventos.size(), eventos, List.of(), List.of(), duplicadas);
    }

    @Test
    @SuppressWarnings("unchecked")
    void situacaoPorProtocoloECancelamentoRegistradoComTotaisExatos() {
        ChaveNfe a = chave("50", 1);
        ChaveNfe b = chave("50", 2);
        ChaveNfe c = chave("51", 3);
        var content = NfeSearchReport.of(inventario(true, true,
                List.of(nota(c, "0.30", 302, "12"), nota(b, "0.20", 100, "11"), nota(a, "0.10", 100, "10")),
                List.of(cancelamento(b, 135), cancelamento(a, 573)), List.of()));

        assertThat(content.resultado()).isEqualTo(NfeSearchReport.Resultado.COMPLETA);
        assertThat(content.exitCode()).isZero();
        List<Map<String, Object>> notas = (List<Map<String, Object>>) content.body().get("notas");
        assertThat(notas).extracting(n -> n.get("numero")).containsExactly(1L, 2L, 3L);
        assertThat(notas).extracting(n -> n.get("situacao")).containsExactly("AUTORIZADA", "CANCELADA", "DENEGADA");
        Map<String, Object> totais = (Map<String, Object>) content.body().get("totais");
        // 0.1 + 0.2 + 0.3 exato em BigDecimal (em double daria 0.6000000000000001)
        assertThat(totais.get("valorTotal")).isEqualTo("0.60");
        assertThat(totais.get("canceladas")).isEqualTo(Map.of("quantidade", 1, "valor", "0.20"));
        assertThat(totais.get("autorizadas")).isEqualTo(Map.of("quantidade", 1, "valor", "0.10"));
        assertThat(content.body().get("porUf")).isEqualTo(Map.of("50", 2, "51", 1));
        assertThat(content.body().get("sefaz")).isEqualTo(Map.of("consultada", false, "motivo", NfeSearchReport.SEFAZ_PENDENTE));
    }

    @Test
    void eventosIncompletosOuDuplicadasViramAviso() {
        ChaveNfe a = chave("50", 1);
        var content = NfeSearchReport.of(inventario(true, false, List.of(nota(a, "1.00", 100, "10")), List.of(), List.of(a.valor())));
        assertThat(content.resultado()).isEqualTo(NfeSearchReport.Resultado.COMPLETA_COM_AVISOS);
        assertThat(content.exitCode()).isEqualTo(2);
        assertThat((List<?>) content.body().get("avisos")).hasSize(2);
    }

    @Test
    void notaSemProtocoloViraAviso() {
        var content = NfeSearchReport.of(inventario(true, true, List.of(nota(chave("52", 9), "1.00", null, "10")), List.of(), List.of()));
        assertThat(content.resultado()).isEqualTo(NfeSearchReport.Resultado.COMPLETA_COM_AVISOS);
    }

    @Test
    void inventarioIncompletoNuncaFechaComoCompleto() {
        var content = NfeSearchReport.of(inventario(false, true, List.of(nota(chave("50", 1), "1.00", 100, "10")), List.of(), List.of()));
        assertThat(content.resultado()).isEqualTo(NfeSearchReport.Resultado.INCOMPLETA);
        assertThat(content.exitCode()).isEqualTo(3);
        assertThat(content.body().get("resultado").toString()).contains("contou 4 NF-e e entregou 3");
    }
}
