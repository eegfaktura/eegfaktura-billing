package org.vfeeg.eegfaktura.billing.service;

import jakarta.mail.MessagingException;
import jakarta.persistence.EntityNotFoundException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.MailException;
import org.springframework.stereotype.Service;
import org.vfeeg.eegfaktura.billing.domain.BillingConfig;
import org.vfeeg.eegfaktura.billing.domain.BillingDocument;
import org.vfeeg.eegfaktura.billing.domain.BillingDocumentFile;
import org.vfeeg.eegfaktura.billing.domain.BillingRun;
import org.vfeeg.eegfaktura.billing.domain.BillingRunStatus;
import org.vfeeg.eegfaktura.billing.domain.FileData;
import org.vfeeg.eegfaktura.billing.repos.BillingConfigRepository;
import org.vfeeg.eegfaktura.billing.repos.BillingDocumentFileRepository;
import org.vfeeg.eegfaktura.billing.repos.BillingDocumentRepository;
import org.vfeeg.eegfaktura.billing.repos.BillingRunRepository;
import org.vfeeg.eegfaktura.billing.repos.FileDataRepository;
import org.vfeeg.eegfaktura.billing.util.AppProperties;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
@Slf4j
public class BillingDocumentMailService {

    /**
     * Run protocol note when the EEG's mail text could not be used (concept: default + notice); the run also gets
     * {@code mail_template_fallback}. Flyway {@code V1_22} set that column from this wording in stored protocols.
     */
    static final String TEMPLATE_FALLBACK_NOTE = "HINWEIS: Die angepasste E-Mail-Vorlage konnte nicht verwendet "
            + "werden, es wurde der Standardtext versendet. ";
    /** Reason when a run that is not final is to be mailed, followed by its status. */
    static final String ONLY_FINAL_RUN_TEXT = "Nur eine endgueltige Abrechnung wird versendet, Status = ";
    /** Run protocol note when the mail run ended on an exception instead of a result. */
    static final String ABORTED_NOTE = "ABBRUCH: Der Mailversand wurde wegen eines Fehlers beendet. ";

    static final String STATUS_IN_PROGRESS = "IN PROGRESS";
    /** At least one mail went out, or there was nothing to send; failures are in the run protocol. */
    static final String STATUS_SENT = "SENT";
    /** No send reported success although there were documents. Unlike the others it allows a further mail run. */
    static final String STATUS_FAILED = "FAILED";

    private final EmailService emailService;
    private final BillingDocumentFileRepository billingDocumentFileRepository;
    private final FileDataRepository fileDataRepository;
    private final AppProperties appProperties;
    private final BillingRunRepository billingRunRepository;
    private final BillingDocumentRepository billingDocumentRepository;
    private final MailTemplateService mailTemplateService;
    private final BillingConfigRepository billingConfigRepository;

    public BillingDocumentMailService(final EmailService emailservice,
                                      final BillingDocumentFileRepository billingDocumentFileRepository,
                                      final FileDataRepository fileDataRepository,
                                      final AppProperties appProperties,
                                      BillingRunRepository billingRunRepository,
                                      BillingDocumentRepository billingDocumentRepository,
                                      MailTemplateService mailTemplateService,
                                      BillingConfigRepository billingConfigRepository) {
        this.emailService = emailservice;
        this.billingDocumentFileRepository = billingDocumentFileRepository;
        this.fileDataRepository = fileDataRepository;
        this.appProperties = appProperties;
        this.billingRunRepository = billingRunRepository;
        this.billingDocumentRepository = billingDocumentRepository;
        this.mailTemplateService = mailTemplateService;
        this.billingConfigRepository = billingConfigRepository;
    }

