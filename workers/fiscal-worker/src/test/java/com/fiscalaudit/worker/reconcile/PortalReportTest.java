package com.fiscalaudit.worker.reconcile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fiscalaudit.fiscaldocuments.domain.NfseDocument;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Dados fictícios. */
class PortalReportTest {

    private static NfseDocument nota(int seq, String numero, String vServ, Map<String, String> campos) {
        return new NfseDocument(String.format("%050d", seq), numero, "44555666000110", "11222333000181",
                OffsetDateTime.parse("2026-10-10T10:00:00-03:00"), LocalDate.of(2026, 10, 1), new BigDecimal(vServ),
                null, "100", "h", campos);
    }

    @Test
    @SuppressWarnings("unchecked")
    void somaOsCamposDoXmlSeparaIssRetidoEExcluiCanceladas() {
        List<NfseDocument> notas = List.of(
                nota(3, "10", "1000.10", Map.of("vServ", "1000.10", "vLiq", "1000.10", "vISSQN", "20.00",
                        "tpRetISSQN", "1", "vIBSUF", "0.10", "vCBS", "0.90")),
                nota(1, "2", "500.00", Map.of("vServ", "500.00", "vLiq", "470.00", "vISSQN", "10.00",
                        "tpRetISSQN", "2", "vTotalRet", "30.00", "vRetIRRF", "7.50", "vDescIncond", "1.00",
                        "vPis", "3.25", "vCofins", "15.00")),
                nota(2, "5", "999.99", Map.of("vServ", "999.99", "vLiq", "999.99", "vISSQN", "50.00",
                        "tpRetISSQN", "1")));

        Map<String, Object> out = PortalReport.of(notas, Set.of(String.format("%050d", 2)));
        Map<String, Object> resumo = (Map<String, Object>) out.get("resumo");
        Map<String, Object> totais = (Map<String, Object>) resumo.get("totais");
        Map<String, Object> retencoes = (Map<String, Object>) resumo.get("retencoes");
        Map<String, Object> impostos = (Map<String, Object>) resumo.get("impostos");
        List<Map<String, Object>> linhas = (List<Map<String, Object>>) out.get("linhas");

        assertThat(linhas).extracting(l -> l.get("vServ"))
                .containsExactly("500.00", "999.99", "1000.10");
        assertThat(linhas.get(1)).containsEntry("cancelada", true);
        assertThat(resumo).containsEntry("quantidade", 3).containsEntry("quantidadeValidas", 2)
                .containsEntry("quantidadeCanceladas", 1);
        assertThat(totais).containsEntry("vServ", "1500.10").containsEntry("vLiq", "1470.10")
                .containsEntry("vTotalRet", "30.00").containsEntry("descontos", "1.00");
        assertThat(retencoes).containsEntry("issqnRetido", "10.00").containsEntry("vRetIRRF", "7.50")
                .containsEntry("vRetCSLL", "0.00");
        assertThat(impostos).containsEntry("issqnNaoRetido", "20.00").containsEntry("pisCofins", "18.25")
                .containsEntry("vIBSUF", "0.10").containsEntry("vCBS", "0.90").containsEntry("totalIbsCbs", "1.00");
    }

    @Test
    @SuppressWarnings("unchecked")
    void semCamposUsaOValorDoServicoLidoEOrdenaNumeroInvalidoNoFim() {
        Map<String, Object> out = PortalReport.of(List.of(nota(1, "x", "12.30", Map.of()), nota(2, null, "1.00", Map.of())),
                Set.of());
        Map<String, Object> totais = (Map<String, Object>) ((Map<String, Object>) out.get("resumo")).get("totais");
        assertThat(totais).containsEntry("vServ", "13.30");
        assertThat((List<Map<String, Object>>) out.get("linhas")).extracting(l -> l.get("vServ")).containsExactly("12.30", "1.00");
    }

    @Test
    void valorIlegivelNaoViraZero() {
        assertThatThrownBy(() -> PortalReport.of(List.of(nota(1, "1", "1.00", Map.of("vISSQN", "1,00"))), Set.of()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("1,00");
    }
}
