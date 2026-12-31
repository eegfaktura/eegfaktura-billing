package org.vfeeg.eegfaktura.billing.util;

import java.util.Locale;

/**
 * Register number of the issuer on the document (platform#263): the label follows the legal form of the community
 * ({@code base.eeg.legal}). The number is printed as the community stored it.
 */
public final class CompanyRegisterNumberTools {

    /** Label of documents without a stored legal form (all documents created before platform#263). */
    public static final String DEFAULT_LABEL = "Firmennummer";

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
}
