package org.vfeeg.eegfaktura.billing.rest;

import org.junit.jupiter.api.Test;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.json.JsonCompareMode;
import org.vfeeg.eegfaktura.billing.model.BillingDocumentDTO;
import org.vfeeg.eegfaktura.billing.model.BillingRunDTO;
import org.vfeeg.eegfaktura.billing.model.MailReportDTO;
import org.vfeeg.eegfaktura.billing.model.ParticipantAmount;
import org.vfeeg.eegfaktura.billing.model.SettlementState;
import org.vfeeg.eegfaktura.billing.service.BillingDocumentArchiveService;
import org.vfeeg.eegfaktura.billing.service.BillingDocumentMailService;
import org.vfeeg.eegfaktura.billing.service.BillingDocumentService;
import org.vfeeg.eegfaktura.billing.service.BillingDocumentXlsxService;
import org.vfeeg.eegfaktura.billing.service.BillingRunActionLock;
import org.vfeeg.eegfaktura.billing.service.BillingRunService;
import org.vfeeg.eegfaktura.billing.service.ParticipantAmountService;
import org.vfeeg.eegfaktura.billing.util.NotFoundException;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.vfeeg.eegfaktura.billing.rest.Endpoint.ID;
import static org.vfeeg.eegfaktura.billing.rest.TestTokens.OWN;

@WebMvcTest(controllers = BillingRunResource.class)
class BillingRunWebTests extends EndpointMatrix {

    @MockitoBean
    BillingRunService billingRunService;
    @MockitoBean
    BillingDocumentService billingDocumentService;
    @MockitoBean
    BillingDocumentXlsxService billingDocumentXlsxService;
    @MockitoBean
    BillingDocumentArchiveService billingDocumentArchiveService;
    @MockitoBean
    BillingDocumentMailService billingDocumentMailService;
    @MockitoBean
    ParticipantAmountService participantAmountService;
    @MockitoBean
    BillingRunActionLock billingRunActionLock;

    @Override
    protected List<Endpoint> endpoints() {
        return EndpointTable.of(BillingRunResource.class);
    }

    @Override
    protected Object[] services() {
        return new Object[]{billingRunService, billingDocumentService, billingDocumentXlsxService,
                billingDocumentArchiveService, billingDocumentMailService, participantAmountService};
    }

