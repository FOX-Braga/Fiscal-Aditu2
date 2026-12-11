package com.fiscalaudit.connectors.rfbcnpj;

import com.fiscalaudit.shared.Cnpj;
import com.fiscalaudit.shared.DomainValidationException;
import com.fiscalaudit.shared.SituacaoCadastral;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Lê arquivos ESTABELECIMENTOS dos dados abertos do CNPJ e retém a situação cadastral apenas das
 * empresas da carteira.
 *
 * <p>Layout conforme o dicionário oficial ({@code https://www.gov.br/receitafederal/dados/cnpj-metadados.pdf},
 * lido em 11/12/2026): 30 campos separados por ponto e vírgula; CNPJ básico, ordem e DV nas três
 * primeiras posições; situação cadastral, data e motivo na 6ª, 7ª e 8ª. O dicionário não define
 * aspas nem codificação: campos com ou sem aspas duplas são aceitos e a codificação é escolhida
 * pelo chamador ao montar o {@link Reader}.
 *
 * <p>A base nacional é lida em fluxo, linha a linha. Linhas de outras empresas são apenas
 * conferidas quanto ao número de campos e descartadas. Uma linha fora do layout é contada como
 * rejeitada e torna a leitura incompleta.
 *
 * <p>Uso: chame {@link #ler(Reader)} uma vez para cada arquivo da mesma competência e, ao fim,
 * {@link #resultado()}. A instância não é segura para uso concorrente.
 */
public final class EstabelecimentosScanner {

    static final int COLUNAS = 30;
    /** Limite defensivo de caracteres por linha. Linhas maiores são descartadas e rejeitadas. */
    static final int MAX_CARACTERES_LINHA = 16_384;

    private static final int COL_CNPJ_BASICO = 0;
    private static final int COL_CNPJ_ORDEM = 1;
    private static final int COL_CNPJ_DV = 2;
    private static final int COL_SITUACAO = 5;
    private static final int COL_DATA_SITUACAO = 6;
    private static final int COL_MOTIVO_SITUACAO = 7;
    private static final char SEPARADOR = ';';
    private static final char ASPAS = '"';
    private static final char BOM = '﻿';

    private final Set<Cnpj> carteira;
    private final Set<String> raizes;
    private final Map<Cnpj, SituacaoEstabelecimento> encontrados = new HashMap<>();
    private final Set<Cnpj> repetidos = new HashSet<>();
    private final List<String> campos = new ArrayList<>(COLUNAS);
    private long linhasLidas;
    private long linhasRejeitadas;

    public EstabelecimentosScanner(Collection<Cnpj> carteira) {
        Objects.requireNonNull(carteira, "carteira");
        if (carteira.isEmpty()) {
            throw new DomainValidationException("Carteira vazia: nenhum CNPJ para consultar.");
        }
        this.carteira = Set.copyOf(carteira);
        Set<String> r = new HashSet<>();
        for (Cnpj cnpj : this.carteira) {
            r.add(cnpj.root());
        }
        this.raizes = Set.copyOf(r);
    }

    /** Lê um arquivo inteiro. Não fecha o {@code reader}. */
    public void ler(Reader reader) throws IOException {
        Objects.requireNonNull(reader, "reader");
        StringBuilder linha = new StringBuilder(512);
        boolean primeira = true;
        boolean longaDemais = false;
        int c;
        while ((c = reader.read()) != -1) {
            if (c == '\n') {
                primeira = encerrarLinha(linha, primeira, longaDemais);
                longaDemais = false;
            } else if (!longaDemais) {
                if (linha.length() >= MAX_CARACTERES_LINHA) {
                    longaDemais = true;
                    linha.setLength(0);
                } else {
                    linha.append((char) c);
                }
            }
        }
        if (linha.length() > 0 || longaDemais) {
            encerrarLinha(linha, primeira, longaDemais);
        }
    }

    public ResultadoSituacoes resultado() {
        Set<Cnpj> naoEncontrados = new HashSet<>(carteira);
        naoEncontrados.removeAll(encontrados.keySet());
        naoEncontrados.removeAll(repetidos);
        return new ResultadoSituacoes(encontrados, naoEncontrados, repetidos, linhasLidas, linhasRejeitadas);
    }

    private boolean encerrarLinha(StringBuilder linha, boolean primeira, boolean longaDemais) {
        int fim = linha.length();
        if (fim > 0 && linha.charAt(fim - 1) == '\r') {
            fim--;
        }
        int inicio = primeira && fim > 0 && linha.charAt(0) == BOM ? 1 : 0;
        linhasLidas++;
        if (longaDemais) {
            linhasRejeitadas++;
        } else {
            processar(linha.substring(inicio, fim));
        }
        linha.setLength(0);
        return false;
    }

    private void processar(String linha) {
        campos.clear();
        if (separar(linha, campos, 1) != COLUNAS) {
            linhasRejeitadas++;
            return;
        }
        if (!raizes.contains(campos.get(COL_CNPJ_BASICO).strip().toUpperCase(Locale.ROOT))) {
            return;
        }
        campos.clear();
        separar(linha, campos, COLUNAS);
        Cnpj cnpj = montarCnpj(campos.get(COL_CNPJ_BASICO), campos.get(COL_CNPJ_ORDEM), campos.get(COL_CNPJ_DV));
        if (cnpj == null) {
            linhasRejeitadas++;
            return;
        }
        if (!carteira.contains(cnpj)) {
            return;
        }
        if (repetidos.contains(cnpj) || encontrados.remove(cnpj) != null) {
            repetidos.add(cnpj);
            return;
        }
        String codigo = campos.get(COL_SITUACAO).strip();
        encontrados.put(cnpj, new SituacaoEstabelecimento(
                cnpj,
                SituacaoCadastral.fromCodigoRfb(codigo),
                codigo,
                campos.get(COL_DATA_SITUACAO).strip(),
                campos.get(COL_MOTIVO_SITUACAO).strip()));
    }

    private static Cnpj montarCnpj(String basico, String ordem, String dv) {
        String b = basico.strip();
        String o = ordem.strip();
        String d = dv.strip();
        if (b.length() != 8 || o.length() != 4 || d.length() != 2) {
            return null;
        }
        try {
            return Cnpj.of(b + o + d);
        } catch (DomainValidationException e) {
            return null;
        }
    }

    /**
     * Separa a linha em campos, aceitando campos entre aspas duplas (com {@code ""} como aspas
     * literais). Guarda em {@code destino} somente os {@code coletar} primeiros campos e devolve o
     * total de campos, ou {@code -1} quando as aspas estão malformadas.
     */
    static int separar(String linha, List<String> destino, int coletar) {
        int total = 0;
        int i = 0;
        int n = linha.length();
        while (true) {
            boolean guardar = total < coletar;
            StringBuilder valor = guardar ? new StringBuilder() : null;
            if (i < n && linha.charAt(i) == ASPAS) {
                i++;
                boolean fechado = false;
                while (i < n) {
                    char ch = linha.charAt(i);
                    if (ch == ASPAS) {
                        if (i + 1 < n && linha.charAt(i + 1) == ASPAS) {
                            if (guardar) {
                                valor.append(ASPAS);
                            }
                            i += 2;
                        } else {
                            i++;
                            fechado = true;
                            break;
                        }
                    } else {
                        if (guardar) {
                            valor.append(ch);
                        }
                        i++;
                    }
                }
                if (!fechado || (i < n && linha.charAt(i) != SEPARADOR)) {
                    return -1;
                }
            } else {
                int fim = i;
                while (fim < n && linha.charAt(fim) != SEPARADOR) {
                    if (linha.charAt(fim) == ASPAS) {
                        return -1;
                    }
                    fim++;
                }
                if (guardar) {
                    valor.append(linha, i, fim);
                }
                i = fim;
            }
            total++;
            if (guardar) {
                destino.add(valor.toString());
            }
            if (i >= n) {
                return total;
            }
            i++; // separador
        }
    }
}
