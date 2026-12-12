package org.vfeeg.eegfaktura.billing.service;

import org.junit.jupiter.api.Test;
import org.vfeeg.eegfaktura.billing.domain.MailDomainCheck;
import org.vfeeg.eegfaktura.billing.service.MailDomainResolver.Answer;
import org.vfeeg.eegfaktura.billing.util.AppProperties;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.is;

/** Domain check of a mail run (platform#252): self-test, switch, one question per domain, only a sure "no" counts. */
class MailDomainCheckerTests {

    private final List<String> asked = new ArrayList<>();
    private final AppProperties properties = new AppProperties();

    private MailDomainChecker checker(Map<String, Answer> answers) {
        return new MailDomainChecker(domain -> {
            asked.add(domain);
            return answers.getOrDefault(domain, Answer.MX);
        }, properties);
    }

    @Test
    void onlyASureNoKeepsAnAddressBack() {
        var run = checker(Map.of("tot.example", Answer.NO_MAIL, "langsam.example", Answer.UNKNOWN,
                "a-only.example", Answer.ADDRESS_ONLY)).begin();

        assertThat(run.mode(), is(MailDomainCheck.CHECKED));
        assertThat(run.acceptsMail("max@tot.example"), is(false));
        assertThat(run.acceptsMail("max@langsam.example"), is(true)); // timeout or server error: the mail goes out
        assertThat(run.acceptsMail("max@a-only.example"), is(true));
        assertThat(run.acceptsMail("max@gmx.at"), is(true));
    }

    @Test
    void everyDomainIsAskedOnceAndDomainsAreCaseInsensitive() {
        var run = checker(Map.of("tot.example", Answer.NO_MAIL)).begin();
        asked.clear();

        run.acceptsMail("a@tot.example");
        run.acceptsMail("b@TOT.example");
        run.acceptsMail("c@gmx.at");
        run.acceptsMail("d@gmx.at");

        assertThat(asked, contains("tot.example", "gmx.at"));
    }

    /** No MX for our own sender domain: the resolver cannot answer external names, the run is not checked. */
    @Test
    void selfTestWithoutMxSwitchesTheCheckOffForTheRun() {
        for (Answer answer : List.of(Answer.NO_MAIL, Answer.ADDRESS_ONLY, Answer.UNKNOWN)) {
            var run = checker(Map.of("eegfaktura.at", answer, "tot.example", Answer.NO_MAIL)).begin();

            assertThat(run.mode(), is(MailDomainCheck.UNAVAILABLE));
            assertThat(run.acceptsMail("max@tot.example"), is(true));
        }
    }

    @Test
    void theSelfTestUsesTheDomainOfTheSenderAddress() {
        properties.setNoReplyTo("absender@billing.example");

        checker(Map.of()).begin();

        assertThat(asked, contains("billing.example"));
    }

    @Test
    void switchedOffNothingIsAsked() {
        properties.setMailDomainCheck(false);

        var run = checker(Map.of("tot.example", Answer.NO_MAIL)).begin();

        assertThat(run.mode(), is(MailDomainCheck.OFF));
        assertThat(run.acceptsMail("max@tot.example"), is(true));
        assertThat(asked, is(empty()));
    }

    @Test
    void nullMxIsRecognised() {
        assertThat(JndiMailDomainResolver.isNullMx("0 ."), is(true));
        assertThat(JndiMailDomainResolver.isNullMx(" 0   . "), is(true));
        assertThat(JndiMailDomainResolver.isNullMx("10 mx.example.org."), is(false));
        assertThat(JndiMailDomainResolver.isNullMx("0 mail.example"), is(false));
    }

    /** Every lookup costs 20 s on the fake clock; budget 30 s: the third domain is not asked any more. */
    @Test
    void usedUpDnsTimeBudgetStopsTheCheckForTheRestOfTheRun() {
        AtomicLong nanos = new AtomicLong();
        properties.setMailDomainCheckBudgetSeconds(30);
        var checker = new MailDomainChecker(domain -> {
            asked.add(domain);
            nanos.addAndGet(TimeUnit.SECONDS.toNanos(20));
            return domain.equals("tot.example") ? Answer.NO_MAIL : Answer.MX;
        }, properties, nanos::get);
        var run = checker.begin(); // the self-test is not part of the budget
        asked.clear();

        assertThat(run.acceptsMail("a@tot.example"), is(false));
        assertThat(run.acceptsMail("b@gmx.at"), is(true));
        assertThat(run.mode(), is(MailDomainCheck.CHECKED));
        assertThat(run.acceptsMail("c@langsam.example"), is(true)); // 40 s used: not asked, counts as accepting
        assertThat(run.mode(), is(MailDomainCheck.UNAVAILABLE));
        assertThat(run.acceptsMail("d@other.example"), is(true));
        assertThat(asked, contains("tot.example", "gmx.at"));
        // an answer received before stays valid
        assertThat(run.acceptsMail("e@tot.example"), is(false));
    }

    @Test
    void budgetZeroAsksNoDomain() {
        properties.setMailDomainCheckBudgetSeconds(0);
        var checker = new MailDomainChecker(domain -> {
            asked.add(domain);
            return Answer.MX;
        }, properties, () -> 0L);
        var run = checker.begin();
        asked.clear();

        assertThat(run.acceptsMail("a@tot.example"), is(true));
        assertThat(asked, is(List.of()));
        assertThat(run.mode(), is(MailDomainCheck.UNAVAILABLE));
    }

    @Test
    void aRunWithinItsBudgetStaysChecked() {
        AtomicLong nanos = new AtomicLong();
        properties.setMailDomainCheckBudgetSeconds(60); // 4 lookups of 10 s stay within it
        var checker = new MailDomainChecker(domain -> {
            nanos.addAndGet(TimeUnit.SECONDS.toNanos(10));
            return Answer.MX;
        }, properties, nanos::get);
        var run = checker.begin();

        for (String domain : List.of("a.example", "b.example", "c.example", "d.example")) {
            run.acceptsMail("x@" + domain);
        }

        assertThat(run.mode(), is(MailDomainCheck.CHECKED));
    }
}
