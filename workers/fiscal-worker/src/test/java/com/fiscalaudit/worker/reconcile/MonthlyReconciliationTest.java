package com.fiscalaudit.worker.reconcile;

import static org.assertj.core.api.Assertions.assertThat;

import com.fiscalaudit.connectors.adn.AdnInventory;
import com.fiscalaudit.connectors.sieg.SiegException;
import com.fiscalaudit.connectors.sieg.SiegInventory;
import com.fiscalaudit.fiscaldocuments.domain.NfseDocument;
import com.fiscalaudit.fiscaldocuments.xml.NfseNacionalParser;
import com.fiscalaudit.reconciliation.domain.ReconciliationResult.Status;
import com.fiscalaudit.shared.Cnpj;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Fontes simuladas com dados fictícios. */
class MonthlyReconciliationTest {

    private static final Cnpj EMPRESA = Cnpj.of("11222333000181");
    private static final YearMonth OUTUBRO = YearMonth.of(2026, 10);
    private static final ZoneId SP = ZoneId.of("America/Sao_Paulo");

    private static NfseDocument nota(int n, String valor) {
        return new NfseDocument(String.format("%050d", n), String.valueOf(n), EMPRESA.value(), null,
                OffsetDateTime.parse("2026-10-1" + (n % 10) + "T10:00:00-03:00"), LocalDate.of(2026, 10, 1),
                new BigDecimal(valor), null, "100", "h" + n);
    }

    private static byte[] xml(int n) {
        return ("""
                <NFSe xmlns="http://www.sped.fazenda.gov.br/nfse"><infNFSe Id="NFS%050d"><nNFSe>%d</nNFSe>\
                <DPS><infDPS><dhEmi>2026-10-10T10:00:00-03:00</dhEmi><prest><CNPJ>11222333000181</CNPJ></prest>\
                <valores><vServPrest><vServ>1.00</vServ></vServPrest></valores></infDPS></DPS></infNFSe></NFSe>""")
                .formatted(n, n).getBytes(StandardCharsets.UTF_8);
    }

    private static AdnInventory adn(List<NfseDocument> notas, Set<String> canceladas) {
        return new AdnInventory(true, null, notas, canceladas, 3, notas.size(), 99, List.of(), "Procuracao");
    }

    private static SiegInventory sieg(List<NfseDocument> notas) {
        return new SiegInventory(true, null, notas, notas.size(), notas.size(), 1, List.of(), List.of());
    }

    private static MonthlyReconciliation.SiegSource siegSource(SiegInventory inventory, Map<String, Object> porChave) {
        return new MonthlyReconciliation.SiegSource() {
            @Override
            public SiegInventory read(Cnpj c, YearMonth m, ZoneId z) {
                return inventory;
            }

            @Override
            public List<byte[]> byKey(String chave) {
                Object r = porChave.get(chave);
                if (r instanceof RuntimeException e) {
                    throw e;
                }
                return r == null ? List.of() : List.of((byte[]) r);
            }
        };
    }

    @Test
    void tudoCertoGeraMensagemOk() {
        List<NfseDocument> notas = List.of(nota(1, "10.00"), nota(2, "20.00"));
        var outcome = new MonthlyReconciliation((c, m, z) -> adn(notas, Set.of()), siegSource(sieg(notas), Map.of()),
                new NfseNacionalParser(), 20).run(EMPRESA, OUTUBRO, SP);

        assertThat(outcome.resultado().semPendencias()).isTrue();
        assertThat(outcome.avisos()).containsExactly(
                "OK: as 2 NFS-e emitidas em outubro/2026 no Ambiente Nacional estão no SIEG, com os mesmos dados.");
    }

    @Test
    void notaFaltandoNoSiegGeraAvisoComConfirmacaoPorChave() {
        List<NfseDocument> adnNotas = List.of(nota(1, "10.00"), nota(2, "20.00"), nota(3, "30.00"), nota(4, "40.00"));
        var outcome = new MonthlyReconciliation((c, m, z) -> adn(adnNotas, Set.of()),
                siegSource(sieg(List.of(nota(1, "10.00"))), Map.of(
                        String.format("%050d", 3), xml(3),
                        String.format("%050d", 4), new SiegException("baixar-xml respondeu HTTP 400.", 400))),
                new NfseNacionalParser(), 20).run(EMPRESA, OUTUBRO, SP);

        assertThat(outcome.resultado().status()).isEqualTo(Status.CONCLUSIVA);
        assertThat(outcome.avisos()).hasSize(3);
        assertThat(outcome.avisos().get(0))
                .startsWith("AVISO: NFS-e nº 2 (chave " + String.format("%050d", 2) + "), emitida em 12/10/2026")
                .contains("R$").contains("NÃO está no SIEG").endsWith("Ausência confirmada na consulta por chave.");
        assertThat(outcome.avisos().get(1)).contains("o filtro por data de emissão do SIEG não a incluiu");
        assertThat(outcome.avisos().get(2)).contains("não pôde confirmar").contains("HTTP 400");
        assertThat(outcome.confirmacoes()).hasSize(3);
    }

