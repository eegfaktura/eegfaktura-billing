package org.vfeeg.eegfaktura.billing.model;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** Send report of one mail run (platform#252 stage 1): counts and the documents that need a look. */
public record MailReportDTO(
        UUID billingRunId,
        String clearingPeriodType,
        String clearingPeriodIdentifier,
        /** SENT, FAILED or IN PROGRESS. */
        String mailStatus,
        LocalDateTime sentAt,
        /** CHECKED, UNAVAILABLE or OFF. */
        String domainCheck,
        int documents,
        int handedOver,
        int notSent,
        List<Problem> problems) {

    /** A document that was not handed over, or was handed over with address parts left out. */
    public record Problem(
            String participantNumber,
            String name,
            String email,
            /** INVALID_ADDRESS, NO_MAIL_DOMAIN, FAILED or HANDED_OVER (with a detail). */
            String outcome,
            String detail) {
    }
}
