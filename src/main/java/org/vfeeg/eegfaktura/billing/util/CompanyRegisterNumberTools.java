package org.vfeeg.eegfaktura.billing.util;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Register number of the issuer on the document (platform#263): the label follows the legal form of the community
 * ({@code base.eeg.legal}), and a label the community typed into the field itself is removed when a document is
 * created, so it is not printed twice.
 */
public final class CompanyRegisterNumberTools {

    /** Label of documents without a stored legal form (all documents created before platform#263). */
    public static final String DEFAULT_LABEL = "Firmennummer";

    /**
     * A leading label with colon. "FN 123456a" is not matched: in Austria "FN" is part of how the
     * Firmenbuchnummer is written.
     */
    private static final Pattern TYPED_LABEL = Pattern.compile(
            "^\\s*(ZVR-Zahl|ZVR-Nr\\.|ZVR|Firmenbuchnummer|Firmennummer|Registernummer)\\s*:\\s*",
            Pattern.CASE_INSENSITIVE);

    private CompanyRegisterNumberTools() {
    }

    /** verein → ZVR-Zahl, genossenschaft/gesellschaft → Firmenbuchnummer, keine → Registernummer, else Firmennummer. */
    public static String labelFor(final String legalForm) {
        if (legalForm == null) {
            return DEFAULT_LABEL;
        }
        return switch (legalForm.trim().toLowerCase(Locale.ROOT)) {
            case "verein" -> "ZVR-Zahl";
            case "genossenschaft", "gesellschaft" -> "Firmenbuchnummer";
            case "keine" -> "Registernummer";
            default -> DEFAULT_LABEL;
        };
    }

    /** The number without a label typed in front of it; {@code null} stays {@code null}. */
    public static String stripTypedLabel(final String registerNumber) {
        if (registerNumber == null) {
            return null;
        }
        return TYPED_LABEL.matcher(registerNumber).replaceFirst("").trim();
    }
}