    /**
     * Sends one document. Subject and text come from the EEG's mail text (or the default), with the
     * placeholder values escaped; the document PDF is always attached. Returns true if the stored
     * text could not be rendered for this document and the default was sent instead.
     */
    private boolean createAndSendMail(BillingDocument billingDocument, MailTemplateService.Prepared prepared,
                                      boolean ccToEeg, List<String> rejected) {

        try {
            List<BillingDocumentFile> billingDocumentFiles = billingDocumentFileRepository.findByBillingDocumentId(
                    billingDocument.getId()
            );
            if (billingDocumentFiles.isEmpty()) {
                throw new RuntimeException("BillingDocumentFile not found for billingDocumentId ="
                        +billingDocument.getId());
            }
            FileData fileData = fileDataRepository
                    .findById(billingDocumentFiles.get(0).getFileDataId())
                    .orElseThrow(() -> new EntityNotFoundException(
                            billingDocumentFiles.get(0).getFileDataId().toString()));

            Map<String, byte[]> attachments = new HashMap<>();
            attachments.put(fileData.getName(), fileData.getData());

            Map<String, String> values = MailTemplateService.values(billingDocument);
            MailTemplateService.RenderedMail mail;
            boolean fellBack = false;
            try {
                mail = mailTemplateService.render(prepared, values, true);
            } catch (RuntimeException e) {
                if (!prepared.customized()) {
                    throw e;
                }
                // a member never gets a broken or no mail because of an EEG text
                log.warn("Stored mail text not renderable for document {}, sending the default: {}",
                        billingDocument.getId(), e.getMessage());
                mail = mailTemplateService.renderDefault(values);
                fellBack = true;
            }

            String to = billingDocument.getRecipientEmail();
            // the EEG's copy only when it switched it on (platform#252); the address on the document stays (PDF)
            String cc = ccToEeg ? billingDocument.getIssuerMail() : null;
            String from = appProperties.getNoReplyTo();

            // Rejected parts are NOT a failed send — the mail went out to
            // the valid recipients. Reporting them as FEHLER would trigger
            // manual re-sends (duplicate invoices); they surface as a
            // warning in the run protocol instead.
            rejected.addAll(emailService.sendEmail(
                    from, to, cc, mail.subject(), mail.html(), mail.inlineImages(), attachments));
            return fellBack;
        } catch (Exception e) {
            // no address and no cause message here: SMTP errors name the recipient (never-log list); the cause stays
            throw new RuntimeException("Mailversand fuer Beleg " + billingDocument.getId() + " fehlgeschlagen", e);
        }

    }

    /**
     * One ERROR per failed mail with the root cause's type. An SMTP error names the recipient: its message is logged
     * without the stack trace (which repeats it), the log formatter masks the address; any other failure (NPE, Jasper,
     * ...) keeps the stack.
     */
    private static void logSendFailure(BillingDocument billingDocument, Exception e) {
        Throwable cause = e.getCause() != null ? e.getCause() : e;
        if (cause instanceof MessagingException || cause instanceof MailException) {
            log.atError().addKeyValue("error.type", cause.getClass().getName())
                    .log("Failed to send mail (billingDocumentId={}): {}", billingDocument.getId(),
                            cause.getMessage());
        } else {
            log.error("Failed to send mail (billingDocumentId={})", billingDocument.getId(), cause);
        }
    }

