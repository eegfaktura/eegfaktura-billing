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
import org.vfeeg.eegfaktura.billing.domain.MailOutcome;
import org.vfeeg.eegfaktura.billing.repos.BillingConfigRepository;
import org.vfeeg.eegfaktura.billing.repos.BillingDocumentFileRepository;
import org.vfeeg.eegfaktura.billing.repos.BillingDocumentRepository;
import org.vfeeg.eegfaktura.billing.repos.BillingRunRepository;
import org.vfeeg.eegfaktura.billing.repos.FileDataRepository;
import org.vfeeg.eegfaktura.billing.util.AppProperties;
import org.vfeeg.eegfaktura.billing.util.EmailAddressUtil;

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

    static final String NO_MAIL_DOMAIN_TEXT = "Domain nimmt keine Mails an";
    /** Length of the column {@code mail_outcome_detail}. */
    private static final int MAX_DETAIL = 1000;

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
    private final MailDomainChecker mailDomainChecker;

    public BillingDocumentMailService(final EmailService emailservice,
                                      final BillingDocumentFileRepository billingDocumentFileRepository,
                                      final FileDataRepository fileDataRepository,
                                      final AppProperties appProperties,
                                      BillingRunRepository billingRunRepository,
                                      BillingDocumentRepository billingDocumentRepository,
                                      MailTemplateService mailTemplateService,
                                      BillingConfigRepository billingConfigRepository,
                                      MailDomainChecker mailDomainChecker) {
        this.emailService = emailservice;
        this.billingDocumentFileRepository = billingDocumentFileRepository;
        this.fileDataRepository = fileDataRepository;
        this.appProperties = appProperties;
        this.billingRunRepository = billingRunRepository;
        this.billingDocumentRepository = billingDocumentRepository;
        this.mailTemplateService = mailTemplateService;
        this.billingConfigRepository = billingConfigRepository;
        this.mailDomainChecker = mailDomainChecker;
    }

    /** Result of one hand-over: the outcome and the short reason for the EEG (null without a remark). */
    private record Outcome(MailOutcome outcome, String detail) {
    }

    /**
     * What createAndSendMail reports to its caller: address parts that did not go out, and why. The parts
     * of the EEG's copy (cc) are kept apart: they belong to the run protocol only, not to the member's outcome.
     */
    private static final class Dispatch {
        final List<String> invalid = new ArrayList<>();
        final List<String> noMailDomain = new ArrayList<>();
        final List<String> ccInvalid = new ArrayList<>();
        final List<String> ccNoMailDomain = new ArrayList<>();
        boolean fellBack;

        List<String> allInvalid() {
            return concat(invalid, ccInvalid);
        }

        List<String> allNoMailDomain() {
            return concat(noMailDomain, ccNoMailDomain);
        }

        /** Both lists in order, every part once (the same part may be in the member's and in the EEG's address). */
        private static List<String> concat(List<String> first, List<String> second) {
            List<String> all = new ArrayList<>(first);
            all.addAll(second);
            return all.stream().distinct().toList();
        }

        String detail() {
            if (invalid.isEmpty() && noMailDomain.isEmpty()) {
                return null;
            }
            List<String> parts = new ArrayList<>();
            invalid.stream().distinct().forEach(part -> parts.add(part + " (ungültig)"));
            noMailDomain.stream().distinct().forEach(part -> parts.add(part + " (" + NO_MAIL_DOMAIN_TEXT + ")"));
            return "nicht versendet an: " + String.join(", ", parts);
        }
    }

    /**
     * Sends one document. Subject and text come from the EEG's mail text (or the default), with the
     * placeholder values escaped; the document PDF is always attached. Reports in the dispatch which address
     * parts were left out and whether the stored text could not be rendered and the default was sent instead.
     * Returns the outcome: NO_MAIL_DOMAIN (nothing sent, the detail lists the addresses without mail domain) or
     * INVALID_ADDRESS (nothing sent, no address in the detail) when no deliverable recipient address is left, else
     * HANDED_OVER with the detail of the parts left out. Throws only
     * for real failures.
     */
    private Outcome createAndSendMail(BillingDocument billingDocument, MailTemplateService.Prepared prepared,
                                      boolean ccToEeg, MailDomainChecker.Run domains, Dispatch dispatch) {

        try {
            // addresses first: nothing is built for a member without a deliverable address
            String to = deliverable(billingDocument.getRecipientEmail(), domains, dispatch.noMailDomain);
            if (EmailAddressUtil.normalize(to).stream().noneMatch(EmailAddressUtil::isValid)) {
                boolean anyValid = EmailAddressUtil.normalize(billingDocument.getRecipientEmail()).stream()
                        .anyMatch(EmailAddressUtil::isValid);
                return anyValid
                        ? new Outcome(MailOutcome.NO_MAIL_DOMAIN, NO_MAIL_DOMAIN_TEXT + " - Tippfehler? ("
                                + String.join(", ", dispatch.noMailDomain.stream().distinct().toList()) + ")")
                        : new Outcome(MailOutcome.INVALID_ADDRESS, "Keine gültige Empfängeradresse");
            }
            // the EEG's copy only when it switched it on (platform#252); the address on the document stays (PDF)
            String cc = ccToEeg ? deliverable(billingDocument.getIssuerMail(), domains, dispatch.ccNoMailDomain) : null;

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
                dispatch.fellBack = true;
            }

            String from = appProperties.getNoReplyTo();

            // Rejected parts are NOT a failed send — the mail went out to
            // the valid recipients. Reporting them as FEHLER would trigger
            // manual re-sends (duplicate invoices); they surface as a
            // warning in the run protocol instead.
            List<String> toParts = EmailAddressUtil.normalize(to);
            for (String rejected : emailService.sendEmail(
                    from, to, cc, mail.subject(), mail.html(), mail.inlineImages(), attachments)) {
                // sendEmail reports the parts of to and cc together
                (toParts.contains(rejected) ? dispatch.invalid : dispatch.ccInvalid).add(rejected);
            }
            return new Outcome(MailOutcome.HANDED_OVER, dispatch.detail());
        } catch (Exception e) {
            // no address and no cause message here: SMTP errors name the recipient (never-log list); the cause stays
            throw new RuntimeException("Mailversand fuer Beleg " + billingDocument.getId() + " fehlgeschlagen", e);
        }

    }

    /**
     * The ';'-separated list without the valid addresses whose domain surely takes no mail (collected in the
     * given list); invalid parts stay, the mail sender reports them.
     */
    private static String deliverable(String raw, MailDomainChecker.Run domains, List<String> noMailDomain) {
        List<String> keep = new ArrayList<>();
        for (String part : EmailAddressUtil.normalize(raw)) {
            if (!EmailAddressUtil.isValid(part) || domains.acceptsMail(part)) {
                keep.add(part);
            } else {
                noMailDomain.add(part);
            }
        }
        return String.join(";", keep);
    }

    /** Short reason of a failed hand-over for the EEG: no SMTP text (it names the recipient), no stack. */
    private static String failureDetail(Exception e) {
        return isSmtpFailure(e) ? "Übergabe an den Mailserver fehlgeschlagen" : "Mail konnte nicht erstellt werden";
    }

    /** True if the exception or one of its causes is a mail transport error (it names the recipient). */
    private static boolean isSmtpFailure(Throwable e) {
        return smtpFailure(e) != null;
    }

    /** The first mail transport error of the cause chain (starting with the exception itself), else null. */
    private static Throwable smtpFailure(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof MessagingException || t instanceof MailException) {
                return t;
            }
        }
        return null;
    }

    private void recordOutcome(BillingDocument billingDocument, Outcome outcome) {
        billingDocumentRepository.updateMailOutcome(billingDocument.getId(), outcome.outcome(), OffsetDateTime.now(),
                outcome.detail() == null || outcome.detail().length() <= MAX_DETAIL ? outcome.detail()
                        : outcome.detail().substring(0, MAX_DETAIL));
    }

    /**
     * One ERROR per failed mail. An SMTP error names the recipient: the one found in the cause chain is logged with its
     * type and message, without the stack trace (which repeats it); the log formatter masks the address. Any other
     * failure (NPE, Jasper, ...) keeps the stack.
     */
    private static void logSendFailure(BillingDocument billingDocument, Exception e) {
        Throwable cause = e.getCause() != null ? e.getCause() : e;
        Throwable smtp = smtpFailure(cause);
        if (smtp != null) {
            log.atError().addKeyValue("error.type", smtp.getClass().getName())
                    .log("Failed to send mail (billingDocumentId={}): {}", billingDocument.getId(),
                            smtp.getMessage());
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
        MailDomainChecker.Run domains = null;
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
            // one DNS question per domain and run; the self-test decides whether the check counts in this run
            domains = mailDomainChecker.begin();
            for(BillingDocument billingDocument : billingDocuments) {
                Outcome outcome;
                try {
                    Dispatch dispatch = new Dispatch();
                    outcome = createAndSendMail(billingDocument, prepared, ccToEeg, domains, dispatch);
                    if (outcome.outcome() == MailOutcome.HANDED_OVER) {
                        if (dispatch.fellBack && !templateFallbackNoted) {
                            sendProtocolStringBuilder.append(TEMPLATE_FALLBACK_NOTE);
                            templateFallbackNoted = true;
                        }
                        sent++;
                        sendProtocolStringBuilder.append(billingDocument.getRecipientEmail()).append(" OK");
                        if (!dispatch.allInvalid().isEmpty()) {
                            // Delivered, but some address parts (e.g. an invalid cc)
                            // were dropped — warn without flagging the send as failed.
                            sendProtocolStringBuilder.append(" (nicht zugestellt an ungültige Adresse: ")
                                    .append(String.join(";", dispatch.allInvalid())).append(")");
                        }
                        if (!dispatch.allNoMailDomain().isEmpty()) {
                            sendProtocolStringBuilder.append(" (nicht zugestellt, ").append(NO_MAIL_DOMAIN_TEXT)
                                    .append(": ").append(String.join(";", dispatch.allNoMailDomain())).append(")");
                        }
                        sendProtocolStringBuilder.append(",");
                    } else {
                        log.warn("Mail not sent (billingDocumentId={}, outcome={})", billingDocument.getId(),
                                outcome.outcome());
                        appendFailureLine(sendProtocolStringBuilder, billingDocument);
                    }
                } catch (Exception e) {
                    logSendFailure(billingDocument, e);
                    outcome = new Outcome(MailOutcome.FAILED, failureDetail(e));
                    appendFailureLine(sendProtocolStringBuilder, billingDocument);
                }
                try {
                    recordOutcome(billingDocument, outcome);
                } catch (RuntimeException e) {
                    // the mail is out (or not) either way: a failed write must not stop the other members' mails
                    log.warn("Mail outcome not stored (billingDocumentId={}): {}", billingDocument.getId(),
                            e.getClass().getName());
                }
            }
            // the check may have stopped during the run (DNS time budget)
            billingRun.setMailDomainCheck(domains.mode());
            return finishMailRun(billingRun, sent > 0 || nothingToSend, templateFallbackNoted,
                    sendProtocolStringBuilder);
        } catch (RuntimeException | Error e) {
            sendProtocolStringBuilder.append(ABORTED_NOTE);
            try {
                if (domains != null) {
                    billingRun.setMailDomainCheck(domains.mode());
                }
                finishMailRun(billingRun, sent > 0 || nothingToSend, templateFallbackNoted, sendProtocolStringBuilder);
            } catch (RuntimeException statusNotSaved) {
                e.addSuppressed(statusNotSaved);
            }
            throw e;
        }
    }

    /**
     * Identify the member behind the failed address — with a blank/garbage address the bare e-mail ("  FEHLER") is
     * impossible to attribute for the tenant admin.
     */
    private static void appendFailureLine(StringBuilder protocol, BillingDocument billingDocument) {
        protocol.append(billingDocument.getRecipientEmail())
                .append(" (MitgliedsNr ").append(Objects.toString(billingDocument.getRecipientParticipantNumber(), "-"))
                .append(", ").append(Objects.toString(billingDocument.getRecipientName(), "-")).append(")")
                .append(" FEHLER,");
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
