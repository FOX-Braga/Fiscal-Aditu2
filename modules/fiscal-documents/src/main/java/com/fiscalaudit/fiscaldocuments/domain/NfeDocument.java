package com.fiscalaudit.fiscaldocuments.domain;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Objects;

/**
 * NF-e modelo 55 lida do XML original ({@code nfeProc} ou {@code NFe}). Valores em BigDecimal, sem arredondamento.
 *
 * @param tipoOperacao      {@code ide/tpNF}: 0 entrada, 1 saída
 * @param emitente          CNPJ ou CPF do emitente
 * @param destinatario      CNPJ, CPF ou idEstrangeiro do destinatário; nulo quando a nota não tem destinatário
 * @param statusProtocolo   {@code protNFe/infProt/cStat}; nulo quando o XML não traz o protocolo de autorização
 * @param sha256            hash do XML exatamente como recebido
 */
public record NfeDocument(
        ChaveNfe chave,
        int serie,
        long numero,
        OffsetDateTime dataEmissao,
        int tipoOperacao,
        String naturezaOperacao,
        String emitente,
        String emitenteNome,
        String emitenteUf,
        String destinatario,
        String destinatarioNome,
        String destinatarioUf,
        BigDecimal valorTotal,
        Integer statusProtocolo,
        String motivoProtocolo,
        String protocolo,
        OffsetDateTime dataAutorizacao,
        String sha256) {

    public NfeDocument {
        Objects.requireNonNull(chave, "chave");
        Objects.requireNonNull(dataEmissao, "dataEmissao");
        Objects.requireNonNull(emitente, "emitente");
        Objects.requireNonNull(valorTotal, "valorTotal");
        Objects.requireNonNull(sha256, "sha256");
    }

    /** Situação pelo protocolo de autorização (sem considerar eventos de cancelamento). */
    public Situacao situacaoDoProtocolo() {
        if (statusProtocolo == null) {
            return Situacao.SEM_PROTOCOLO;
        }
        return switch (statusProtocolo) {
            case 100, 150 -> Situacao.AUTORIZADA;
            case 110, 205, 301, 302, 303 -> Situacao.DENEGADA;
            default -> Situacao.OUTRA;
        };
    }

    public enum Situacao { AUTORIZADA, CANCELADA, DENEGADA, SEM_PROTOCOLO, OUTRA }
}
