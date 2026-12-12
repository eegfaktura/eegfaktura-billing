package org.vfeeg.eegfaktura.billing.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.vfeeg.eegfaktura.billing.domain.MailDomainCheck;
import org.vfeeg.eegfaktura.billing.util.AppProperties;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * Domain check before a mail run (platform#252): does the domain of an address accept mail. Only an unambiguous "no"
 * keeps an address from the send; a DNS problem on our side never stops a mail. {@link #begin()} starts a run: switch,
 * then a self-test (the domain of our own sender must have an MX, else the resolver cannot be trusted for this run).
 * The lookups of one run share a time budget ({@code app.mail-domain-check-budget-seconds}): once it is used up the
 * remaining domains are not asked (they count as accepting mail) and the run is {@code UNAVAILABLE}.
 */
@Service
@Slf4j
public class MailDomainChecker {

    private final MailDomainResolver resolver;
    private final AppProperties appProperties;
    private final LongSupplier nanoClock;

    @Autowired
    public MailDomainChecker(MailDomainResolver resolver, AppProperties appProperties) {
        this(resolver, appProperties, System::nanoTime);
    }

    MailDomainChecker(MailDomainResolver resolver, AppProperties appProperties, LongSupplier nanoClock) {
        this.resolver = resolver;
        this.appProperties = appProperties;
        this.nanoClock = nanoClock;
    }

    public Run begin() {
        if (!appProperties.isMailDomainCheck()) {
            return new Run(MailDomainCheck.OFF, resolver, 0, nanoClock);
        }
        String ownDomain = domainOf(appProperties.getNoReplyTo());
        if (ownDomain == null || resolver.lookup(ownDomain) != MailDomainResolver.Answer.MX) {
            log.warn("Mail domain check not possible in this run: the own sender domain has no MX answer");
            return new Run(MailDomainCheck.UNAVAILABLE, resolver, 0, nanoClock);
        }
        return new Run(MailDomainCheck.CHECKED, resolver,
                TimeUnit.SECONDS.toNanos(appProperties.getMailDomainCheckBudgetSeconds()), nanoClock);
    }

    static String domainOf(String address) {
        int at = address == null ? -1 : address.lastIndexOf('@');
        return at < 0 || at == address.length() - 1 ? null : address.substring(at + 1).strip().toLowerCase(Locale.ROOT);
    }

    /** One mail run: every domain is asked once. Not shared between threads. */
    public static final class Run {
        private MailDomainCheck mode;
        private final MailDomainResolver resolver;
        private final Map<String, Boolean> accepts = new HashMap<>();
        private final long budgetNanos;
        private final LongSupplier nanoClock;
        private long spentNanos;

        private Run(MailDomainCheck mode, MailDomainResolver resolver, long budgetNanos, LongSupplier nanoClock) {
            this.mode = mode;
            this.resolver = resolver;
            this.budgetNanos = budgetNanos;
            this.nanoClock = nanoClock;
        }

        /** CHECKED turns UNAVAILABLE when the DNS time budget of the run was used up. */
        public MailDomainCheck mode() {
            return mode;
        }

        /**
         * False only if the check is on and the domain of the (valid) address surely takes no mail. A domain already
         * answered keeps its answer; an unanswered one is not asked once the run's DNS time is used up.
         */
        public boolean acceptsMail(String address) {
            String domain = domainOf(address);
            if (mode == MailDomainCheck.OFF || domain == null) {
                return true;
            }
            Boolean known = accepts.get(domain);
            if (known != null) {
                return known;
            }
            if (mode != MailDomainCheck.CHECKED) {
                return true;
            }
            if (spentNanos >= budgetNanos) {
                log.warn("Mail domain check stopped in this run: the DNS time budget is used up");
                mode = MailDomainCheck.UNAVAILABLE;
                return true;
            }
            long start = nanoClock.getAsLong();
            boolean accepted = resolver.lookup(domain) != MailDomainResolver.Answer.NO_MAIL;
            spentNanos += nanoClock.getAsLong() - start;
            accepts.put(domain, accepted);
            return accepted;
        }
    }
}
