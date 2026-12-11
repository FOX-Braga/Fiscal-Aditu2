package com.fiscalaudit.connectors.rfbcnpj;

import com.fiscalaudit.shared.Cnpj;
import com.fiscalaudit.shared.SituacaoCadastral;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Resultado da leitura dos arquivos ESTABELECIMENTOS para a carteira.
 *
 * <p>Regra de segurança: um CNPJ não encontrado, repetido ou lido de uma base com linhas
 * rejeitadas não é tratado como ativo. {@link #situacaoDe(Cnpj)} devolve
 * {@link SituacaoCadastral#DESCONHECIDA} sempre que a leitura não permite uma conclusão segura.
 *
 * @param situacoes estabelecimentos da carteira encontrados exatamente uma vez
 * @param naoEncontrados CNPJs da carteira ausentes dos arquivos lidos
 * @param repetidos CNPJs da carteira que apareceram mais de uma vez
 * @param linhasLidas total de linhas lidas
 * @param linhasRejeitadas linhas fora do layout (quantidade de colunas, aspas, tamanho ou CNPJ)
 */
public record ResultadoSituacoes(
        Map<Cnpj, SituacaoEstabelecimento> situacoes,
        Set<Cnpj> naoEncontrados,
        Set<Cnpj> repetidos,
        long linhasLidas,
        long linhasRejeitadas) {

    public ResultadoSituacoes {
        situacoes = Map.copyOf(Objects.requireNonNull(situacoes, "situacoes"));
        naoEncontrados = Set.copyOf(Objects.requireNonNull(naoEncontrados, "naoEncontrados"));
        repetidos = Set.copyOf(Objects.requireNonNull(repetidos, "repetidos"));
    }

    /**
     * A leitura só é completa quando houve linhas e nenhuma foi rejeitada. Uma base incompleta
     * pode ter perdido justamente a linha de uma empresa da carteira.
     */
    public boolean completo() {
        return linhasLidas > 0 && linhasRejeitadas == 0;
    }

    /** Registro do estabelecimento, se ele foi encontrado exatamente uma vez. */
    public Optional<SituacaoEstabelecimento> registroDe(Cnpj cnpj) {
        return Optional.ofNullable(situacoes.get(cnpj));
    }

    /**
     * Situação a ser usada pelo sistema. Devolve {@link SituacaoCadastral#DESCONHECIDA} quando a
     * leitura está incompleta ou o CNPJ não foi encontrado exatamente uma vez.
     */
    public SituacaoCadastral situacaoDe(Cnpj cnpj) {
        if (!completo()) {
            return SituacaoCadastral.DESCONHECIDA;
        }
        return registroDe(cnpj).map(SituacaoEstabelecimento::situacao).orElse(SituacaoCadastral.DESCONHECIDA);
    }
}
