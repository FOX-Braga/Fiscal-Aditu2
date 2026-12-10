package com.fiscalaudit.fiscaldocuments.domain;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Locale;
import java.util.Objects;

/**
 * Quais NFS-e de uma empresa entram na auditoria de um mês.
 *
 * <p>{@link Papel#EMITIDAS}: a empresa é a prestadora. {@link Papel#RECEBIDAS}: a empresa é a tomadora.
 * {@link Base#COMPETENCIA} usa {@code dCompet} (como o relatório do Portal Nacional); {@link Base#EMISSAO} usa
 * {@code dhEmi} no fuso do escritório. Sem {@code dCompet} no XML, a competência cai para a data de emissão.
 */
public record NfseScope(Papel papel, Base base) {

    public enum Papel { EMITIDAS, RECEBIDAS }

    public enum Base { COMPETENCIA, EMISSAO }

    /** Escopo histórico do sistema: emitidas pela data de emissão. */
    public static final NfseScope EMITIDAS_POR_EMISSAO = new NfseScope(Papel.EMITIDAS, Base.EMISSAO);

    public NfseScope {
        Objects.requireNonNull(papel, "papel");
        Objects.requireNonNull(base, "base");
    }

    public static NfseScope of(String papel, String base) {
        return new NfseScope(Papel.valueOf(papel.trim().toUpperCase(Locale.ROOT)),
                Base.valueOf(base.trim().toUpperCase(Locale.ROOT)));
    }

    /** O documento é da empresa no papel escolhido? */
    public boolean doPapel(String empresa, String prestador, String tomador) {
        return papel == Papel.EMITIDAS ? empresa.equals(prestador) : empresa.equals(tomador);
    }

    /** A nota pertence ao mês segundo a base escolhida? */
    public boolean noMes(YearMonth mes, LocalDate competencia, LocalDate emissao) {
        LocalDate data = base == Base.COMPETENCIA && competencia != null ? competencia : emissao;
        return data != null && YearMonth.from(data).equals(mes);
    }

    public boolean pertence(NfseDocument nota, String empresa, YearMonth mes, ZoneId zona) {
        return doPapel(empresa, nota.prestador(), nota.tomador())
                && noMes(mes, nota.competencia(), nota.dataEmissao().atZoneSameInstant(zona).toLocalDate());
    }

    public boolean pertence(MunicipalNfse nota, String empresa, YearMonth mes) {
        return doPapel(empresa, nota.prestador(), nota.tomador()) && noMes(mes, nota.competencia(), nota.dataEmissao());
    }

    /**
     * Janela de emissão a pedir a uma fonte que só filtra por data de emissão (SIEG). Por competência, inclui o mês
     * seguinte, porque a nota pode ser emitida depois do mês do serviço; o que vier fora do mês é descartado na leitura.
     */
    public LocalDate[] janelaDeEmissao(YearMonth mes, LocalDate hoje) {
        LocalDate inicio = mes.atDay(1);
        LocalDate fim = base == Base.EMISSAO ? mes.atEndOfMonth() : mes.plusMonths(1).atEndOfMonth();
        if (fim.isAfter(hoje) && !hoje.isBefore(inicio)) fim = hoje;
        return new LocalDate[] {inicio, fim};
    }

    public String descricao() {
        return (papel == Papel.EMITIDAS ? "emitidas" : "recebidas") + " por "
                + (base == Base.COMPETENCIA ? "competência" : "data de emissão");
    }
}
