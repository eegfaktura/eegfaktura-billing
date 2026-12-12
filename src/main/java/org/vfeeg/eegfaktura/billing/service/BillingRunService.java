package org.vfeeg.eegfaktura.billing.service;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.transaction.Transactional;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.vfeeg.eegfaktura.billing.domain.BillingRun;
import org.vfeeg.eegfaktura.billing.domain.BillingRunStatus;
import org.vfeeg.eegfaktura.billing.domain.MailOutcome;
import org.vfeeg.eegfaktura.billing.model.BillingRunDTO;
import org.vfeeg.eegfaktura.billing.model.MailReportDTO;
import org.vfeeg.eegfaktura.billing.model.SettlementState;
import org.vfeeg.eegfaktura.billing.repos.BillingDocumentFileRepository;
import org.vfeeg.eegfaktura.billing.repos.BillingDocumentItemRepository;
import org.vfeeg.eegfaktura.billing.repos.BillingDocumentRepository;
import org.vfeeg.eegfaktura.billing.repos.BillingRunRepository;
import org.vfeeg.eegfaktura.billing.repos.FileDataRepository;
import org.vfeeg.eegfaktura.billing.util.NotFoundException;


@Service
@Transactional

public class BillingRunService {

    /** 409: the run holds final documents or is being calculated. */
    public static class RunNotDeletableException extends ResponseStatusException {
        public static final String MESSAGE = "Dieser Abrechnungslauf kann nicht gelöscht werden: er läuft gerade"
                + " oder enthält endgültige Belege.";

        public RunNotDeletableException() { super(HttpStatus.CONFLICT, MESSAGE); }
    }

    /** Most send reports the endpoint returns. */
    static final int MAIL_REPORTS = 20;

    /** Document number of an INFO document, also in a preview: no number that was issued. */
    private static final String NO_NUMBER = "-";

    private final BillingRunRepository billingRunRepository;
    private final BillingDocumentRepository billingDocumentRepository;
    private final BillingDocumentItemRepository billingDocumentItemRepository;
    private final BillingDocumentFileRepository billingDocumentFileRepository;
    private final FileDataRepository fileDataRepository;

    public BillingRunService(final BillingRunRepository billingRunRepository,
                             final BillingDocumentRepository billingDocumentRepository,
                             final BillingDocumentItemRepository billingDocumentItemRepository,
                             final BillingDocumentFileRepository billingDocumentFileRepository,
                             final FileDataRepository fileDataRepository) {
        this.billingRunRepository = billingRunRepository;
        this.billingDocumentRepository = billingDocumentRepository;
        this.billingDocumentItemRepository = billingDocumentItemRepository;
        this.billingDocumentFileRepository = billingDocumentFileRepository;
        this.fileDataRepository = fileDataRepository;
    }

    public List<BillingRunDTO> findByTenantIdAndClearingPeriodTypeAndClearingPeriodIdentifier(
            String tenantId, String clearingPeriodType, String clearingPeriodIdentifier) {

        final List<BillingRun> billingRuns = billingRunRepository.
                findByTenantIdAndClearingPeriodTypeAndClearingPeriodIdentifier(
                        tenantId, clearingPeriodType, clearingPeriodIdentifier
                );
        return billingRuns.stream()
                .map((billingRun) -> mapToDTO(billingRun, new BillingRunDTO()))
                .toList();
    }

    /**
     * Final periods (DONE with documents, the same runs {@code BillingService#refuseOverlappingFinalRun} counts) and
     * running periods of the community; the tenant is compared case-insensitively.
     */
    public SettlementState findSettlementState(final String tenantId) {
        final SettlementState state = new SettlementState();
        state.setFinalPeriods(periods(billingRunRepository.findFinalRunsWithDocuments(tenantId)));
        state.setRunningPeriods(periods(
                billingRunRepository.findByTenantIdIgnoreCaseAndRunStatus(tenantId, BillingRunStatus.RUNNING)));
        return state;
    }

    /**
     * Send reports of the community, newest mail run first, at most {@link #MAIL_REPORTS}: the runs with at least one
     * stored outcome. {@code problems} are the documents that were not handed over plus those handed over with address
     * parts left out.
     */
    public List<MailReportDTO> findMailReports(final String tenantId) {
        final List<BillingRun> runs = billingRunRepository.findMailReportRuns(tenantId,
                PageRequest.of(0, MAIL_REPORTS));
        return toMailReports(runs);
    }

    /**
     * The send report of one run, the same entry as in {@link #findMailReports}; {@link NotFoundException} when no
     * document of the run has an outcome. The caller checks the tenant.
     */
    public MailReportDTO findMailReport(final UUID billingRunId) {
        final BillingRun run = billingRunRepository.findMailReportRun(billingRunId)
                .orElseThrow(NotFoundException::new);
        return toMailReports(List.of(run)).get(0);
    }