    @Test
    void divergenciasExclusivasECanceladas() {
        String c3 = String.format("%050d", 3);
        var outcome = new MonthlyReconciliation(
                (c, m, z) -> adn(List.of(nota(1, "10.00"), nota(3, "30.00"), nota(4, "40.00")), Set.of(c3, String.format("%050d", 4))),
                siegSource(sieg(List.of(nota(1, "11.00"), nota(3, "30.00"), nota(5, "50.00"), nota(5, "50.00"))), Map.of()),
                new NfseNacionalParser(), 20).run(EMPRESA, OUTUBRO, SP);

        assertThat(outcome.avisos()).anyMatch(a -> a.contains("valorServico divergente: Ambiente Nacional = 10.00, SIEG = 11.00"));
        assertThat(outcome.avisos()).anyMatch(a -> a.startsWith("INFO:") && a.contains("cancelada no Ambiente Nacional; confirme"));
        assertThat(outcome.avisos()).anyMatch(a -> a.startsWith("INFO:") && a.contains("foi cancelada no Ambiente Nacional e não está no SIEG"));
        assertThat(outcome.avisos()).anyMatch(a -> a.contains("está no SIEG e não foi localizada") && a.contains("nada será excluído"));
        assertThat(outcome.avisos()).anyMatch(a -> a.contains("aparece mais de uma vez em SIEG"));
        assertThat(outcome.confirmacoes()).isEmpty();
    }

    @Test
    void tabelaNotaANotaClassificaCadaNota() {
        String c4 = String.format("%050d", 4);
        var outcome = new MonthlyReconciliation(
                (c, m, z) -> adn(List.of(nota(1, "10.00"), nota(2, "20.00"), nota(3, "30.00"), nota(4, "40.00")), Set.of(c4)),
                siegSource(sieg(List.of(nota(1, "10.00"), nota(3, "31.00"), nota(5, "50.00"))), Map.of()),
                new NfseNacionalParser(), 20).run(EMPRESA, OUTUBRO, SP);

        var rows = AuditNotes.rows(outcome, SP);

        assertThat(rows).extracting(AuditNotes.Row::numero, AuditNotes.Row::situacao).containsExactly(
                org.assertj.core.groups.Tuple.tuple("1", AuditNotes.CONFERE),
                org.assertj.core.groups.Tuple.tuple("2", AuditNotes.FALTA_NO_SIEG),
                org.assertj.core.groups.Tuple.tuple("3", AuditNotes.DIVERGENTE),
                org.assertj.core.groups.Tuple.tuple("4", AuditNotes.CANCELADA_FORA_DO_SIEG),
                org.assertj.core.groups.Tuple.tuple("5", AuditNotes.SO_NO_SIEG));
        assertThat(rows.get(2).detalhes()).containsExactly("valorServico: Ambiente Nacional 30.00, SIEG 31.00");
        assertThat(rows.get(1).confirmacaoPorChave()).isEqualTo("AUSENTE_CONFIRMADA");
    }

    @Test
    void fonteIncompletaTornaResultadoInconclusivo() {
        var outcome = new MonthlyReconciliation(
                (c, m, z) -> new AdnInventory(false, "ADN respondeu HTTP 400 REJEICAO no NSU 0 sem código de erro",
                        List.of(), Set.of(), 1, 0, 0, List.of(), null),
                siegSource(sieg(List.of(nota(1, "10.00"))), Map.of()), new NfseNacionalParser(), 20)
                .run(EMPRESA, OUTUBRO, SP);

        assertThat(outcome.resultado().status()).isEqualTo(Status.INCONCLUSIVA);
        assertThat(outcome.avisos().get(0)).startsWith("AVISO: conciliação de outubro/2026 INCONCLUSIVA. ADN: ADN respondeu");
        assertThat(outcome.avisos()).noneMatch(a -> a.startsWith("OK"));
    }

    @Test
    void limitaConsultasDeConfirmacao() {
        List<NfseDocument> adnNotas = List.of(nota(1, "1.00"), nota(2, "1.00"), nota(3, "1.00"));
        var outcome = new MonthlyReconciliation((c, m, z) -> adn(adnNotas, Set.of()),
                siegSource(new SiegInventory(false, "contagem indisponível: x", List.of(), -1, 0, 0, List.of(), List.of()),
                        Map.of()), new NfseNacionalParser(), 1).run(EMPRESA, OUTUBRO, SP);

        assertThat(outcome.confirmacoes()).hasSize(1);
    }
}