    public String sendAllBillingDocuments(UUID billingRunId) {
        BillingRun billingRun = billingRunRepository
                .findById(billingRunId)
                        .orElseThrow(() -> new EntityNotFoundException(billingRunId.toString()));

        // only a final run is mailed: a preview (NEW), a running or failed run never (platform#255; before, a direct
        // call could mail preview PDFs, the web UI offers sending for DONE runs only)
        if (billingRun.getRunStatus() != BillingRunStatus.DONE) {
            throw mailRunNotPossible(billingRun, ONLY_FINAL_RUN_TEXT + billingRun.getRunStatus());
        }
        var mailStatus = billingRun.getMailStatus();
        if (mailStatus!=null && !mailStatus.isEmpty() && !STATUS_FAILED.equals(mailStatus)) {
            throw mailRunNotPossible(billingRun, "Status = " + mailStatus);
        }
        // two simultaneous calls both pass the check above: only the claim has one winner (known-errors #18)
        if (billingRunRepository.claimMailRun(billingRunId, STATUS_IN_PROGRESS) == 0) {
            throw mailRunNotPossible(billingRun, "Ein anderer Versand hat ihn gerade begonnen");
        }

        StringBuilder sendProtocolStringBuilder = new StringBuilder();
        sendProtocolStringBuilder.append("Send mail start at ")
                .append(OffsetDateTime.now())
                .append(": ");
        int sent = 0;
        boolean nothingToSend = false;
        boolean templateFallbackNoted = false;
        try {
            List<BillingDocument> billingDocuments = billingDocumentRepository.findByBillingRunId(billingRunId);
            nothingToSend = billingDocuments.isEmpty();
            // the EEG's mail text is loaded once per run (also: a change during the run does not apply)
            MailTemplateService.Prepared prepared = mailTemplateService.prepareForSend(billingRun.getTenantId());
            if (prepared.failure() != null) {
                sendProtocolStringBuilder.append(TEMPLATE_FALLBACK_NOTE);
                templateFallbackNoted = true;
            }
            // like the mail text: read once per run at send time, a change during the run does not apply
            boolean ccToEeg = billingConfigRepository.findFirstByTenantIdIgnoreCase(billingRun.getTenantId())
                    .map(BillingConfig::isCcToEeg).orElse(false);
            for(BillingDocument billingDocument : billingDocuments) {
                try {
                    List<String> rejected = new ArrayList<>();
                    if (createAndSendMail(billingDocument, prepared, ccToEeg, rejected) && !templateFallbackNoted) {
                        sendProtocolStringBuilder.append(TEMPLATE_FALLBACK_NOTE);
                        templateFallbackNoted = true;
                    }
                    sent++;
                    sendProtocolStringBuilder.append(billingDocument.getRecipientEmail()).append(" OK");
                    if (!rejected.isEmpty()) {
                        // Delivered, but some address parts (e.g. an invalid cc)
                        // were dropped — warn without flagging the send as failed.
                        sendProtocolStringBuilder.append(" (nicht zugestellt an ungültige Adresse: ")
                                .append(String.join(";", rejected)).append(")");
                    }
                    sendProtocolStringBuilder.append(",");
                } catch (Exception e) {
                    logSendFailure(billingDocument, e);
                    // Identify the member behind the failed address — with a
                    // blank/garbage address the bare e-mail ("  FEHLER") is
                    // impossible to attribute for the tenant admin.
                    sendProtocolStringBuilder.append(billingDocument.getRecipientEmail())
                            .append(" (MitgliedsNr ").append(Objects.toString(billingDocument.getRecipientParticipantNumber(), "-"))
                            .append(", ").append(Objects.toString(billingDocument.getRecipientName(), "-")).append(")")
                            .append(" FEHLER,");
                }
            }
            return finishMailRun(billingRun, sent > 0 || nothingToSend, templateFallbackNoted,
                    sendProtocolStringBuilder);
        } catch (RuntimeException | Error e) {
            sendProtocolStringBuilder.append(ABORTED_NOTE);
            try {
                finishMailRun(billingRun, sent > 0 || nothingToSend, templateFallbackNoted, sendProtocolStringBuilder);
            } catch (RuntimeException statusNotSaved) {
                e.addSuppressed(statusNotSaved);
            }
            throw e;
        }
    }

    private static RuntimeException mailRunNotPossible(BillingRun billingRun, String reason) {
        return new RuntimeException("Mailversand fuer " + billingRun.getClearingPeriodIdentifier() + " ("
                + billingRun.getId() + ") nicht moeglich. " + reason);
    }

    /** Writes the final status and the protocol; the run never ends "IN PROGRESS" while the database answers. */
    private String finishMailRun(BillingRun billingRun, boolean sent, boolean templateFallback,
                                 StringBuilder sendProtocolStringBuilder) {
        billingRun.setMailStatus(sent ? STATUS_SENT : STATUS_FAILED);
        billingRun.setMailTemplateFallback(templateFallback);
        billingRun.setMailStatusDateTime(LocalDateTime.now());
        // not appended to the builder: a second attempt after a failed write adds its line only once
        var sendMailProtocol = sendProtocolStringBuilder + "Send mail finished at " + OffsetDateTime.now();
        billingRun.setSendMailProtocol(sendMailProtocol);
        billingRunRepository.save(billingRun);
        return sendMailProtocol;
    }

    //@TODO: Weitere Versandoption waere sendBillingDocumentsFromBillingRun (dann könnte man Sammelmails senden)
    //    Map<String[], List<BillingDocumentDTO>> participantNumbersMap = billingDocumentDTOs.stream()
    //            .collect(Collectors.groupingBy(billingDocumentDTO -> new String[] {
    //                    billingDocumentDTO.getRecipientParticipantNumber(),
    //                    billingDocumentDTO.getRecipientEmail()}));
}
