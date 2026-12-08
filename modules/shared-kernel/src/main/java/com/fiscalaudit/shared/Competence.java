package com.fiscalaudit.shared;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;

/**
 * Competência fiscal (mês/ano).
 *
 * <p>A competência é um conceito de calendário local: um instante só pertence a uma competência
 * depois de convertido no fuso da empresa. Competência não é a data de emissão nem a data de
 * distribuição do documento.
 */
public record Competence(YearMonth value) implements Comparable<Competence> {

    private static final Pattern ISO_YEAR_MONTH = Pattern.compile("^\\d{4}-\\d{2}$");

    public Competence {
        if (value == null) {
            throw new DomainValidationException("Competência obrigatória.");
        }
    }

    public static Competence of(int year, int month) {
        try {
            return new Competence(YearMonth.of(year, month));
        } catch (java.time.DateTimeException e) {
            throw new DomainValidationException("Competência inválida.", e);
        }
    }

    /** Formato {@code AAAA-MM}, por exemplo {@code 2026-11}. */
    public static Competence parse(String text) {
        if (text == null || !ISO_YEAR_MONTH.matcher(text.strip()).matches()) {
            throw new DomainValidationException("Competência em formato inválido; esperado AAAA-MM.");
        }
        try {
            return new Competence(YearMonth.parse(text.strip()));
        } catch (DateTimeParseException e) {
            throw new DomainValidationException("Competência inválida.", e);
        }
    }

    public LocalDate firstDay() {
        return value.atDay(1);
    }

    public LocalDate lastDay() {
        return value.atEndOfMonth();
    }

    public boolean contains(LocalDate date) {
        if (date == null) {
            throw new DomainValidationException("Data obrigatória.");
        }
        return YearMonth.from(date).equals(value);
    }

    /** Verifica se o instante, convertido no fuso informado, pertence a esta competência. */
    public boolean contains(Instant instant, ZoneId zone) {
        if (instant == null || zone == null) {
            throw new DomainValidationException("Instante e fuso são obrigatórios.");
        }
        return contains(LocalDate.ofInstant(instant, zone));
    }

    @Override
    public int compareTo(Competence other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
