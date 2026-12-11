package com.fiscalaudit.shared;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Situação cadastral de uma inscrição no CNPJ, conforme os rótulos usados pela Receita Federal
 * (IN RFB 1863/2018): ativa, suspensa, inapta, baixada ou nula.
 *
 * <p>Duas entradas são aceitas: o <em>rótulo</em> ({@link #fromRotulo}) e o código do campo
 * "SITUAÇÃO CADASTRAL" do layout oficial dos dados abertos do CNPJ ({@link #fromCodigoRfb}),
 * conferido em {@code https://www.gov.br/receitafederal/dados/cnpj-metadados.pdf} em 11/12/2026:
 * 01 – NULA, 2 – ATIVA, 3 – SUSPENSA, 4 – INAPTA, 08 – BAIXADA.
 *
 * <p>Regra de segurança: um rótulo vazio ou desconhecido resulta em {@link #DESCONHECIDA}, que
 * nunca é tratada como ativa. A ausência de informação não pode liberar uma empresa.
 */
public enum SituacaoCadastral {

    ATIVA,
    SUSPENSA,
    INAPTA,
    /** Inscrição encerrada a pedido ou de ofício. */
    BAIXADA,
    /** Inscrição anulada (por exemplo, por irregularidade na sua origem). */
    NULA,
    /** Rótulo ausente ou não reconhecido. Exige verificação humana. */
    DESCONHECIDA;

    private static final Pattern DIACRITICS = Pattern.compile("\\p{M}+");
    private static final Pattern CODIGO = Pattern.compile("^[0-9]{1,2}$");

    /**
     * Classifica o código do layout oficial dos dados abertos do CNPJ. O documento grafa os
     * códigos com e sem zero à esquerda ("01", "2", "08"), por isso o valor é comparado como
     * número. Código vazio, não numérico ou fora da tabela resulta em {@link #DESCONHECIDA}.
     */
    public static SituacaoCadastral fromCodigoRfb(String codigo) {
        if (codigo == null) {
            return DESCONHECIDA;
        }
        String limpo = codigo.strip();
        if (!CODIGO.matcher(limpo).matches()) {
            return DESCONHECIDA;
        }
        return switch (Integer.parseInt(limpo)) {
            case 1 -> NULA;
            case 2 -> ATIVA;
            case 3 -> SUSPENSA;
            case 4 -> INAPTA;
            case 8 -> BAIXADA;
            default -> DESCONHECIDA;
        };
    }

    /**
     * Classifica o rótulo informado pela fonte, ignorando maiúsculas, acentos e espaços nas pontas.
     * Aceita a forma no singular feminino usada pela Receita Federal ("BAIXADA", "Ativa").
     */
    public static SituacaoCadastral fromRotulo(String rotulo) {
        if (rotulo == null) {
            return DESCONHECIDA;
        }
        String normalizado = DIACRITICS
                .matcher(Normalizer.normalize(rotulo.strip(), Normalizer.Form.NFD))
                .replaceAll("")
                .toUpperCase(Locale.ROOT);
        return switch (normalizado) {
            case "ATIVA" -> ATIVA;
            case "SUSPENSA" -> SUSPENSA;
            case "INAPTA" -> INAPTA;
            case "BAIXADA" -> BAIXADA;
            case "NULA" -> NULA;
            default -> DESCONHECIDA;
        };
    }

    public boolean ativa() {
        return this == ATIVA;
    }

    public boolean baixada() {
        return this == BAIXADA;
    }

    /** Inscrição que deixou de existir: baixada ou nula. */
    public boolean encerrada() {
        return this == BAIXADA || this == NULA;
    }

    /** Qualquer situação diferente de ativa, inclusive a desconhecida, pede atenção do escritório. */
    public boolean exigeAtencao() {
        return this != ATIVA;
    }
}
