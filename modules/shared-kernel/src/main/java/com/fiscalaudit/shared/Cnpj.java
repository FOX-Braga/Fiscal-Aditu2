package com.fiscalaudit.shared;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * CNPJ normalizado e validado, nos formatos numérico e alfanumérico.
 *
 * <p>Formato: 12 posições alfanuméricas ({@code 0-9}, {@code A-Z}) seguidas de 2 dígitos
 * verificadores numéricos. O cálculo dos dígitos usa o valor ASCII de cada caractere menos 48
 * (algoritmo módulo 11 com pesos 2 a 9), compatível com o CNPJ numérico tradicional.
 *
 * <p>A normalização remove apenas pontuação de máscara ({@code . / -}) e espaços. Zeros à esquerda
 * são preservados.
 */
public final class Cnpj {

    private static final Pattern NORMALIZED = Pattern.compile("^[0-9A-Z]{12}[0-9]{2}$");
    private static final Pattern MASK_CHARACTERS = Pattern.compile("[./\\-\\s]");
    private static final int[] FIRST_DIGIT_WEIGHTS = {5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
    private static final int[] SECOND_DIGIT_WEIGHTS = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};

    private final String value;

    private Cnpj(String value) {
        this.value = value;
    }

    public static Cnpj of(String raw) {
        if (raw == null) {
            throw new DomainValidationException("CNPJ obrigatório.");
        }
        String normalized = MASK_CHARACTERS.matcher(raw).replaceAll("").toUpperCase(Locale.ROOT);
        if (!NORMALIZED.matcher(normalized).matches()) {
            throw new DomainValidationException("CNPJ com formato inválido.");
        }
        if (normalized.chars().distinct().count() == 1) {
            throw new DomainValidationException("CNPJ inválido: caracteres repetidos.");
        }
        if (!hasValidCheckDigits(normalized)) {
            throw new DomainValidationException("CNPJ com dígitos verificadores inválidos.");
        }
        return new Cnpj(normalized);
    }

    public static boolean isValid(String raw) {
        try {
            of(raw);
            return true;
        } catch (DomainValidationException e) {
            return false;
        }
    }

    /** CNPJ sem máscara, 14 posições. */
    public String value() {
        return value;
    }

    /** Raiz (8 primeiras posições), que identifica a empresa independentemente do estabelecimento. */
    public String root() {
        return value.substring(0, 8);
    }

    public boolean sameRootAs(Cnpj other) {
        return other != null && root().equals(other.root());
    }

    /** CNPJ com máscara {@code XX.XXX.XXX/XXXX-XX}. */
    public String formatted() {
        return value.substring(0, 2) + "." + value.substring(2, 5) + "." + value.substring(5, 8)
                + "/" + value.substring(8, 12) + "-" + value.substring(12);
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof Cnpj other && value.equals(other.value);
    }

    @Override
    public int hashCode() {
        return value.hashCode();
    }

    @Override
    public String toString() {
        return value;
    }

    private static boolean hasValidCheckDigits(String normalized) {
        int first = checkDigit(normalized.substring(0, 12), FIRST_DIGIT_WEIGHTS);
        int second = checkDigit(normalized.substring(0, 12) + first, SECOND_DIGIT_WEIGHTS);
        return normalized.charAt(12) - '0' == first && normalized.charAt(13) - '0' == second;
    }

    private static int checkDigit(String base, int[] weights) {
        int sum = 0;
        for (int i = 0; i < weights.length; i++) {
            sum += (base.charAt(i) - '0') * weights[i];
        }
        int remainder = sum % 11;
        return remainder < 2 ? 0 : 11 - remainder;
    }
}
