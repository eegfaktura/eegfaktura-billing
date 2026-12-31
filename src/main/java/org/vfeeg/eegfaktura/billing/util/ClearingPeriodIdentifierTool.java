package org.vfeeg.eegfaktura.billing.util;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

/**
 * Clearing period identifiers have the following form:
 * Identifier := "Abr_"(Period-Type)"-"(Year)"-"(Period)
 * (Period-Type) := Y | H | Q | M
 * (Year) := Year in yyyy format
 * (Period) := when Type = Y ... empty, when H = 1 | 2, when Q = (1-4), when M = (1-12)
 * Examples:
 * - "Abr_Y-2024"
 * - "Abr_YH-2024-2"
 * - "Abr_YQ-2024-3"
 * - "Abr_YM-2024-11"
 */
 public class ClearingPeriodIdentifierTool {

    private final static DateTimeFormatter defaultDateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    /** First and last day of a clearing period. */
    public record Period(LocalDate start, LocalDate end) {
    }

    /**
     * The period of an identifier; empty for any other form (also an unknown type or a period out of range). The
     * separators "-" and "_" are both accepted, the prefix is not checked.
     */
    public static Optional<Period> parse(String clearingPeriodIdentifier) {
        if (clearingPeriodIdentifier == null || clearingPeriodIdentifier.isEmpty()) {
            return Optional.empty();
        }
        String[] tokens = clearingPeriodIdentifier.split("[-_]");
        if (tokens.length < 3 || !tokens[2].matches("\\d{4}")) {
            return Optional.empty();
        }
        int year = Integer.parseInt(tokens[2]);
        String text = tokens.length > 3 ? tokens[3] : "";
        int period = text.matches("[1-9]|1[0-2]") ? Integer.parseInt(text) : 0;
        return months(tokens[1], year, period);
    }

    /** The period of a type ("Y", "YH", "YQ", "YM"), a year and a period number (0: none or invalid). */
    static Optional<Period> months(String type, int year, int period) {
        return switch (type) {
            case "Y" -> months(year, 1, 12);
            case "YH" -> period >= 1 && period <= 2 ? months(year, period * 6 - 5, period * 6) : Optional.empty();
            case "YQ" -> period >= 1 && period <= 4 ? months(year, period * 3 - 2, period * 3) : Optional.empty();
            case "YM" -> period >= 1 ? months(year, period, period) : Optional.empty();
            default -> Optional.empty();
        };
    }

    private static Optional<Period> months(int year, int firstMonth, int lastMonth) {
        return Optional.of(new Period(LocalDate.of(year, firstMonth, 1),
                YearMonth.of(year, lastMonth).atEndOfMonth()));
    }

    public static String asText(String clearingPeriodIdentifier, DateTimeFormatter textDateTimeFormatter) {
        if (textDateTimeFormatter == null) {
            return clearingPeriodIdentifier;
        }
        return parse(clearingPeriodIdentifier)
                .map(period -> textDateTimeFormatter.format(period.start()) + " - "
                        + textDateTimeFormatter.format(period.end()))
                .orElse(clearingPeriodIdentifier);
    }

    public static String asText(String clearingPeriodIdentifier) {
        return asText(clearingPeriodIdentifier, defaultDateTimeFormatter);
    }

}