    @Override
    protected void stubRecordsOf(String tenant) {
        try {
            when(billingRunService.get(ID)).thenReturn(run(tenant));
            when(billingRunService.findByTenantIdAndClearingPeriodTypeAndClearingPeriodIdentifier(
                    anyString(), anyString(), anyString())).thenReturn(List.of(run(tenant)));
            when(participantAmountService.getParticipantAmountsByBillingRunId(ID))
                    .thenReturn(List.of(new ParticipantAmount()));
            when(billingRunService.findSettlementState(tenant)).thenReturn(settlementState());
            when(billingRunService.findMailReports(tenant)).thenReturn(List.of(mailReport()));
            when(billingRunService.findMailReport(ID)).thenReturn(mailReport());
            when(billingDocumentService.findByBillingRunId(ID)).thenReturn(List.of(document(tenant)));
            when(billingDocumentXlsxService.createXlsx(ID)).thenReturn(new byte[]{1, 2, 3});
            when(billingDocumentArchiveService.createArchive(ID)).thenReturn(new byte[]{4, 5});
            when(billingDocumentMailService.sendAllBillingDocuments(ID)).thenReturn("2 mails sent");
            // the lock is free: the action runs (the database lock itself: BillingRunActionLockTests)
            when(billingRunActionLock.export(any(), any())).thenAnswer(
                    invocation -> invocation.<BillingRunActionLock.Action<?>>getArgument(1).run());
            when(billingRunActionLock.delete(any(), any())).thenAnswer(
                    invocation -> invocation.<BillingRunActionLock.Action<?>>getArgument(1).run());
            when(billingRunActionLock.mailRun(any(), any())).thenAnswer(
                    invocation -> invocation.<BillingRunActionLock.Action<?>>getArgument(1).run());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    protected void stubUnknownIds() {
        when(billingRunService.get(any())).thenThrow(new NotFoundException());
    }

    static BillingRunDTO run(String tenant) {
        BillingRunDTO run = new BillingRunDTO();
        run.setId(ID);
        run.setTenantId(tenant);
        run.setClearingPeriodType("YQ");
        run.setClearingPeriodIdentifier("YQ-2024-1");
        return run;
    }

    static BillingDocumentDTO document(String tenant) {
        BillingDocumentDTO document = new BillingDocumentDTO();
        document.setId(UUID.randomUUID());
        document.setTenantId(tenant);
        document.setDocumentNumber("R202400001");
        return document;
    }

    private static SettlementState settlementState() {
        SettlementState state = new SettlementState();
        state.setFinalPeriods(List.of("Abr_YM-2026-3", "Abr_YQ-2025-4"));
        return state;
    }

    private static MailReportDTO mailReport() {
        return new MailReportDTO(ID, "QUARTERLY", "Abr_YQ-2024-1", "SENT",
                java.time.LocalDateTime.of(2026, 12, 12, 10, 30, 0), "CHECKED", 12, 11, 1,
                List.of(new MailReportDTO.Problem("0042", "Anna Muster", "anna@tippfehler.example", "NO_MAIL_DOMAIN",
                        "Domain nimmt keine Mails an")));
    }

    private Endpoint row(HttpMethod method, String pattern) {
        return endpoint(method, "/api/billingRuns" + pattern);
    }

    @Test
    void runsOfAPeriodAreListedForTheOwnTenant() throws Exception {
        stubRecordsOf(OWN);
        mvc.perform(row(HttpMethod.GET, "/{tenantId}/{clearingPeriodType}/{clearingPeriodIdentifier}")
                        .request(OWN, OWN, TestTokens.admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].tenantId").value(OWN))
                .andExpect(jsonPath("$[0].clearingPeriodIdentifier").value("YQ-2024-1"));
        verify(billingRunService).findByTenantIdAndClearingPeriodTypeAndClearingPeriodIdentifier(
                OWN, "YQ", "2024-Q1");
    }

    /**
     * The contract with eegfaktura-web (platform#230): both lists, an empty one as {@code []}; the path is not taken
     * for {@code /{tenantId}/{clearingPeriodType}/{clearingPeriodIdentifier}}.
     */
    @Test
    void settlementStateIsWrittenForTheOwnTenant() throws Exception {
        stubRecordsOf(OWN);
        mvc.perform(row(HttpMethod.GET, "/tenant/{tenantId}/settlementState").request(OWN, OWN, TestTokens.admin()))
                .andExpect(status().isOk())
                .andExpect(content().json(
                        "{\"finalPeriods\":[\"Abr_YM-2026-3\",\"Abr_YQ-2025-4\"],\"runningPeriods\":[]}", JsonCompareMode.STRICT));
        verify(billingRunService).findSettlementState(OWN);
        verify(billingRunService, never()).findByTenantIdAndClearingPeriodTypeAndClearingPeriodIdentifier(
                anyString(), anyString(), anyString());
    }

    /**
     * A path tenant that is not the request's tenant is refused through {@code AccessDeniedException} before the
     * service runs.
     */
    @Test
    void settlementStateOfAnotherTenantIsRefused() throws Exception {
        stubRecordsOf(TestTokens.FOREIGN);
        mvc.perform(row(HttpMethod.GET, "/tenant/{tenantId}/settlementState")
                        .request(TestTokens.FOREIGN, OWN, TestTokens.admin()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.exception").value("AccessDeniedException"));
        verify(billingRunService, never()).findSettlementState(anyString());
    }

    /** platform#252: the exact JSON the web is built against. */
    @Test
    void mailReportsAreWrittenForTheOwnTenant() throws Exception {
        stubRecordsOf(OWN);
        mvc.perform(row(HttpMethod.GET, "/tenant/{tenantId}/mailReports").request(OWN, OWN, TestTokens.admin()))
                .andExpect(status().isOk())
                .andExpect(content().json("[{\"billingRunId\":\"" + ID + "\",\"clearingPeriodType\":\"QUARTERLY\","
                        + "\"clearingPeriodIdentifier\":\"Abr_YQ-2024-1\",\"mailStatus\":\"SENT\","
                        + "\"sentAt\":\"2026-12-12T10:30:00\",\"domainCheck\":\"CHECKED\",\"documents\":12,"
                        + "\"handedOver\":11,\"notSent\":1,\"problems\":[{\"participantNumber\":\"0042\","
                        + "\"name\":\"Anna Muster\",\"email\":\"anna@tippfehler.example\","
                        + "\"outcome\":\"NO_MAIL_DOMAIN\",\"detail\":\"Domain nimmt keine Mails an\"}]}]",
                        JsonCompareMode.STRICT));
        verify(billingRunService).findMailReports(OWN);
    }

    /** platform#309: the same object as an entry of the list; 404 when the run has no report. */
    @Test
    void mailReportOfARunIsWrittenForTheOwnTenant() throws Exception {
        stubRecordsOf(OWN);
        mvc.perform(row(HttpMethod.GET, "/{id}/mailReport").request(OWN, OWN, TestTokens.admin()))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"billingRunId\":\"" + ID + "\",\"clearingPeriodType\":\"QUARTERLY\","
                        + "\"clearingPeriodIdentifier\":\"Abr_YQ-2024-1\",\"mailStatus\":\"SENT\","
                        + "\"domainCheck\":\"CHECKED\",\"documents\":12,\"handedOver\":11,\"notSent\":1,"
                        + "\"problems\":[{\"participantNumber\":\"0042\",\"name\":\"Anna Muster\","
                        + "\"email\":\"anna@tippfehler.example\",\"outcome\":\"NO_MAIL_DOMAIN\","
                        + "\"detail\":\"Domain nimmt keine Mails an\"}]}", JsonCompareMode.LENIENT));
        verify(billingRunService).findMailReport(ID);
    }

    @Test
    void mailReportOfARunWithoutReportIsNotFound() throws Exception {
        stubRecordsOf(OWN);
        when(billingRunService.findMailReport(ID)).thenThrow(new NotFoundException());
        mvc.perform(row(HttpMethod.GET, "/{id}/mailReport").request(OWN, OWN, TestTokens.admin()))
                .andExpect(status().isNotFound());
    }

    @Test
    void mailReportOfAnotherTenantsRunIsRefused() throws Exception {
        stubRecordsOf(TestTokens.FOREIGN);
        mvc.perform(row(HttpMethod.GET, "/{id}/mailReport").request(OWN, OWN, TestTokens.admin()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.exception").value("AccessDeniedException"));
        verify(billingRunService, never()).findMailReport(any());
    }

    @Test
    void mailReportsOfAnotherTenantAreRefused() throws Exception {
        stubRecordsOf(TestTokens.FOREIGN);
        mvc.perform(row(HttpMethod.GET, "/tenant/{tenantId}/mailReports")
                        .request(TestTokens.FOREIGN, OWN, TestTokens.admin()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.exception").value("AccessDeniedException"));
        verify(billingRunService, never()).findMailReports(anyString());
    }

    @Test
    void xlsxExportIsAnAttachmentNamedAfterThePeriod() throws Exception {
        stubRecordsOf(OWN);
        mvc.perform(row(HttpMethod.GET, "/{id}/billingDocuments/xlsx").request(OWN, OWN, TestTokens.admin()))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/octet-stream"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"abrechnung_YQ-2024-1_export.xlsx\""))
                .andExpect(content().bytes(new byte[]{1, 2, 3}));
    }

    @Test
    void archiveExportIsAZipAttachment() throws Exception {
        stubRecordsOf(OWN);
        mvc.perform(row(HttpMethod.GET, "/{id}/billingDocuments/archive").request(OWN, OWN, TestTokens.admin()))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/zip"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"abrechnung_YQ-2024-1_export.zip\""))
                .andExpect(content().bytes(new byte[]{4, 5}));
    }

    @Test
    void sendMailReturnsTheProtocol() throws Exception {
        stubRecordsOf(OWN);
        mvc.perform(row(HttpMethod.GET, "/{id}/billingDocuments/sendmail").request(OWN, OWN, TestTokens.admin()))
                .andExpect(status().isOk())
                .andExpect(content().string("2 mails sent"));
    }

    /** The resource turns any failure of the mail run into 500 with the message as plain body. */
    @Test
    void sendMailFailureIs500WithTheMessage() throws Exception {
        stubRecordsOf(OWN);
        when(billingDocumentMailService.sendAllBillingDocuments(ID))
                .thenThrow(new IllegalStateException("mail run already in progress"));
        mvc.perform(row(HttpMethod.GET, "/{id}/billingDocuments/sendmail").request(OWN, OWN, TestTokens.admin()))
                .andExpect(status().isInternalServerError())
                .andExpect(content().string("mail run already in progress"));
    }

    /** known-errors #14: while another export, mail run or deletion of the run holds its lock, 409 at once. */
    @Test
    void anActionOnABusyRunIsRefusedWith409() throws Exception {
        stubRecordsOf(OWN);
        ResponseStatusException busy = new BillingRunActionLock.BusyException();
        doThrow(busy).when(billingRunActionLock).export(any(), any());
        doThrow(busy).when(billingRunActionLock).delete(any(), any());
        doThrow(busy).when(billingRunActionLock).mailRun(any(), any());

        for (String path : List.of("/{id}/billingDocuments/xlsx", "/{id}/billingDocuments/archive",
                "/{id}/billingDocuments/sendmail")) {
            mvc.perform(row(HttpMethod.GET, path).request(OWN, OWN, TestTokens.admin()))
                    .andExpect(status().isConflict())
                    // the web shows the field "error" (base.service.ts handleErrors)
                    .andExpect(jsonPath("$.error").value(BillingRunActionLock.BUSY_MESSAGE))
                    .andExpect(jsonPath("$.httpStatus").value(409));
        }
        mvc.perform(row(HttpMethod.DELETE, "/{id}").request(OWN, OWN, TestTokens.admin()))
                .andExpect(status().isConflict());
        verify(billingRunService, never()).delete(any());
    }

    /** known-errors #22: a run that may not be deleted is 409, not the 500 of the foreign key. */
    @Test
    void aRunThatMayNotBeDeletedIsRefusedWith409() throws Exception {
        stubRecordsOf(OWN);
        doThrow(new BillingRunService.RunNotDeletableException()).when(billingRunService).delete(ID);

        mvc.perform(row(HttpMethod.DELETE, "/{id}").request(OWN, OWN, TestTokens.admin()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value(BillingRunService.RunNotDeletableException.MESSAGE))
                .andExpect(jsonPath("$.httpStatus").value(409));
    }

    @Test
    void deleteRemovesTheRun() throws Exception {
        stubRecordsOf(OWN);
        mvc.perform(row(HttpMethod.DELETE, "/{id}").request(OWN, OWN, TestTokens.admin()))
                .andExpect(status().isNoContent());
        verify(billingRunService).delete(ID);
    }
}
