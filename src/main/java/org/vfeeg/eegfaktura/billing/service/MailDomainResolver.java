package org.vfeeg.eegfaktura.billing.service;

/** DNS answer to "does this domain accept mail?" (platform#252); behind an interface so tests need no DNS. */
public interface MailDomainResolver {

    enum Answer {
        /** At least one real MX record. */
        MX,
        /** No MX, but an A or AAAA record (RFC 5321 fallback). */
        ADDRESS_ONLY,
        /** Unambiguous no: NXDOMAIN, neither MX nor A/AAAA, or only a Null-MX (RFC 7505). */
        NO_MAIL,
        /** Timeout or server error: no statement. */
        UNKNOWN
    }

    Answer lookup(String domain);
}
