package com.fiscalaudit.reconciliation.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fiscalaudit.reconciliation.domain.Discrepancy.Type;
import com.fiscalaudit.reconciliation.domain.ReconciliationResult.Status;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** Dados fictícios. A referência é o ADN e o destino é o SIEG. */
class ReconciliationEngineTest {

    private static InventoryItem item(int n) {
        return new InventoryItem(String.format("%050d", n), String.valueOf(n), "11222333000181", "44555666000110",
                LocalDate.of(2026, 10, 10), LocalDate.of(2026, 10, 1), new BigDecimal("100.00"),
                new BigDecimal("95.00"), false, "hash" + n);
    }

    private static List<InventoryItem> items(int from, int to) {
        return IntStream.rangeClosed(from, to).mapToObj(ReconciliationEngineTest::item).toList();
    }

    @Test
    void fontesIguaisSaoConclusivasSemPendencias() {
        ReconciliationResult result = ReconciliationEngine.compare(
                SourceInventory.completo("ADN", items(1, 5)), SourceInventory.completo("SIEG", items(1, 5)));

        assertThat(result.status()).isEqualTo(Status.CONCLUSIVA);
        assertThat(result.emComum()).isEqualTo(5);
        assertThat(result.diferencas()).isEmpty();
        assertThat(result.semPendencias()).isTrue();
    }

    @Test
    void cenarioDemonstrativoContaAusentesEExclusivos() {
        // 1.250 no ADN, 1.230 no SIEG, 1.225 em comum, 25 ausentes no SIEG, 5 só no SIEG.
        List<InventoryItem> adn = items(1, 1250);
        List<InventoryItem> sieg = new ArrayList<>(items(1, 1225));
        sieg.addAll(items(5001, 5005));

        ReconciliationResult result = ReconciliationEngine.compare(
                SourceInventory.completo("ADN", adn), SourceInventory.completo("SIEG", sieg));

        assertThat(result.totalReferencia()).isEqualTo(1250);
        assertThat(result.totalDestino()).isEqualTo(1230);
        assertThat(result.emComum()).isEqualTo(1225);
        assertThat(result.contar(Type.AUSENTE_NO_DESTINO)).isEqualTo(25);
        assertThat(result.contar(Type.EXCLUSIVO_DO_DESTINO)).isEqualTo(5);
        assertThat(result.alertas()).hasSize(30);
        assertThat(result.semPendencias()).isFalse();
    }

    @Test
    void quantidadesIguaisNaoProvamQueOsDocumentosSaoOsMesmos() {
        ReconciliationResult result = ReconciliationEngine.compare(
                SourceInventory.completo("ADN", items(1, 3)), SourceInventory.completo("SIEG", items(2, 4)));

        assertThat(result.totalReferencia()).isEqualTo(result.totalDestino());
        assertThat(result.contar(Type.AUSENTE_NO_DESTINO)).isEqualTo(1);
        assertThat(result.contar(Type.EXCLUSIVO_DO_DESTINO)).isEqualTo(1);
    }

    @Test
    void valorDivergenteUsaComparacaoDecimalSemEscala() {
        InventoryItem ref = item(1);
        InventoryItem sameValueOtherScale = new InventoryItem(ref.chaveAcesso(), ref.numero(), ref.prestador(),
                ref.tomador(), ref.dataEmissao(), ref.competencia(), new BigDecimal("100.0"), new BigDecimal("95"),
                false, ref.sha256());
        InventoryItem other = new InventoryItem(ref.chaveAcesso(), ref.numero(), ref.prestador(), ref.tomador(),
                ref.dataEmissao(), ref.competencia(), new BigDecimal("100.01"), null, false, ref.sha256());

        assertThat(ReconciliationEngine.compare(SourceInventory.completo("ADN", List.of(ref)),
                SourceInventory.completo("SIEG", List.of(sameValueOtherScale))).diferencas()).isEmpty();

        ReconciliationResult result = ReconciliationEngine.compare(SourceInventory.completo("ADN", List.of(ref)),
                SourceInventory.completo("SIEG", List.of(other)));
        assertThat(result.diferencas()).extracting(Discrepancy::campo).containsExactly("valorLiquido", "valorServico");
        assertThat(result.diferencas().get(1).valorReferencia()).isEqualTo("100.00");
        assertThat(result.diferencas().get(1).valorDestino()).isEqualTo("100.01");
        assertThat(result.diferencas().get(0).valorDestino()).isNull();
    }

    @Test
    void camposDeIdentificacaoDivergentes() {
        InventoryItem ref = item(1);
        InventoryItem dst = new InventoryItem(ref.chaveAcesso(), "999", ref.prestador(), null,
                LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 1), ref.valorServico(), ref.valorLiquido(),
                false, ref.sha256());

        ReconciliationResult result = ReconciliationEngine.compare(SourceInventory.completo("ADN", List.of(ref)),
                SourceInventory.completo("SIEG", List.of(dst)));