    private List<MailReportDTO> toMailReports(final List<BillingRun> runs) {
        if (runs.isEmpty()) {
            return List.of();
        }
        final List<UUID> runIds = runs.stream().map(BillingRun::getId).toList();
        final Map<UUID, List<BillingDocumentRepository.MailOutcomeCount>> countsByRun = billingDocumentRepository
                .countMailOutcomes(runIds).stream()
                .collect(Collectors.groupingBy(BillingDocumentRepository.MailOutcomeCount::getBillingRunId));
        final Map<UUID, List<BillingDocumentRepository.MailProblemRow>> problemsByRun = billingDocumentRepository
                .findMailProblems(runIds).stream()
                .collect(Collectors.groupingBy(BillingDocumentRepository.MailProblemRow::getBillingRunId));
        return runs.stream().map(run -> {
            final List<BillingDocumentRepository.MailOutcomeCount> counts =
                    countsByRun.getOrDefault(run.getId(), List.of());
            final List<MailReportDTO.Problem> problems = problemsByRun.getOrDefault(run.getId(), List.of()).stream()
                    .sorted(Comparator.comparing(BillingDocumentRepository.MailProblemRow::getParticipantNumber,
                                    Comparator.nullsLast(Comparator.naturalOrder()))
                            .thenComparing(BillingDocumentRepository.MailProblemRow::getName,
                                    Comparator.nullsLast(Comparator.naturalOrder())))
                    .map(d -> new MailReportDTO.Problem(d.getParticipantNumber(), d.getName(), d.getEmail(),
                            d.getMailOutcome().name(), d.getDetail()))
                    .toList();
            return new MailReportDTO(run.getId(), run.getClearingPeriodType(), run.getClearingPeriodIdentifier(),
                    run.getMailStatus(), run.getMailStatusDateTime(),
                    run.getMailDomainCheck() == null ? null : run.getMailDomainCheck().name(),
                    (int) counts.stream().mapToLong(BillingDocumentRepository.MailOutcomeCount::getDocuments).sum(),
                    (int) counts.stream().filter(c -> c.getMailOutcome() == MailOutcome.HANDED_OVER)
                            .mapToLong(BillingDocumentRepository.MailOutcomeCount::getDocuments).sum(),
                    (int) counts.stream().filter(c -> c.getMailOutcome() != null
                            && c.getMailOutcome() != MailOutcome.HANDED_OVER)
                            .mapToLong(BillingDocumentRepository.MailOutcomeCount::getDocuments).sum(),
                    problems);
        }).toList();
    }

    private static List<String> periods(final List<BillingRun> runs) {
        return runs.stream()
                .filter(run -> run.getClearingPeriodIdentifier() != null)
                .map(BillingRun::getClearingPeriodIdentifier)
                .distinct()
                .sorted()
                .toList();
    }

    public BillingRunDTO get(final UUID id) {
        return billingRunRepository.findById(id)
                .map(billingRun -> mapToDTO(billingRun, new BillingRunDTO()))
                .orElseThrow(NotFoundException::new);
    }

    /**
     * Deletes a run with its preview documents (items, files, PDFs). Final documents are never deleted: a run that
     * holds them is refused (known-errors #22), as is a RUNNING one. A run without documents goes in any other
     * status (platform#189: an empty DONE run would block its period). The row lock holds a concurrent start back
     * until the deletion ended: its claim then finds no run.
     */
    public void delete(final UUID id) {
        final BillingRun billingRun = billingRunRepository.findForDeletion(id)
                .orElseThrow(NotFoundException::new);
        if (!isDeletable(billingRun)) {
            throw new RunNotDeletableException();
        }
        fileDataRepository.deleteByBillingRunId(id);
        billingDocumentFileRepository.deleteByBillingRunId(id);
        billingDocumentItemRepository.deleteByBillingRunId(id);
        billingDocumentRepository.deleteByBillingRunId(id);
        billingRunRepository.delete(billingRun);
    }

    private boolean isDeletable(final BillingRun billingRun) {
        final BillingRunStatus status = billingRun.getRunStatus();
        if (status == BillingRunStatus.RUNNING) {
            return false;
        }
        // a final number protects the document whatever the status of the run says
        if (billingDocumentRepository.existsByBillingRunIdAndDocumentNumberIsNotNullAndDocumentNumberNot(
                billingRun.getId(), NO_NUMBER)) {
            return false;
        }
        return status == BillingRunStatus.NEW || status == BillingRunStatus.FAILED
                || !billingDocumentRepository.existsByBillingRunId(billingRun.getId());
    }

    private BillingRunDTO mapToDTO(final BillingRun billingRun, final BillingRunDTO billingRunDTO) {
        billingRunDTO.setId(billingRun.getId());
        billingRunDTO.setClearingPeriodType(billingRun.getClearingPeriodType());
        billingRunDTO.setClearingPeriodIdentifier(billingRun.getClearingPeriodIdentifier());
        billingRunDTO.setTenantId(billingRun.getTenantId());
        billingRunDTO.setRunStatus(billingRun.getRunStatus());
        billingRunDTO.setRunStatusDateTime(billingRun.getRunStatusDateTime());
        billingRunDTO.setErrorSummary(billingRun.getErrorSummary());
        billingRunDTO.setMailStatus(billingRun.getMailStatus());
        billingRunDTO.setMailStatusDateTime(billingRun.getMailStatusDateTime());
        billingRunDTO.setSendMailProtocol(billingRun.getSendMailProtocol());
        billingRunDTO.setSepaStatus(billingRun.getSepaStatus());
        billingRunDTO.setSepaStatusDateTime(billingRun.getSepaStatusDateTime());
        billingRunDTO.setNumberOfInvoices(billingRun.getNumberOfInvoices());
        billingRunDTO.setNumberOfCreditNotes(billingRun.getNumberOfCreditNotes());
        // only a sent run: while a FAILED run is re-sent, the column still holds the last send's value
        billingRunDTO.setMailTemplateFallback(BillingDocumentMailService.STATUS_SENT.equals(billingRun.getMailStatus())
                && billingRun.isMailTemplateFallback());
        return billingRunDTO;
    }


}
