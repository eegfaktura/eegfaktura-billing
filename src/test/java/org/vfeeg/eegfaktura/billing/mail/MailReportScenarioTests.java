package org.vfeeg.eegfaktura.billing.mail;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.vfeeg.eegfaktura.billing.domain.BillingDocument;
import org.vfeeg.eegfaktura.billing.domain.BillingRun;
import org.vfeeg.eegfaktura.billing.domain.BillingRunStatus;
import org.vfeeg.eegfaktura.billing.domain.MailOutcome;
import org.vfeeg.eegfaktura.billing.model.MailReportDTO;
import org.vfeeg.eegfaktura.billing.repos.BillingDocumentRepository;
import org.vfeeg.eegfaktura.billing.repos.BillingRunRepository;
import org.vfeeg.eegfaktura.billing.service.MailDomainResolver.Answer;
import org.vfeeg.eegfaktura.billing.support.ConcurrencyAndMailBase;
import org.vfeeg.eegfaktura.billing.util.AppProperties;
import org.vfeeg.eegfaktura.billing.util.NotFoundException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.arrayWithSize;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

/**
 * Send report stage 1 (platform#252) on the database and a real SMTP server: outcome per document, domain check of
 * the run, and {@code BillingRunService.findMailReports} behind {@code GET .../tenant/{tenantId}/mailReports}.
 */
class MailReportScenarioTests extends ConcurrencyAndMailBase {

    private static final String OK = "ok@example.org";
    private static final String DEAD = "max@tippfehler.example";

    @Autowired
    private BillingRunRepository runRepository;
    @Autowired
    private BillingDocumentRepository documentRepository;
    @Autowired
    private AppProperties appProperties;

    @Test
    void reportListsTheDocumentsThatWereNotHandedOverAndTheOnesWithDroppedParts() throws Exception {
        when(domainResolver.lookup("tippfehler.example")).thenReturn(Answer.NO_MAIL);
        UUID runId = finalRun(members(OK, DEAD, "kaputt", OK + "; " + DEAD));

        mailService.sendAllBillingDocuments(runId);

        assertThat(receivedBy(OK), arrayWithSize(2));
        assertThat(receivedBy("max@tippfehler.example"), arrayWithSize(0));
        List<MailReportDTO> reports = billingRunService.findMailReports(tenant);
        assertThat(reports, hasSize(1));
        MailReportDTO report = reports.get(0);
        assertThat(report.billingRunId(), is(runId));
        assertThat(report.mailStatus(), is("SENT"));
        assertThat(report.domainCheck(), is("CHECKED"));
        assertThat(report.documents(), is(4));
        assertThat(report.handedOver(), is(2));
        assertThat(report.notSent(), is(2));
        assertThat(report.sentAt() == null, is(false));
        assertThat(report.problems().stream().map(MailReportDTO.Problem::outcome).sorted().toList(),
                contains("HANDED_OVER", "INVALID_ADDRESS", "NO_MAIL_DOMAIN"));
        MailReportDTO.Problem dropped = problem(report, "HANDED_OVER");
        assertThat(dropped.detail(), is("nicht versendet an: " + DEAD + " (Domain nimmt keine Mails an)"));
        assertThat(dropped.email(), is(OK + "; " + DEAD));
        assertThat(problem(report, "NO_MAIL_DOMAIN").email(), is(DEAD));
        assertThat(problem(report, "INVALID_ADDRESS").detail(), is("Keine gültige Empfängeradresse"));
    }

    @Test
    void aCleanRunIsListedWithoutProblems() throws Exception {
        UUID runId = finalRun(members(OK));

        mailService.sendAllBillingDocuments(runId);

        MailReportDTO report = billingRunService.findMailReports(tenant).get(0);
        assertThat(report.documents(), is(1));
        assertThat(report.handedOver(), is(1));
        assertThat(report.notSent(), is(0));
        assertThat(report.problems(), is(empty()));
    }

    @Test
    void withoutAnMxForTheSenderDomainTheRunIsNotChecked() throws Exception {
        when(domainResolver.lookup("eegfaktura.at")).thenReturn(Answer.NO_MAIL);
        when(domainResolver.lookup("tippfehler.example")).thenReturn(Answer.NO_MAIL);
        UUID runId = finalRun(members(DEAD));

        mailService.sendAllBillingDocuments(runId);

        assertThat(receivedBy(DEAD), arrayWithSize(1));
        MailReportDTO report = billingRunService.findMailReports(tenant).get(0);
        assertThat(report.domainCheck(), is("UNAVAILABLE"));
        assertThat(report.handedOver(), is(1));
    }

    @Test
    void switchedOffTheDnsIsNotAsked() throws Exception {
        when(domainResolver.lookup("tippfehler.example")).thenReturn(Answer.NO_MAIL);
        UUID runId = finalRun(members(DEAD));
        appProperties.setMailDomainCheck(false);
        try {
            mailService.sendAllBillingDocuments(runId);
        } finally {
            appProperties.setMailDomainCheck(true);
        }

        assertThat(receivedBy(DEAD), arrayWithSize(1));
        assertThat(billingRunService.findMailReports(tenant).get(0).domainCheck(), is("OFF"));
        org.mockito.Mockito.verifyNoInteractions(domainResolver);
    }

