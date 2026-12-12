package org.vfeeg.eegfaktura.billing.service;

import org.vfeeg.eegfaktura.billing.util.AppProperties;

import java.util.function.Function;

/** A {@link MailDomainChecker} on a stubbed resolver (no DNS in unit tests). */
final class StubDomains {

    private StubDomains() {
    }

    static MailDomainChecker checker(Function<String, MailDomainResolver.Answer> answers) {
        return new MailDomainChecker(answers::apply, new AppProperties());
    }
}
