package com.fiscalaudit.fiscaldocuments.domain;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Chave de acesso da NF-e (44 posições), identidade fiscal da nota.
 *
 * <p>Leiaute (MOC 7.0): cUF(2) AAMM(4) CNPJ/CPF do emitente(14) modelo(2) série(3) número(9) tpEmis(1) código(8) DV(1).
 * Pela NT Conjunta 2025.001 (CNPJ alfanumérico) as 12 primeiras posições do CNPJ podem ter letras maiúsculas; o
 * dígito verificador usa módulo 11 com pesos 2 a 9 da direita para a esquerda e o valor de cada caractere é o código
 * ASCII menos 48. Resto 0 ou 1 dá DV 0.
 */
public record ChaveNfe(String valor) {

    private static final Pattern FORMATO = Pattern.compile("^[0-9]{6}[0-9A-Z]{12}[0-9]{26}$");

    public ChaveNfe {
        Objects.requireNonNull(valor, "valor");
        if (!FORMATO.matcher(valor).matches()) {
            throw new InvalidFiscalXmlException("Chave de acesso da NF-e fora do formato de 44 posições.");
        }
        if (digitoVerificador(valor.substring(0, 43)) != valor.charAt(43) - '0') {
            throw new InvalidFiscalXmlException("Dígito verificador da chave de acesso da NF-e não confere.");
        }
    }

    public static ChaveNfe of(String valor) {
        return new ChaveNfe(valor == null ? null : valor.strip());
    }

    /** DV (0 a 9) das 43 primeiras posições da chave. */
    public static int digitoVerificador(String base43) {
        if (base43.length() != 43) {
            throw new IllegalArgumentException("A base do DV tem 43 posições.");
        }
        int soma = 0;
        int peso = 2;
        for (int i = base43.length() - 1; i >= 0; i--) {
            soma += (base43.charAt(i) - '0') * peso;
            peso = peso == 9 ? 2 : peso + 1;
        }
        int resto = soma % 11;
        return resto < 2 ? 0 : 11 - resto;
    }

    /** Código IBGE da UF do emitente (50 MS, 51 MT, 52 GO...). */
    public String uf() {
        return valor.substring(0, 2);
    }

    public String emitente() {
        return valor.substring(6, 20);
    }

    public String modelo() {
        return valor.substring(20, 22);
    }

    public int serie() {
        return Integer.parseInt(valor.substring(22, 25));
    }

    public long numero() {
        return Long.parseLong(valor.substring(25, 34));
    }

    /** Tipo de emissão: 1 normal; 6 SVC-AN; 7 SVC-RS; outros são contingências. */
    public char tipoEmissao() {
        return valor.charAt(34);
    }

    @Override
    public String toString() {
        return valor;
    }
}