        assertThat(result.diferencas()).extracting(Discrepancy::campo)
                .containsExactlyInAnyOrder("numero", "tomador", "dataEmissao", "competencia");
        assertThat(result.diferencas()).allMatch(d -> d.tipo() == Type.CAMPO_DIVERGENTE);
    }

    @Test
    void fonteIncompletaNuncaProduzFechamentoValido() {
        ReconciliationResult result = ReconciliationEngine.compare(
                SourceInventory.completo("ADN", items(1, 3)),
                SourceInventory.incompleto("SIEG", "API indisponível na página 2", items(1, 3)));

        assertThat(result.status()).isEqualTo(Status.INCONCLUSIVA);
        assertThat(result.motivosInconclusiva()).containsExactly("SIEG: API indisponível na página 2");
        assertThat(result.diferencas()).isEmpty();
        assertThat(result.semPendencias()).isFalse();
    }

    @Test
    void ambasIncompletasListamOsDoisMotivos() {
        ReconciliationResult result = ReconciliationEngine.compare(
                SourceInventory.incompleto("ADN", "rejeição", List.of()),
                SourceInventory.incompleto("SIEG", "timeout", List.of()));

        assertThat(result.motivosInconclusiva()).hasSize(2);
    }

    @Test
    void canceladaNaReferencia() {
        InventoryItem cancelled = cancelled(item(1));
        ReconciliationResult present = ReconciliationEngine.compare(
                SourceInventory.completo("ADN", List.of(cancelled)), SourceInventory.completo("SIEG", List.of(item(1))));
        ReconciliationResult absent = ReconciliationEngine.compare(
                SourceInventory.completo("ADN", List.of(cancelled)), SourceInventory.completo("SIEG", List.of()));

        assertThat(present.diferencas()).extracting(Discrepancy::tipo).containsExactly(Type.CANCELADA_NA_REFERENCIA);
        assertThat(present.alertas()).isEmpty();
        assertThat(absent.diferencas()).extracting(Discrepancy::tipo).containsExactly(Type.AUSENTE_NO_DESTINO_CANCELADA);
        assertThat(absent.semPendencias()).isTrue();
    }

    @Test
    void canceladaSoNoDestinoEhAlerta() {
        ReconciliationResult result = ReconciliationEngine.compare(
                SourceInventory.completo("ADN", List.of(item(1))),
                SourceInventory.completo("SIEG", List.of(cancelled(item(1)))));

        assertThat(result.alertas()).extracting(Discrepancy::campo).containsExactly("situacao");
    }

    @Test
    void xmlDiferenteComCamposIguaisEhInformativo() {
        InventoryItem ref = item(1);
        InventoryItem dst = new InventoryItem(ref.chaveAcesso(), ref.numero(), ref.prestador(), ref.tomador(),
                ref.dataEmissao(), ref.competencia(), ref.valorServico(), ref.valorLiquido(), false, "outro");

        ReconciliationResult result = ReconciliationEngine.compare(SourceInventory.completo("ADN", List.of(ref)),
                SourceInventory.completo("SIEG", List.of(dst)));

        assertThat(result.diferencas()).extracting(Discrepancy::tipo).containsExactly(Type.XML_DIFERENTE);
        assertThat(result.semPendencias()).isTrue();
    }

    @Test
    void chaveRepetidaNaMesmaFonteEhApontadaUmaVez() {
        List<InventoryItem> sieg = new ArrayList<>(items(1, 2));
        sieg.add(item(2));

        ReconciliationResult result = ReconciliationEngine.compare(
                SourceInventory.completo("ADN", items(1, 2)), SourceInventory.completo("SIEG", sieg));

        assertThat(result.contar(Type.DUPLICADO_NA_FONTE)).isEqualTo(1);
        assertThat(result.totalDestino()).isEqualTo(2);
        assertThat(result.emComum()).isEqualTo(2);
    }

    @Test
    void ordemDosDocumentosNaoAlteraOResultado() {
        List<InventoryItem> adn = new ArrayList<>(items(1, 200));
        List<InventoryItem> sieg = new ArrayList<>(items(20, 230));
        ReconciliationResult expected = ReconciliationEngine.compare(
                SourceInventory.completo("ADN", adn), SourceInventory.completo("SIEG", sieg));
        Random random = new Random(42);

        for (int i = 0; i < 20; i++) {
            Collections.shuffle(adn, random);
            Collections.shuffle(sieg, random);
            assertThat(ReconciliationEngine.compare(SourceInventory.completo("ADN", adn),
                    SourceInventory.completo("SIEG", sieg))).isEqualTo(expected);
        }
    }

    @Test
    void repetirAComparacaoNaoCriaDuplicidades() {
        SourceInventory adn = SourceInventory.completo("ADN", items(1, 10));
        SourceInventory sieg = SourceInventory.completo("SIEG", items(1, 8));

        assertThat(ReconciliationEngine.compare(adn, sieg)).isEqualTo(ReconciliationEngine.compare(adn, sieg));
        assertThat(ReconciliationEngine.compare(adn, sieg).contar(Type.AUSENTE_NO_DESTINO)).isEqualTo(2);
    }

    @Test
    void validacoesDeEntrada() {
        assertThatThrownBy(() -> SourceInventory.incompleto("SIEG", " ", List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new InventoryItem(" ", null, null, null, null, null, null, null, false, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(Type.AUSENTE_NO_DESTINO.descricao()).isNotBlank();
    }

    private static InventoryItem cancelled(InventoryItem i) {
        return new InventoryItem(i.chaveAcesso(), i.numero(), i.prestador(), i.tomador(), i.dataEmissao(),
                i.competencia(), i.valorServico(), i.valorLiquido(), true, i.sha256());
    }
}
