package com.fiscalaudit.shared;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.regex.Pattern;

/**
 * Valor monetário em reais, com exatamente duas casas decimais.
 *
 * <p>Regras:
 * <ul>
 *   <li>Somente {@link BigDecimal}; nunca {@code float} ou {@code double}.</li>
 *   <li>Nenhum arredondamento silencioso: um valor com mais de duas casas decimais significativas é
 *       rejeitado, para que diferenças fiscais não sejam ocultadas.</li>
 *   <li>Igualdade numérica: {@code 10.0} e {@code 10.00} são o mesmo valor.</li>
 * </ul>
 */
public final class Money implements Comparable<Money> {

    public static final int SCALE = 2;

    private static final Pattern PLAIN_DECIMAL = Pattern.compile("^-?\\d{1,15}(\\.\\d{1,2})?$");
    private static final Money ZERO = new Money(BigDecimal.ZERO.setScale(SCALE));

    private final BigDecimal amount;

    private Money(BigDecimal amount) {
        this.amount = amount;
    }

    public static Money of(BigDecimal amount) {
        if (amount == null) {
            throw new DomainValidationException("Valor monetário obrigatório.");
        }
        try {
            return new Money(amount.setScale(SCALE, RoundingMode.UNNECESSARY));
        } catch (ArithmeticException e) {
            throw new DomainValidationException(
                    "Valor monetário com mais de " + SCALE + " casas decimais significativas.", e);
        }
    }

    /**
     * Interpreta um decimal simples com ponto como separador ({@code 1234.56}).
     * Formatos regionais (ex.: {@code 1.234,56}) devem ser convertidos pelo parser de origem,
     * que conhece o layout do arquivo.
     */
    public static Money parse(String text) {
        if (text == null || !PLAIN_DECIMAL.matcher(text.strip()).matches()) {
            throw new DomainValidationException(
                    "Valor monetário em formato inválido; esperado decimal com ponto e até 2 casas.");
        }
        return of(new BigDecimal(text.strip()));
    }

    public static Money zero() {
        return ZERO;
    }

    public Money plus(Money other) {
        return new Money(amount.add(require(other).amount));
    }

    public Money minus(Money other) {
        return new Money(amount.subtract(require(other).amount));
    }

    public boolean isZero() {
        return amount.signum() == 0;
    }

    public boolean isNegative() {
        return amount.signum() < 0;
    }

    public BigDecimal amount() {
        return amount;
    }

    @Override
    public int compareTo(Money other) {
        return amount.compareTo(require(other).amount);
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof Money other && amount.equals(other.amount);
    }

    @Override
    public int hashCode() {
        return amount.hashCode();
    }

    @Override
    public String toString() {
        return amount.toPlainString();
    }

    private static Money require(Money other) {
        if (other == null) {
            throw new DomainValidationException("Valor monetário obrigatório.");
        }
        return other;
    }
}
