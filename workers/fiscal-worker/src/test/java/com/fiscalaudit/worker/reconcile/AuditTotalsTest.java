package com.fiscalaudit.worker.reconcile;

import static org.assertj.core.api.Assertions.assertThat;

import com.fiscalaudit.connectors.adn.AdnInventory;
import com.fiscalaudit.connectors.sieg.SiegInventory;
import com.fiscalaudit.fiscaldocuments.domain.MunicipalNfse;
import com.fiscalaudit.fiscaldocuments.domain.NfseDocument;
import com.fiscalaudit.fiscaldocuments.xml.NfseNacionalParser;
import com.fiscalaudit.shared.Cnpj;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Dados fictícios. */
class AuditTotalsTest {

    private static final Cnpj EMPRESA = Cnpj.of("11222333000181");
    private static final ZoneId SP = ZoneId.of("America/Sao_Paulo");

    private static NfseDocument nota(int n, String servico, String liquido) {
        return new NfseDocument(String.format("%050d", n), String.valueOf(n), EMPRESA.value(), "12345678909",
                OffsetDateTime.parse("2026-10-1" + (n % 10) + "T10:00:00-03:00"), LocalDate.of(2026, 10, 1),
                new BigDecimal(servico), liquido == null ? null : new BigDecimal(liquido), "100", "h" + n);
    }

    private static MunicipalNfse municipal(String numero, int dia, String valor, String tomador) {
        return new MunicipalNfse(numero, "CV", EMPRESA.value(), tomador, LocalDate.of(2026, 10, dia),
                new BigDecimal(valor), new BigDecimal(valor), true, false, "m" + numero);
    }

    @Test
    void somaValoresPorFonteSeparandoCanceladas() {
        var notas = List.of(nota(1, "100.10", "90.00"), nota(2, "0.20", null), nota(3, "1000", "1000"));
        var totais = AuditTotals.national(notas, Set.of(String.format("%050d", 3)));
        assertThat(totais).containsEntry("quantidade", 3).containsEntry("valorServico", "1100.30")
                .containsEntry("valorLiquido", "1090.00").containsEntry("quantidadeValidas", 2)
                .containsEntry("valorServicoValidas", "100.30").containsEntry("valorLiquidoValidas", "90.00")
                .containsEntry("quantidadeCanceladas", 1).containsEntry("valorServicoCanceladas", "1000.00");
        assertThat(AuditTotals.sum(List.of())).isEqualTo("0.00");
        assertThat(AuditTotals.sum(List.of(new BigDecimal("0.125")))).isEqualTo("0.125");
    }

    @Test
    void totaisDoRelatorioIncluemSiegEEspelhos() {
        var notas = List.of(nota(1, "10.00", "10.00"), nota(2, "20.00", "20.00"));
        var adn = new AdnInventory(true, null, notas, Set.of(), 1, 2, 9, List.of(), "Procuracao");
        var sieg = new SiegInventory(true, null, List.of(notas.get(0)), 3, 3, 1, List.of(), List.of(),
                List.of(municipal("2908", 11, "10.00", "12345678909"), municipal("2909", 12, "20.00", "12345678909")));
        var outcome = new MonthlyReconciliation((c, m, z) -> adn, new MonthlyReconciliation.SiegSource() {
            @Override
            public SiegInventory read(Cnpj c, YearMonth m, ZoneId z) {
                return sieg;
            }

            @Override
            public List<byte[]> byKey(String chave) {
                return List.of();
            }
        }, new NfseNacionalParser(), 20).run(EMPRESA, YearMonth.of(2026, 10), SP);

        Map<String, Object> totais = AuditTotals.of(outcome);
        assertThat(totais.get("ambienteNacional")).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
                .containsEntry("valorServico", "30.00");
        assertThat(totais.get("sieg")).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
                .containsEntry("valorServico", "10.00").containsEntry("quantidade", 1);
        assertThat(totais.get("espelhosMunicipais")).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
                .containsEntry("quantidade", 2).containsEntry("valorServico", "30.00");
        assertThat(outcome.municipaisSemPar()).isEmpty();
        assertThat(outcome.espelhos()).hasSize(2);
    }

    @Test
    void espelhoSemNotaNacionalViraAviso() {
        var nacionais = List.of(nota(1, "10.00", "10.00"));
        Map<String, MunicipalNfse> pares = new HashMap<>();
        var semPar = MonthlyReconciliation.pairMunicipal(nacionais, List.of(
                municipal("1", 11, "10.00", "12345678909"),
                municipal("2", 11, "10.00", "12345678909"),
                municipal("3", 11, "99.00", null),
                municipal("4", 12, "10.00", null)), SP, pares);
        assertThat(pares).hasSize(1);
        assertThat(semPar).extracting(MunicipalNfse::numero).containsExactly("2", "3", "4");
    }
}