    /** A run that failed may be sent again: the new outcome replaces the old one. */
    @Test
    void aSecondSendOverwritesTheOutcome() throws Exception {
        UUID runId = finalRun(members(OK));
        mailSender.setPort(closedPort());
        mailService.sendAllBillingDocuments(runId);

        MailReportDTO failed = billingRunService.findMailReports(tenant).get(0);
        assertThat(failed.mailStatus(), is("FAILED"));
        assertThat(failed.handedOver(), is(0));
        assertThat(failed.problems().get(0).outcome(), is("FAILED"));
        assertThat(failed.problems().get(0).detail(), is("Übergabe an den Mailserver fehlgeschlagen"));

        mailSender.setPort(org.vfeeg.eegfaktura.billing.support.GreenMailHolder.port());
        mailService.sendAllBillingDocuments(runId);

        MailReportDTO again = billingRunService.findMailReports(tenant).get(0);
        assertThat(again.mailStatus(), is("SENT"));
        assertThat(again.handedOver(), is(1));
        assertThat(again.problems(), is(empty()));
    }

    @Test
    void runsWithoutOutcomesAndOtherCommunitiesAreNotListed() throws Exception {
        UUID runId = finalRun(members(OK));
        // final, never mailed: no outcome yet (also the case for runs mailed before this release)
        assertThat(billingRunService.findMailReports(tenant), is(empty()));

        mailService.sendAllBillingDocuments(runId);

        assertThat(billingRunService.findMailReports(tenant.toLowerCase()), hasSize(1));
        assertThat(billingRunService.findMailReports("OTHER-" + tenant), is(empty()));
    }

    /** platform#309: the report of one run is the entry of the list; a run without outcomes has none. */
    @Test
    void theReportOfOneRunIsTheEntryOfTheList() throws Exception {
        when(domainResolver.lookup("tippfehler.example")).thenReturn(Answer.NO_MAIL);
        UUID runId = finalRun(members(OK, DEAD));
        assertThrows(NotFoundException.class, () -> billingRunService.findMailReport(runId));

        mailService.sendAllBillingDocuments(runId);

        assertThat(billingRunService.findMailReport(runId), is(billingRunService.findMailReports(tenant).get(0)));
        assertThat(billingRunService.findMailReport(runId).notSent(), is(1));
        assertThrows(NotFoundException.class, () -> billingRunService.findMailReport(UUID.randomUUID()));
    }

    @Test
    void atMostTwentyReportsNewestFirst() {
        for (int i = 1; i <= 21; i++) {
            mailedRun("Abr_YM-2020-" + i, "SENT", LocalDateTime.of(2026, 1, 1, 0, 0).plusDays(i));
        }

        List<MailReportDTO> reports = billingRunService.findMailReports(tenant);

        assertThat(reports, hasSize(20));
        assertThat(reports.get(0).clearingPeriodIdentifier(), is("Abr_YM-2020-21"));
        assertThat(reports.get(19).clearingPeriodIdentifier(), is("Abr_YM-2020-2"));
        assertThat(reports.get(0).domainCheck(), is(nullValue()));
    }

    /** A first send in progress has no mail time yet: it stays at the top of the list, not past the 20th place. */
    @Test
    void aFirstSendInProgressIsListedFirst() {
        for (int i = 1; i <= 20; i++) {
            mailedRun("Abr_YM-2020-" + i, "SENT", LocalDateTime.of(2026, 1, 1, 0, 0).plusDays(i));
        }
        mailedRun("Abr_YM-2021-1", "IN PROGRESS", null);

        List<MailReportDTO> reports = billingRunService.findMailReports(tenant);

        assertThat(reports, hasSize(20));
        assertThat(reports.get(0).clearingPeriodIdentifier(), is("Abr_YM-2021-1"));
        assertThat(reports.get(0).mailStatus(), is("IN PROGRESS"));
    }

    private void mailedRun(String identifier, String mailStatus, LocalDateTime mailStatusDateTime) {
        BillingRun run = new BillingRun();
        run.setTenantId(tenant);
        run.setClearingPeriodType(PERIOD_TYPE);
        run.setClearingPeriodIdentifier(identifier);
        run.setRunStatus(BillingRunStatus.DONE);
        run.setMailStatus(mailStatus);
        run.setMailStatusDateTime(mailStatusDateTime);
        runRepository.save(run);
        BillingDocument document = new BillingDocument();
        document.setTenantId(tenant);
        document.setBillingRun(run);
        document.setMailOutcome(MailOutcome.HANDED_OVER);
        documentRepository.save(document);
    }

    private static MailReportDTO.Problem problem(MailReportDTO report, String outcome) {
        return report.problems().stream().filter(p -> p.outcome().equals(outcome)).findFirst().orElseThrow();
    }
}
