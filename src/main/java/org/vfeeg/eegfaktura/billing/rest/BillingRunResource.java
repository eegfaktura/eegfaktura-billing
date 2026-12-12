package org.vfeeg.eegfaktura.billing.rest;

import io.swagger.v3.oas.annotations.responses.ApiResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.vfeeg.eegfaktura.billing.model.BillingDocumentDTO;
import org.vfeeg.eegfaktura.billing.model.BillingRunDTO;
import org.vfeeg.eegfaktura.billing.model.MailReportDTO;
import org.vfeeg.eegfaktura.billing.model.ParticipantAmount;
import org.vfeeg.eegfaktura.billing.model.SettlementState;
import org.vfeeg.eegfaktura.billing.security.TenantContext;
import org.vfeeg.eegfaktura.billing.service.*;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping(value = "/api/billingRuns", produces = MediaType.APPLICATION_JSON_VALUE)
@Slf4j
public class BillingRunResource {

    private final BillingRunService billingRunService;
    private final BillingDocumentService billingDocumentService;
    private final BillingDocumentXlsxService billingDocumentXlsxService;
    private final BillingDocumentArchiveService billingDocumentArchiveService;
    private final BillingDocumentMailService billingDocumentMailService;
    private final ParticipantAmountService participantAmountService;
    private final BillingRunActionLock billingRunActionLock;

    public BillingRunResource(final BillingRunService billingRunService,
                              final BillingDocumentService billingDocumentService,
                              final BillingDocumentXlsxService billingDocumentXlsxService,
                              final BillingDocumentArchiveService billingDocumentArchiveService,
                              final BillingDocumentMailService billingDocumentMailService,
                              final ParticipantAmountService participantAmountService,
                              final BillingRunActionLock billingRunActionLock
    ) {
        this.billingRunService = billingRunService;
        this.billingDocumentService = billingDocumentService;
        this.billingDocumentXlsxService = billingDocumentXlsxService;
        this.billingDocumentArchiveService = billingDocumentArchiveService;
        this.billingDocumentMailService = billingDocumentMailService;
        this.participantAmountService = participantAmountService;
        this.billingRunActionLock = billingRunActionLock;
    }

    @GetMapping("/{tenantId}/{clearingPeriodType}/{clearingPeriodIdentifier}")
    public ResponseEntity<List<BillingRunDTO>> getAllBillingRuns(
            @PathVariable(name = "tenantId") final String tenantId,
            @PathVariable(name = "clearingPeriodType") final String clearingPeriodType,
            @PathVariable(name = "clearingPeriodIdentifier") final String clearingPeriodIdentifier) {
        TenantContext.validateTenant(tenantId);
        return ResponseEntity.ok(billingRunService.findByTenantIdAndClearingPeriodTypeAndClearingPeriodIdentifier(
                tenantId, clearingPeriodType, clearingPeriodIdentifier
        ));
    }

    /** Final and running periods of the community for the change of the settlement interval (platform#230). */
    @GetMapping("/tenant/{tenantId}/settlementState")
    public ResponseEntity<SettlementState> getSettlementState(
            @PathVariable(name = "tenantId") final String tenantId) {
        TenantContext.validateTenant(tenantId);
        return ResponseEntity.ok(billingRunService.findSettlementState(tenantId));
    }

    /** Send reports of the community's last mail runs (platform#252 stage 1), newest first. */
    @GetMapping("/tenant/{tenantId}/mailReports")
    public ResponseEntity<List<MailReportDTO>> getMailReports(
            @PathVariable(name = "tenantId") final String tenantId) {
        TenantContext.validateTenant(tenantId);
        return ResponseEntity.ok(billingRunService.findMailReports(tenantId));
    }

    @GetMapping("/{id}")
    public ResponseEntity<BillingRunDTO> getBillingRun(@PathVariable(name = "id") final UUID id) {
        return ResponseEntity.ok(ownedRun(id));
    }

