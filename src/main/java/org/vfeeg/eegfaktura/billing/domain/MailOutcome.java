package org.vfeeg.eegfaktura.billing.domain;

/** What happened when a document's mail was handed to our SMTP server (platform#252 stage 1); stored by name. */
public enum MailOutcome {
    /** Accepted by our SMTP server (parts of the address list may have been dropped, see the detail). */
    HANDED_OVER,
    /** No valid recipient address at all. */
    INVALID_ADDRESS,
    /** Every valid address has a domain that does not accept mail. */
    NO_MAIL_DOMAIN,
    /** Handing over failed. */
    FAILED
}
