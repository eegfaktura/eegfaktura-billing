package org.vfeeg.eegfaktura.billing.domain;

/** The domain check of a mail run (platform#252 stage 1); stored by name, shown by name in the send report. */
public enum MailDomainCheck {
    /** The DNS answered the self-test: addresses on a domain without mail were left out. */
    CHECKED,
    /** The self-test failed: the DNS cannot be trusted for this run, nothing was left out. */
    UNAVAILABLE,
    /** Switched off by the operator. */
    OFF
}