    /** Send report of one run (platform#309): the entry of {@code mailReports}; 404 when the run has none or does not exist. */
    @GetMapping("/{id}/mailReport")
    public ResponseEntity<MailReportDTO> getMailReport(@PathVariable(name = "id") final UUID id) {
        ownedRun(id);
        return ResponseEntity.ok(billingRunService.findMailReport(id));
    }

    @GetMapping("/{id}/participantAmounts")
    public ResponseEntity<List<ParticipantAmount>> getParticipantAmountsByBillingRunId(
            @PathVariable(name = "id") final UUID id) {
        ownedRun(id);
        return ResponseEntity.ok(participantAmountService.getParticipantAmountsByBillingRunId(id));
    }

    @GetMapping("/{id}/billingDocuments")
    public ResponseEntity<List<BillingDocumentDTO>> getBillingDocumentsByBillingRunId(
            @PathVariable(name = "id") final UUID id) {
        ownedRun(id);
        return ResponseEntity.ok(billingDocumentService.findByBillingRunId(id));
    }

    @GetMapping("/{id}/billingDocuments/xlsx")
    public ResponseEntity<ByteArrayResource> exportBillingDocumentsXlsx(
            @PathVariable(name = "id") final UUID id) throws IOException {
        BillingRunDTO billingRunDTO = ownedRun(id);

        return billingRunActionLock.export(id, () -> attachment("application/octet-stream",
                "abrechnung_" + billingRunDTO.getClearingPeriodIdentifier() + "_export.xlsx",
                billingDocumentXlsxService.createXlsx(billingRunDTO.getId())));

    }

    @GetMapping("/{id}/billingDocuments/archive")
    public ResponseEntity<ByteArrayResource> exportBillingDocumentsArchive(
            @PathVariable(name = "id") final UUID id) throws IOException {

        BillingRunDTO billingRunDTO = ownedRun(id);

        return billingRunActionLock.export(id, () -> attachment("application/zip",
                "abrechnung_" + billingRunDTO.getClearingPeriodIdentifier() + "_export.zip",
                billingDocumentArchiveService.createArchive(id)));
    }

    @GetMapping("/{id}/billingDocuments/sendmail")
    public ResponseEntity<String> sendAllBillingDocuments(
            @PathVariable(name = "id") final UUID id) throws IOException {
        ownedRun(id);

        // eigene Verbindung fuer die Sperre: der Mailversand schreibt seinen Status schrittweise (kein Gesamt-Rollback)
        return billingRunActionLock.mailRun(id, () -> {
                try {
                    String sendProtocol = billingDocumentMailService.sendAllBillingDocuments(id);
                    return new ResponseEntity<>(sendProtocol, HttpStatus.OK);
                } catch (Exception e) {
                    return new ResponseEntity<>(e.getMessage(), HttpStatus.INTERNAL_SERVER_ERROR);
                }
        });

    }

    @DeleteMapping("/{id}")
    @ApiResponse(responseCode = "204")
    public ResponseEntity<Void> deleteBillingRun(@PathVariable(name = "id") final UUID id) throws IOException {
        ownedRun(id);

        billingRunActionLock.delete(id, () -> {
                billingRunService.delete(id);
                return null;
        });
        return ResponseEntity.noContent().build();

    }

    /** The run of the id, after the bearer's tenant was checked against the run's tenant. */
    private BillingRunDTO ownedRun(final UUID id) {
        BillingRunDTO billingRunDTO = billingRunService.get(id);
        TenantContext.validateTenant(billingRunDTO.getTenantId());
        return billingRunDTO;
    }

    private static ResponseEntity<ByteArrayResource> attachment(final String contentType, final String filename,
                                                                final byte[] content) {
        ByteArrayResource resource = new ByteArrayResource(content);
        return ResponseEntity.ok()
                .contentType(MediaType.valueOf(contentType))
                .contentLength(resource.contentLength())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename).build().toString())
                .body(resource);
    }

}
