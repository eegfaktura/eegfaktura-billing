package org.vfeeg.eegfaktura.billing.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.vfeeg.eegfaktura.billing.util.AppProperties;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Domain check before a mail run (platform#252): does the domain of an address accept mail. Only an unambiguous "no"
 * keeps an address from the send; a DNS problem on our side never stops a mail. {@link #begin()} starts a run: switch,
 * then a self-test (the domain of our own sender must have an MX, else the resolver cannot be trusted for this run).
 */
@Service
@Slf4j
public class MailDomainChecker {

    public static final String CHECKED = "CHECKED";
    public static final String UNAVAILABLE = "UNAVAILABLE";
    public static final String OFF = "OFF";

    private final MailDomainResolver resolver;
    private final AppProperties appProperties;

    public MailDomainChecker(MailDomainResolver resolver, AppProperties appProperties) {
        this.resolver = resolver;
        this.appProperties = appProperties;
    }

    public Run begin() {
        if (!appProperties.isMailDomainCheck()) {
            return new Run(OFF, resolver);
        }
        String ownDomain = domainOf(appProperties.getNoReplyTo());
        if (ownDomain == null || resolver.lookup(ownDomain) != MailDomainResolver.Answer.MX) {
            log.warn("Mail domain check not possible in this run: the own sender domain has no MX answer");
            return new Run(UNAVAILABLE, resolver);
        }
        return new Run(CHECKED, resolver);
    }

    static String domainOf(String address) {
        int at = address == null ? -1 : address.lastIndexOf('@');
        return at < 0 || at == address.length() - 1 ? null : address.substring(at + 1).strip().toLowerCase(Locale.ROOT);
    }

    /** One mail run: every domain is asked once. Not shared between threads. */
    public static final class Run {
        private final String mode;
        private final MailDomainResolver resolver;
        private final Map<String, Boolean> accepts = new HashMap<>();

        private Run(String mode, MailDomainResolver resolver) {
            this.mode = mode;
            this.resolver = resolver;
        }

        /** {@link #CHECKED}, {@link #UNAVAILABLE} or {@link #OFF}. */
        public String mode() {
            return mode;
        }

        /** False only if the check is on and the domain of the (valid) address surely takes no mail. */
        public boolean acceptsMail(String address) {
            String domain = domainOf(address);
            if (!CHECKED.equals(mode) || domain == null) {
                return true;
            }
            return accepts.computeIfAbsent(domain, d -> resolver.lookup(d) != MailDomainResolver.Answer.NO_MAIL);
        }
    }
}
