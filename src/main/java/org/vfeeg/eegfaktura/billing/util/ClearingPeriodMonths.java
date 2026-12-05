package org.vfeeg.eegfaktura.billing.util;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The months a clearing period identifier covers (form: see {@link ClearingPeriodIdentifierTool}). The type in
 * the identifier decides: a run of March and one of the first quarter have different identifiers but the same
 * energy of March (eegfaktura-dev tracking billing 261031-mm5).
 */
public final class ClearingPeriodMonths {

    private static final Pattern IDENTIFIER = Pattern.compile("Abr_(Y|YH|YQ|YM)-(\\d{4})(?:-(\\d{1,2}))?");

    private final int first;
    private final int last;

    private ClearingPeriodMonths(int first, int last) {
        this.first = first;
        this.last = last;
    }

    /** Empty for an identifier of another form: such a period cannot be compared. */
    public static Optional<ClearingPeriodMonths> of(String identifier) {
        Matcher matcher = identifier == null ? null : IDENTIFIER.matcher(identifier);
        if (matcher == null || !matcher.matches()) {
            return Optional.empty();
        }
        // the canonical form: "05" is the month 5, which the parser of the text form does not know
        String canonical = "Abr_" + matcher.group(1) + "-" + matcher.group(2)
                + (matcher.group(3) == null ? "" : "-" + Integer.parseInt(matcher.group(3)));
        return ClearingPeriodIdentifierTool.parse(canonical).map(period -> new ClearingPeriodMonths(
                period.start().getYear() * 12 + period.start().getMonthValue(),
                period.end().getYear() * 12 + period.end().getMonthValue()));
    }

    public boolean overlaps(ClearingPeriodMonths other) {
        return first <= other.last && other.first <= last;
    }
}
