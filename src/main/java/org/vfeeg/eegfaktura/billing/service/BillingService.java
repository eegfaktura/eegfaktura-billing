package org.vfeeg.eegfaktura.billing.service;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.vfeeg.eegfaktura.billing.domain.*;
import org.vfeeg.eegfaktura.billing.logging.LogFields;
import org.vfeeg.eegfaktura.billing.model.*;
import org.vfeeg.eegfaktura.billing.repos.*;
import org.vfeeg.eegfaktura.billing.util.BigDecimalTools;
import org.vfeeg.eegfaktura.billing.util.StringTools;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.vfeeg.eegfaktura.billing.util.ClearingPeriodIdentifierTool;
import org.vfeeg.eegfaktura.billing.util.ClearingPeriodMonths;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Transactional
@Slf4j
public class BillingService {

    // Kalendertag der Gemeinschaften. Der Container laeuft ohne TZ, also in UTC: mit
    // LocalDate.now() galt ein Belegdatum "heute" zwischen 0 und 1 Uhr (Sommer: 2 Uhr)
    // Wiener Zeit als vordatiert, und zum Jahreswechsel landete ein Beleg im falschen Jahr
    // und damit im falschen Nummernkreis.
    public static final ZoneId BILLING_ZONE = ZoneId.of("Europe/Vienna");


    public static final String ZAEHLPUNKTGEBUEHR_TEXT = "Zählpunktgebühr";
    /** Text of the joining fee item when the tariff has none (the fixed text until platform#260). */
    public static final String JOINING_FEE_TEXT = "Beitrittsgebühr";
    static final String NO_ALLOCATIONS_TEXT = "Keine Energiemengen für die Abrechnung übergeben – bitte die Seite"
            + " neu laden und die Energiedaten des Zeitraums laden.";
    static final String UNKNOWN_PERIOD_TEXT = "Unbekannter Abrechnungszeitraum: endgültig abgerechnet wird"
            + " nur ein Jahr, Halbjahr, Quartal oder Monat.";
    static final String NO_MATCHING_ALLOCATIONS_TEXT = "Keine der übergebenen Energiemengen passt zu einem"
            + " Mitglied/Zählpunkt der Stammdaten – es wurde kein Beleg erstellt.";
    static final String PREVIEW_ONLY_FOR_AREA_TEXT = "Für Peer-to-Peer und Eigenversorgung erstellt eegfaktura nur"
            + " eine Vorschau, keine endgültige Abrechnung.";
    // Gemeinschaftstypen mit Vorschau, aber ohne endgueltigen Lauf (base.eeg.area; platform#229, seit platform#255)
    static final Set<String> AREAS_PREVIEW_ONLY = Set.of("P2P", "EVA");
    private final BillingMasterdataRepository billingMasterdataRepository;
    private final BillingDocumentNumberGenerator billingDocumentNumberGenerator;
    private final BillingRunRepository billingRunRepository;
    private final BillingDocumentItemRepository billingDocumentItemRepository;
    private final BillingDocumentRepository billingDocumentRepository;
    private final BillingConfigRepository billingConfigRepository;
    private final BillingDocumentFileRepository billingDocumentFileRepository;
    private final BillingPdfService billingPdfService;
    private final FileDataRepository fileDataRepository;
    private final ParticipantAmountService participantAmountService;
    private final FinalRunLock finalRunLock;
    private final JoiningFeeRecordRepository joiningFeeRecordRepository;

    public BillingService(final BillingPdfService billingPdfService,
                          final BillingMasterdataRepository billingMasterdataRepository,
                          final BillingDocumentNumberGenerator billingDocumentNumberGenerator,
                          final BillingRunRepository billingRunRepository,
                          final BillingDocumentRepository billingDocumentRepository,
                          final BillingDocumentItemRepository billingDocumentItemRepository,
                          final BillingConfigRepository billingConfigRepository,
                          final BillingDocumentFileRepository billingDocumentFileRepository,
                          final FileDataRepository fileDataRepository,
                          final ParticipantAmountService participantAmountService,
                          final FinalRunLock finalRunLock,
                          final JoiningFeeRecordRepository joiningFeeRecordRepository) {
        this.billingPdfService = billingPdfService;
        this.billingMasterdataRepository = billingMasterdataRepository;
        this.billingDocumentNumberGenerator = billingDocumentNumberGenerator;
        this.billingRunRepository = billingRunRepository;
        this.billingDocumentRepository = billingDocumentRepository;
        this.billingDocumentItemRepository = billingDocumentItemRepository;
        this.billingConfigRepository = billingConfigRepository;
        this.billingDocumentFileRepository = billingDocumentFileRepository;
        this.fileDataRepository = fileDataRepository;
        this.participantAmountService = participantAmountService;
        this.finalRunLock = finalRunLock;
        this.joiningFeeRecordRepository = joiningFeeRecordRepository;
    }

    /**
     * Annahme-Teil des Abrechnungslaufs (laeuft im Request-Thread): validiert
     * das Belegdatum, laedt oder erzeugt den BillingRun und prueft den
     * DONE/CANCELLED-Guard. Wirft bei Ablehnung - der Lauf selbst wird hier
     * noch NICHT gerechnet (siehe executeBillingRun).
     */
    @Transactional
    public BillingRun acceptBillingRun(DoBillingParams doBillingParams) {

        // Peer-to-Peer und Eigenversorgung: nur Vorschau ("Vorlage-Rechnungen"), ein endgueltiger Lauf wird
        // abgelehnt, bevor er angelegt wird (platform#229, platform#255). tenant.id kommt aus dem MDC (LogContextFilter).
        if (!doBillingParams.isPreview()) {
            Optional<String> previewOnlyArea = billingMasterdataRepository.findFirstByTenantIdIgnoreCaseAndEegAreaIn(
                    doBillingParams.getTenantId(), AREAS_PREVIEW_ONLY).map(BillingMasterdata::getEegArea);
            if (previewOnlyArea.isPresent()) {
                log.atWarn().addKeyValue(LogFields.EVENT_ACTION, "billing.run.refused")
                        .log("Final billing run refused: community type {} gets a preview only", previewOnlyArea.get());
                throw new IllegalArgumentException(PREVIEW_ONLY_FOR_AREA_TEXT);
            }
        }

        // Ohne Energiemengen gibt es nichts abzurechnen: ablehnen, bevor ein Lauf angelegt wird (platform#189)
        if (doBillingParams.getAllocations() == null || doBillingParams.getAllocations().length == 0) {
            throw new IllegalArgumentException(NO_ALLOCATIONS_TEXT);
        }

        // Pruefe das gewuenschte Belegdatum. Dieses darf nicht in die Zukunft
        // datiert werden => Fehler
        if (doBillingParams.getClearingDocumentDate()!=null
                && doBillingParams.getClearingDocumentDate().isAfter(LocalDate.now(BILLING_ZONE))) {
            throw new IllegalArgumentException(String.format("Ungültiges Belegdatum (%s): Rechnung darf nicht vordatiert werden.",
                    doBillingParams.getClearingDocumentDate()
            ));
        }

        // Hole oder erzeuge den Datensatz für den Abrechnungslauf (BillingRun)
        List<BillingRun> billingRunList = billingRunRepository.findByTenantIdAndClearingPeriodTypeAndClearingPeriodIdentifier(
                doBillingParams.getTenantId(),
                doBillingParams.getClearingPeriodType(),
                doBillingParams.getClearingPeriodIdentifier()
        );

        // Kein passender Abrechnungslauf gefunden: Neuen erstellen!
        BillingRun billingRun;
        if (billingRunList.isEmpty()) {
            refuseOverlappingFinalRun(doBillingParams);
            billingRun = new BillingRun();
            billingRun.setClearingPeriodIdentifier(doBillingParams.getClearingPeriodIdentifier());
            billingRun.setClearingPeriodType(doBillingParams.getClearingPeriodType());
            billingRun.setTenantId(doBillingParams.getTenantId());
            billingRun.setRunStatus(BillingRunStatus.NEW);
            billingRun.setRunStatusDateTime(LocalDateTime.now());
            billingRun = billingRunRepository.save(billingRun);
        } else {
            // Mehr als ein Abrechnungslauf gefunden? Dürfte nicht passieren!
            // (Seit V1_15 zusaetzlich durch Unique-Index abgesichert.)
            if (billingRunList.size() > 1) {
                throw new IllegalStateException(String.format("Mehr als ein Abrechnungslauf gefunden?! TenantId=%s," +
                                "ClearingPeriodType=%s, ClearingPeriodIdentifier=%s",
                        doBillingParams.getTenantId(),
                        doBillingParams.getClearingPeriodType(),
                        doBillingParams.getClearingPeriodIdentifier()
                ));
            }
            billingRun = billingRunList.get(0);

            // Wenn der Abrechnungslauf bereits abgeschlossen oder storniert ist, dann mit Fehler beenden
            if (billingRun.getRunStatus() == BillingRunStatus.DONE
                    || billingRun.getRunStatus() == BillingRunStatus.CANCELLED) {
                throw new BillingRunAlreadyClosedException(String.format("Abrechnungslauf bereits abgeschlossen" +
                                " oder storniert! TenantId=%s," +
                                "ClearingPeriodType=%s, ClearingPeriodIdentifier=%s",
                        doBillingParams.getTenantId(),
                        doBillingParams.getClearingPeriodType(),
                        doBillingParams.getClearingPeriodIdentifier()
                ));
            }
            refuseOverlappingFinalRun(doBillingParams);
        }
        return billingRun;
    }

    /**
     * Ein endgueltiger Lauf ueberschneidet sich nicht mit einem endgueltigen Lauf mit Belegen, egal welcher Art:
     * Maerz und 1. Quartal haetten sonst dieselbe Energie auf zwei Belegen (tracking billing 261031-mm5). Ein
     * Lauf ohne Belege (platform#189) hat nichts abgerechnet und sperrt nicht. Ein endgueltiger Lauf mit einer
     * Kennung, deren Monate unbekannt sind, wird abgelehnt: sonst liefe er an dieser Pruefung vorbei
     * (eegfaktura-dev#54 #9b). Vorschau-Laeufe pruefen nichts.
     */
    private void refuseOverlappingFinalRun(DoBillingParams doBillingParams) {
        if (doBillingParams.isPreview()) {
            return;
        }
        Optional<ClearingPeriodMonths> months = ClearingPeriodMonths.of(doBillingParams.getClearingPeriodIdentifier());
        if (months.isEmpty()) {
            throw new IllegalArgumentException(UNKNOWN_PERIOD_TEXT);
        }
        for (BillingRun run : billingRunRepository.findByTenantIdIgnoreCaseAndRunStatus(
                doBillingParams.getTenantId(), BillingRunStatus.DONE)) {
            boolean overlaps = ClearingPeriodMonths.of(run.getClearingPeriodIdentifier())
                    .filter(months.get()::overlaps).isPresent();
            if (overlaps && billingDocumentRepository.existsByBillingRunId(run.getId())) {
                throw new BillingPeriodOverlapException(String.format("Für den Zeitraum %s ist schon eine"
                                + " Abrechnung abgeschlossen. Ein weiterer Lauf würde dieselbe Energie doppelt abrechnen.",
                        ClearingPeriodIdentifierTool.asText(run.getClearingPeriodIdentifier())));
            }
        }
    }

    /** Bereits abgeschlossener/stornierter Lauf - vom Aufrufer als Konflikt zu behandeln. */
    public static class BillingRunAlreadyClosedException extends RuntimeException {
        public BillingRunAlreadyClosedException(String message) { super(message); }
    }

    /** Zeitraum ueberschneidet sich mit einem endgueltigen Lauf - ebenfalls ein Konflikt. */
    public static class BillingPeriodOverlapException extends BillingRunAlreadyClosedException {
        public BillingPeriodOverlapException(String message) { super(message); }
    }

    /** Keine uebergebene Energiemenge passt zu einem Mitglied/Zaehlpunkt - fuehrt zum Lauf-Abbruch (FAILED). */
    public static class NoMatchingAllocationsException extends RuntimeException {
        public NoMatchingAllocationsException(String message) { super(message); }
    }

    /**
     * Atomarer Status-Claim (RUNNING nur aus NEW/FAILED) - genau ein Gewinner,
     * auch bei konkurrierenden Starts ueber mehrere Replicas.
     */
    @Transactional
    public boolean claimBillingRun(UUID billingRunId) {
        return billingRunRepository.claimRun(billingRunId, LocalDateTime.now()) > 0;
    }

    /**
     * Rollback eines Claims (z.B. Executor voll): RUNNING -> vorheriger Status.
     */
    @Transactional
    public void revertBillingRunClaim(UUID billingRunId, BillingRunStatus previousStatus) {
        if (billingRunRepository.releaseClaim(billingRunId, previousStatus, null, LocalDateTime.now()) == 0) {
            log.warn("Claim-Rollback ohne Wirkung (Run {} nicht mehr RUNNING)", billingRunId);
        }
    }

    /**
     * Markiert einen laufenden Abrechnungslauf als FAILED und persistiert eine
     * kurze fachliche Fehlerzusammenfassung (keine Stacktraces).
     */
    @Transactional
    public void markBillingRunFailed(UUID billingRunId, String errorSummary) {
        if (billingRunRepository.releaseClaim(billingRunId, BillingRunStatus.FAILED, errorSummary, LocalDateTime.now()) == 0) {
            log.warn("FAILED-Markierung ohne Wirkung (Run {} nicht mehr RUNNING)", billingRunId);
        }
    }

    /**
     * Synchrone Komposition aus Annahme + Berechnung - fuer Tests und
     * interne Aufrufer. Der asynchrone Pfad laeuft ueber acceptBillingRun /
     * claimBillingRun / BillingRunLauncher.
     */
    @Transactional
    public DoBillingResults doBilling(DoBillingParams doBillingParams) {
        BillingRun billingRun = acceptBillingRun(doBillingParams);
        return executeBillingRun(billingRun.getId(), doBillingParams);
    }

    /**
     * Rechen-Teil des Abrechnungslaufs (laeuft asynchron im Launcher bzw.
     * synchron via doBilling). Exceptions propagieren - der fruehere
     * catch-all lebt jetzt im BillingRunLauncher (-> Status FAILED).
     */
    @Transactional
    public DoBillingResults executeBillingRun(UUID billingRunId, DoBillingParams doBillingParams) {

        // Endgueltige Laeufe einer Gemeinschaft einzeln (Beitrittsgebuehr hoechstens einmal): ein zweiter
        // endet sofort (Entscheidung 28.10.2026); als erster Schritt, Vorschau-Laeufe sperren nicht
        if (!doBillingParams.isPreview()) {
            finalRunLock.lock(doBillingParams.getTenantId());
        }
        // unter der Sperre wiederholt: die Pruefung bei der Annahme kann ein paralleler Lauf ueberholen
        refuseOverlappingFinalRun(doBillingParams);

        DoBillingResults doBillingResults = new DoBillingResults();

        BillingRun billingRun = billingRunRepository.findById(billingRunId)
                .orElseThrow(() -> new IllegalStateException("Abrechnungslauf nicht gefunden: " + billingRunId));

        {
            // Hole Abrechnungsrelevante Daten zu EEG, Teilnehmer, Zählpunkt und Tarif
            List<BillingMasterdata> billingMasterdataList = billingMasterdataRepository
                    .findByTenantId(doBillingParams.getTenantId());

            // Hole Abrechnungseinstellungen für die EEG (tenant)
            Optional<BillingConfig> billingConfig = billingConfigRepository.findFirstByTenantId(doBillingParams.getTenantId());
            if (billingConfig.isEmpty()) {
                billingConfig = Optional.of(BillingConfigService.DEFAULT);
            }
            doBillingParams.setBillingConfig(billingConfig.get());

            // Vor der (Neu-)Berechnung loeschen wir ggf. zuvor erstellte
            // Abrechnungsdokumente (Preview-Wiederholung oder FAILED-Neustart)
            fileDataRepository.deleteByBillingRunId(billingRun.getId());
            billingDocumentFileRepository.deleteByBillingRunId(billingRun.getId());
            billingDocumentItemRepository.deleteByBillingRunId(billingRun.getId());
            billingDocumentRepository.deleteByBillingRunId(billingRun.getId());

            // Aus den Daten des Eingangsparameters erstellen wir eine Map aus dem Tupel
            // Teilnehmer/Zaehlpunkt (key) mit ihren zugehoerigen Verbrauchs/Erzeugerdaten (value).
            // Seit ZVT traegt die Allocation neben allocationKWh optional buckets/timeWindows.
            Map<String, Allocation> allocationMap = Arrays.stream(doBillingParams.getAllocations())
                    .collect(Collectors.toMap(
                            allocation -> allocation.getParticipantId()+"@"+allocation.getMeteringPoint(),
                            allocation -> allocation));

            // Weiters erstellen wir eine Map mit den Teilnehmern (key) und deren Zaehlpunkten (value)
            Map<String, List<BillingMasterdata>> participantsWithAllocationsMap = billingMasterdataList.stream()
                    .filter(e -> allocationMap.containsKey(e.getParticipantId()+"@"+e.getMeteringPointId()))
                    .collect(Collectors.groupingBy(BillingMasterdata::getParticipantId));

            // Keine Menge passt zu den Stammdaten: kein Beleg - der Lauf endet FAILED statt DONE (platform#189)
            if (participantsWithAllocationsMap.isEmpty()) {
                throw new NoMatchingAllocationsException(NO_MATCHING_ALLOCATIONS_TEXT);
            }

            // Nun wird fuer jeden Teilnehmer die Abrechnung durchgefuehrt
            // Beitrittsgebuehr: Verlauf der Gemeinschaft aus ihren endgueltigen Belegen, einmal je Lauf
            // (bei endgueltigen Laeufen erst nach der Sperre gelesen, sieht also die Belege eines Vorlaeufers)
            // plus die Eintraege je Mitglied: nachverrechnen (vorgemerkt) bzw. ausserhalb bezahlt
            List<JoiningFeeRecord> joiningFeeRecords = joiningFeeRecordRepository
                    .findByTenantId(JoiningFeeService.recordTenant(doBillingParams.getTenantId()));
            JoiningFeeHistory joiningFeeHistory = new JoiningFeeHistory(
                    billingDocumentRepository.findEnergyBilledParticipants(doBillingParams.getTenantId(),
                            ZAEHLPUNKTGEBUEHR_TEXT + "%"),
                    billingDocumentRepository.findBilledJoiningFees(doBillingParams.getTenantId()).stream()
                            .map(BillingDocumentRepository.BilledJoiningFee::getParticipantId)
                            .collect(Collectors.toSet()),
                    participantsWith(joiningFeeRecords, JoiningFeeRecord.Kind.CHARGE_REQUESTED),
                    participantsWith(joiningFeeRecords, JoiningFeeRecord.Kind.PAID_EXTERNALLY));

            for (List<BillingMasterdata> p : participantsWithAllocationsMap.values()) {
                doBillingForParticipant(p, allocationMap, doBillingParams, billingRun, doBillingResults,
                        joiningFeeHistory);
            }

            // Vorgemerkte Mitglieder ohne Zaehlpunkt in diesem Lauf: eigene Rechnung nur mit der Beitrittsgebuehr
            Map<String, List<BillingMasterdata>> requestedOutsideTheRun = billingMasterdataList.stream()
                    .filter(m -> joiningFeeHistory.requested().contains(m.getParticipantId())
                            && !participantsWithAllocationsMap.containsKey(m.getParticipantId()))
                    .collect(Collectors.groupingBy(BillingMasterdata::getParticipantId));
            for (List<BillingMasterdata> p : requestedOutsideTheRun.values()) {
                doJoiningFeeOnlyInvoice(p, doBillingParams, billingRun, doBillingResults, joiningFeeHistory);
            }

            // Preview-Laeufe bleiben wiederholbar (NEW), finale Laeufe sind DONE.
            // Explizit setzen - im Async-Pfad steht der Lauf hier auf RUNNING.
            billingRun.setRunStatus(doBillingParams.isPreview() ? BillingRunStatus.NEW : BillingRunStatus.DONE);
            billingRun.setRunStatusDateTime(LocalDateTime.now());

            billingRun = billingRunRepository.save(billingRun);

            doBillingResults.setBillingRunId(billingRun.getId());
            doBillingResults.setAbstractText("Abrechnung " + (doBillingParams.isPreview() ? "(Vorschau)" : "")
                    + ": erfolgreich abgeschlossen.");
        }
        return doBillingResults;
    }

    private void doBillingForParticipant(List<BillingMasterdata> billingMasterdataList,
                                         Map<String, Allocation> allocationMap,
                                         DoBillingParams doBillingParams, BillingRun billingRun,
                                         DoBillingResults doBillingResults,
                                         JoiningFeeHistory joiningFeeHistory) {

        BillingMasterdata firstBillingMasterdata = billingMasterdataList.get(0);
        ParticipantAmount participantAmount = new ParticipantAmount();
        participantAmount.setId(UUID.fromString(firstBillingMasterdata.getParticipantId()));

        // Stammdaten je ZP fuer die Block-Kopfzeilen im PDF (je Zaehlpunkt ein Block)
        Map<String, BillingMasterdata> meteringPoints = billingMasterdataList.stream()
                .collect(Collectors.toMap(BillingMasterdata::getMeteringPointId, m -> m, (a, b) -> a));

        // (1) Energiepositionen beider Belegarten zuerst: ob die Beitrittsgebuehr faellig ist, haengt
        // davon ab, ob das Mitglied in diesem Lauf Energie (Bezug oder Einspeisung) abgerechnet bekommt.
        List<BillingMasterdata> consumersOnly = billingMasterdataList.stream().filter(
                billingMasterdata -> billingMasterdata.getMeteringPointType().equals(MeteringPointType.CONSUMER)).toList();

        final BillingDocument invoice = createBillingDocument(firstBillingMasterdata,
                BillingDocumentType.INVOICE,
                doBillingParams);
        List<BillingDocumentItem> invoiceItems = new ArrayList<>();
        consumersOnly.forEach(e -> createBillingDocumentItem(invoice, invoiceItems, e, allocationMap));

        List<BillingMasterdata> producersOnly = billingMasterdataList.stream().filter(
                e -> e.getMeteringPointType().equals(MeteringPointType.PRODUCER)).toList();

        // Wenn der Erzeuger keine UID hat,
        //     dann bekommt er eine normale Gutschrift (ohne UST) mit Fixtexten zu Gutschriften
        // Wenn der Erzeuger eine UID hat UND die EEG nur Erzeugern ohne UID eine Gutschrift schickt
        //     dann wird ein Info Dokument erstellt mit UST und den Fixtexten
        //     gem. BillingConfig INFO Dokumenten
        // Wenn der Erzeuger eine UID hat UND die EEG allen Erzeugern Gutschriften schickt,
        //     dann wird eine Reverse Charge Gutschrift erstellt mit UST UND den
        //     Fixtexten gem. BillingConfig INFO Dokumenten
        final BillingDocument producerDocument = createBillingDocument(billingMasterdataList.get(0),
                StringUtils.isNotEmpty(billingMasterdataList.get(0).getParticipantVatId()) ?
                        (doBillingParams.getBillingConfig().isCreateCreditNotesForAllProducers() ?
                                BillingDocumentType.CREDIT_NOTE_RC : BillingDocumentType.INFO)
                        : BillingDocumentType.CREDIT_NOTE,
                doBillingParams);
        List<BillingDocumentItem> creditNotesItems = new ArrayList<>();
        producersOnly.forEach(e -> createBillingDocumentItem(producerDocument, creditNotesItems, e, allocationMap));

        // Bis hier enthalten beide Listen nur tatsaechlich angelegte Energiepositionen
        boolean energyInThisRun = !invoiceItems.isEmpty() || !creditNotesItems.isEmpty();

        // (2) Erzeuge Rechnungen (INVOICES)
        {
            // Wenn Mitgliedsbeitrag (tariffParticipantFee) not null, dann als Position hinzufügen
            final String documentText = firstBillingMasterdata.getTariffParticipantFeeText();
            createCustomBillingDocumentItem(
                    invoice,
                    invoiceItems,
                    StringUtils.defaultIfBlank(firstBillingMasterdata.getTariffParticipantFeeName(),
                            "Mitgliedsbeitrag"),
                    StringUtils.isNotEmpty(documentText)
                            ? documentText.replace("##", "\n")
                            : documentText,
                    firstBillingMasterdata.getTariffParticipantFeeName(),
                    firstBillingMasterdata.getTariffParticipantFee(),
                    firstBillingMasterdata.getTariffParticipantFeeDiscount(),
                    firstBillingMasterdata.getTariffParticipantFeeUseVat(),
                    firstBillingMasterdata.getTariffParticipantFeeVatInPercent(),
                    BillingDocumentItemType.PARTICIPANT_FEE
            );

            // Beitrittsgebuehr: einmalig mit der ersten Energieabrechnung, immer auf der Rechnung
            // (ein reiner Einspeiser bekommt dafuer eine eigene Rechnung), eigene USt-Einstellung
            if (isJoiningFeeDue(firstBillingMasterdata, energyInThisRun, joiningFeeHistory)) {
                createJoiningFeeItem(invoice, invoiceItems, firstBillingMasterdata);
            }

            // Zählpunktgebühren werden erstellt
            billingMasterdataList.stream().filter(
                    BillingMasterdata::getTariffUseMeteringPointFee
            ).forEach(m -> createMeteringPointFeeDocumentItem(invoice, invoiceItems, m));

            calculateGrossValues(invoice, invoiceItems);

            // Wir erstellen nur Rechnungen mit Beträgen > 0 und keine Nullrechnungen
            if (!BigDecimalTools.isNullOrZero(invoice.getGrossAmountInEuro())) {
                createAndAddDocumentNumber(invoice, firstBillingMasterdata, doBillingParams);
                saveInRun(invoice, invoiceItems, billingRun);
                billingPdfService.createAndSavePDF(invoice, invoiceItems, meteringPoints,
                        doBillingParams.getBillingConfig().getHeaderImageFileDataId(),
                        doBillingParams.getBillingConfig().getFooterImageFileDataId(),
                        doBillingParams.isPreview());
            }
            participantAmountService.addParticipantAmountData(participantAmount, invoice, invoiceItems);
        }

        // (3) Erzeuge Gutschriften (CREDIT_NOTES) bzw. ggf. Info-Dokument (INFO) für alle Erzeuger
        {
            calculateGrossValues(producerDocument, creditNotesItems);

            if (!BigDecimalTools.isNullOrZero(producerDocument.getGrossAmountInEuro())) {
                createAndAddDocumentNumber(producerDocument, firstBillingMasterdata, doBillingParams);
                saveInRun(producerDocument, creditNotesItems, billingRun);
                billingPdfService.createAndSavePDF(producerDocument, creditNotesItems, meteringPoints,
                        doBillingParams.getBillingConfig().getHeaderImageFileDataId(),
                        doBillingParams.getBillingConfig().getFooterImageFileDataId(), doBillingParams.isPreview());
            }
            participantAmountService.addParticipantAmountData(participantAmount, producerDocument,
                    creditNotesItems);
        }

        doBillingResults.getParticipantAmounts().add(participantAmount);
    }

    private BillingDocument createBillingDocument(BillingMasterdata billingMasterdata,
                                                  BillingDocumentType billingDocumentType,
                                                  DoBillingParams doBillingParams) {

        LocalDate documentDate = doBillingParams.getClearingDocumentDate();
        documentDate = documentDate == null ? LocalDate.now(BILLING_ZONE) : documentDate;

        BillingDocument billingDocument = new BillingDocument();
        billingDocument.setTenantId(billingMasterdata.getTenantId());
        billingDocument.setBillingDocumentType(billingDocumentType);

        billingDocument.setDocumentDate(documentDate);
        billingDocument.setClearingPeriodType(doBillingParams.getClearingPeriodType());
        billingDocument.setClearingPeriodIdentifier(doBillingParams.getClearingPeriodIdentifier());

        billingDocument.setBeforeItemsText(switch(billingDocumentType){
            case INVOICE -> doBillingParams.getBillingConfig().getBeforeItemsTextInvoice();
            case CREDIT_NOTE -> doBillingParams.getBillingConfig().getBeforeItemsTextCreditNote();
            case CREDIT_NOTE_RC, INFO -> doBillingParams.getBillingConfig().getBeforeItemsTextInfo();
        });
        billingDocument.setAfterItemsText(switch(billingDocumentType){
            case INVOICE -> doBillingParams.getBillingConfig().getAfterItemsTextInvoice();
            case CREDIT_NOTE -> doBillingParams.getBillingConfig().getAfterItemsTextCreditNote();
            case CREDIT_NOTE_RC, INFO -> doBillingParams.getBillingConfig().getAfterItemsTextInfo();
        });
        billingDocument.setTermsText(switch(billingDocumentType){
            case INVOICE -> doBillingParams.getBillingConfig().getTermsTextInvoice();
            case CREDIT_NOTE -> doBillingParams.getBillingConfig().getTermsTextCreditNote();
            case CREDIT_NOTE_RC, INFO -> doBillingParams.getBillingConfig().getTermsTextInfo();
        });

        final String footerText = doBillingParams.getBillingConfig().getFooterText();
        billingDocument.setFooterText(StringUtils.isNotEmpty(footerText)
            ? footerText.replace("##", "\n") : footerText);

        final String beforeItemsText = billingDocument.getBeforeItemsText();
        billingDocument.setBeforeItemsText(StringUtils.isNotEmpty(beforeItemsText) ? beforeItemsText.replace("##", "\n"): beforeItemsText);

        final String afterItemsText = billingDocument.getAfterItemsText();
        billingDocument.setAfterItemsText(StringUtils.isNotEmpty(afterItemsText) ? afterItemsText.replace("##", "\n") : afterItemsText);

        final String itemsText = billingDocument.getTermsText();
        billingDocument.setTermsText(StringUtils.isNotEmpty(itemsText) ? itemsText.replace("##", "\n") : itemsText);

        billingDocument.setIssuerName(billingMasterdata.getEecName());
        billingDocument.setIssuerAddressLine1(billingMasterdata.getEecStreet());
        billingDocument.setIssuerAddressLine2(StringTools.nullSafeJoin(" ",
                billingMasterdata.getEecZipCode(), billingMasterdata.getEecCity()));
        billingDocument.setIssuerTaxId(billingMasterdata.getEecTaxId());
        billingDocument.setIssuerVatId(billingMasterdata.getEecVatId());
        // platform#263: the label follows the legal form; the number is printed as stored
        billingDocument.setIssuerCompanyRegisterNumber(billingMasterdata.getEecCompanyRegisterNumber());
        billingDocument.setIssuerLegalForm(billingMasterdata.getEegLegal());
        billingDocument.setIssuerMail(billingMasterdata.getEecEmail());
        billingDocument.setIssuerPhone(billingMasterdata.getEecPhone());
        billingDocument.setIssuerBankName(billingMasterdata.getEecBankName());
        billingDocument.setIssuerBankIBAN(billingMasterdata.getEecBankIban());
        billingDocument.setIssuerBankOwner(billingMasterdata.getEecBankOwner());
        billingDocument.setIssuerBankCreditorId(billingMasterdata.getEecBankCreditorId());
        billingDocument.setParticipantId(billingMasterdata.getParticipantId());
        billingDocument.setRecipientName(StringTools.nullSafeJoin(" ",
                        billingMasterdata.getParticipantTitleBefore(),
                        billingMasterdata.getParticipantFirstname(),
                        billingMasterdata.getParticipantLastname(),
                        billingMasterdata.getParticipantTitleAfter())
        );
        billingDocument.setRecipientFirstname(billingMasterdata.getParticipantFirstname());
        billingDocument.setRecipientLastname(billingMasterdata.getParticipantLastname());
        billingDocument.setRecipientParticipantNumber(billingMasterdata.getParticipantNumber());
        billingDocument.setRecipientBankName(billingMasterdata.getParticipantBankName());
        billingDocument.setRecipientBankIban(billingMasterdata.getParticipantBankIban());
        billingDocument.setRecipientBankOwner(billingMasterdata.getParticipantBankOwner());
        billingDocument.setRecipientSepaMandateReference(billingMasterdata.getParticipantSepaMandateReference());
        billingDocument.setRecipientSepaMandateIssueDate(billingMasterdata.getParticipantSepaMandateIssueDate());
        billingDocument.setRecipientSepaDirectDebit(billingMasterdata.getParticipantSepaDirectDebit());
        billingDocument.setRecipientEmail(billingMasterdata.getParticipantEmail());
        billingDocument.setRecipientTaxId(billingMasterdata.getParticipantTaxId());
        billingDocument.setRecipientVatId(billingMasterdata.getParticipantVatId());
        billingDocument.setRecipientAddressLine1(billingMasterdata.getParticipantStreet());
        billingDocument.setRecipientAddressLine2(StringTools.nullSafeJoin(" ",
                billingMasterdata.getParticipantZipCode(), billingMasterdata.getParticipantCity()));

        return billingDocument;
    }

    /**
     * Speichert einen Beleg, der tatsaechlich ausgestellt wird, mit seinen Positionen im Lauf. Davor existiert er nur
     * im Speicher: ein Beleg mit Betrag 0 hinterlaesst so keine Zeile in der Datenbank (known-errors #13).
     */
    private void saveInRun(BillingDocument billingDocument, List<BillingDocumentItem> billingDocumentItems,
                           BillingRun billingRun) {
        billingDocument.setBillingRun(billingRun);
        billingDocumentRepository.save(billingDocument);
        billingDocumentItemRepository.saveAll(billingDocumentItems);
    }

    private void createAndAddDocumentNumber(BillingDocument billingDocument,
            BillingMasterdata billingMasterdata,
            DoBillingParams doBillingParams) {

        BillingDocumentType billingDocumentType = billingDocument.getBillingDocumentType();

        if (billingDocumentType == null) {
            throw new IllegalArgumentException("BillingDocumentType is null");
        }

        if (billingDocumentType == BillingDocumentType.INFO) {
            billingDocument.setDocumentNumber("-");
        } else {
            BillingDocumentNumber documentNumber = !doBillingParams.isPreview()  ?
                    billingDocumentNumberGenerator.getNext(
                            billingMasterdata.getTenantId(),
                            billingDocument.getDocumentDate().getYear(),
                            billingDocumentType==BillingDocumentType.INVOICE ?
                                    doBillingParams.getBillingConfig().getInvoiceNumberPrefix() :
                                    doBillingParams.getBillingConfig().getCreditNoteNumberPrefix(),
                            billingDocumentType==BillingDocumentType.INVOICE ?
                                    doBillingParams.getBillingConfig().getInvoiceNumberStart() :
                                    doBillingParams.getBillingConfig().getCreditNoteNumberStart(),
                            doBillingParams.getBillingConfig().getDocumentNumberSequenceLength()
                    ) : new BillingDocumentNumber();

            billingDocument.setDocumentNumber(documentNumber.getDocumentNumber());
        }


    }

    private String buildItemText(BillingMasterdata billingMasterdata) {
        return StringTools.nullSafeJoin("\n",
                StringUtils.isNotEmpty(billingMasterdata.getMeteringEquipmentName())
                        ? "Anlage-Name: "+billingMasterdata.getMeteringEquipmentName() : null,
                StringUtils.isNotEmpty(billingMasterdata.getEquipmentNumber())
                        ? "Anlage-Nr.: "+billingMasterdata.getEquipmentNumber() : null,
                billingMasterdata.getMeteringPointId()
        );
    }

    private void createBillingDocumentItem(BillingDocument billingDocument,
                                           List<BillingDocumentItem> billingDocumentItems,
                                           BillingMasterdata billingMasterdata,
                                           Map<String, Allocation> allocationMap) {

        if (billingMasterdata.getMeteringPointType()!=MeteringPointType.CONSUMER &&
                billingMasterdata.getMeteringPointType()!=MeteringPointType.PRODUCER) {
            throw new IllegalArgumentException("Unknown or empty MeteringPointType");
        }

        Allocation allocation = allocationMap.get(
                billingMasterdata.getParticipantId()+"@"+billingMasterdata.getMeteringPointId());
        boolean useTimeTariff = Boolean.TRUE.equals(billingMasterdata.getTariffUseTimeTariff());

        if (!useTimeTariff) {
            // Einfach-Tarif: fail-loud, wenn der Aufrufer Fenster-Teilsummen
            // mitschickt - Preis und Menge wuerden sonst still auseinanderlaufen.
            if (allocation != null && allocation.getBuckets() != null && allocation.getBuckets().length > 0) {
                throw new ZvtContractViolationException(String.format(
                        "Zaehlpunkt %s: buckets im Payload, aber der Tarif ist nicht zeitbasiert. " +
                        "Tarifkonfiguration und Abrechnungsaufruf passen nicht zusammen.",
                        billingMasterdata.getMeteringPointId()));
            }

            BigDecimal amount = BigDecimalTools.makeZeroIfNull(
                    allocation != null ? allocation.getAllocationKWh() : null)
                    .setScale(2, RoundingMode.HALF_UP);

            BigDecimal tariffPpuInCent =
                    billingMasterdata.getMeteringPointType()==MeteringPointType.CONSUMER ?
                    BigDecimalTools.makeZeroIfNull(billingMasterdata.getTariffWorkingFeePerConsumedkwh()) :
                    BigDecimalTools.makeZeroIfNull(billingMasterdata.getTariffCreditAmountPerProducedkwh());

            createEnergyDocumentItem(billingDocument, billingDocumentItems, billingMasterdata,
                    amount, tariffPpuInCent, null, true, false);
            return;
        }

        // ZVT (zeitbasierter Tarif): Konsistenz-Guard + je Bucket eine Position.
        validateZvtAllocation(billingMasterdata, allocation);

        for (AllocationBucket bucket : sortedBuckets(allocation.getBuckets())) {
            BigDecimal amount = BigDecimalTools.makeZeroIfNull(bucket.getKWh())
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal price;
            String label;
            switch (bucket.getKey()) {
                case "BASE" -> {
                    price = billingMasterdata.getMeteringPointType()==MeteringPointType.CONSUMER ?
                            BigDecimalTools.makeZeroIfNull(billingMasterdata.getTariffWorkingFeePerConsumedkwh()) :
                            BigDecimalTools.makeZeroIfNull(billingMasterdata.getTariffCreditAmountPerProducedkwh());
                    label = "Tarif: Basis";
                }
                case "T1" -> {
                    price = billingMasterdata.getTariffTime1CentPerKwh();
                    label = buildTimeWindowLabel(billingMasterdata.getTariffTime1Name(),
                            billingMasterdata.getTariffTime1From(), billingMasterdata.getTariffTime1To());
                }
                case "T2" -> {
                    price = billingMasterdata.getTariffTime2CentPerKwh();
                    label = buildTimeWindowLabel(billingMasterdata.getTariffTime2Name(),
                            billingMasterdata.getTariffTime2From(), billingMasterdata.getTariffTime2To());
                }
                default -> throw new ZvtContractViolationException(String.format(
                        "Zaehlpunkt %s: unbekannter Bucket-Key '%s' (erwartet BASE/T1/T2).",
                        billingMasterdata.getMeteringPointId(), bucket.getKey()));
            }
            // Tarifoptionen ohne Energie (0 kWh, z. B. Nachttarif eines PV-Erzeugers) entfallen in
            // PDF und Abrechnungs-Excel (Pilot-Rueckmeldung 20.10.2026; ersetzt "jede Option auch bei
            // 0 kWh" vom 12.07.). Mit Energie bleibt die Position auch bei Preis 0 (keepZeroPosition).
            // Freie kWh gelten nur im Einfach-Modus (Nutzer-Festlegung).
            if (BigDecimalTools.isNullOrZero(amount)) {
                continue;
            }
            createEnergyDocumentItem(billingDocument, billingDocumentItems, billingMasterdata,
                    amount, BigDecimalTools.makeZeroIfNull(price), label, false, true);
        }
    }

    /** Anzeige-Label eines Zeitfensters: "Tarif: <Name> (HH:MM - HH:MM)"; leerer Name -> nur Zeitraum. */
    private static String buildTimeWindowLabel(String name, String from, String to) {
        String window = String.format("(%s - %s)", from, to);
        return StringUtils.isBlank(name) ? "Tarif: " + window : "Tarif: " + name.trim() + " " + window;
    }

    /** Buckets in stabiler Reihenfolge BASE, T1, T2 (Positionen und PDF-Zeilen). */
    private static List<AllocationBucket> sortedBuckets(AllocationBucket[] buckets) {
        return Arrays.stream(buckets).sorted(Comparator.comparingInt(
                b -> switch (String.valueOf(b.getKey())) {
                    case "BASE" -> 0;
                    case "T1" -> 1;
                    case "T2" -> 2;
                    default -> 3;
                })).toList();
    }

    /**
     * Fail-loud-Kontrakt fuer zeitbasierte Tarife (Fable-Review B2/B3):
     * buckets muessen vorhanden sein, die mitgesendeten timeWindows muessen
     * exakt den AKTUELLEN Masterdata-Fenstern entsprechen (die View ist live,
     * kein Snapshot), und Bucket-Keys muessen zu aktiven Fenstern gehoeren.
     */
    private void validateZvtAllocation(BillingMasterdata billingMasterdata, Allocation allocation) {
        final String zp = billingMasterdata.getMeteringPointId();

        if (allocation == null || allocation.getBuckets() == null || allocation.getBuckets().length == 0) {
            throw new ZvtContractViolationException(String.format(
                    "Zaehlpunkt %s: zeitbasierter Tarif, aber keine Fenster-Teilsummen (buckets) im Payload. " +
                    "Abrechnung abgebrochen - kein stiller Basispreis-Fallback.", zp));
        }

        boolean w1Active = Boolean.TRUE.equals(billingMasterdata.getTariffTime1Active());
        boolean w2Active = Boolean.TRUE.equals(billingMasterdata.getTariffTime2Active());

        if (w1Active && billingMasterdata.getTariffTime1CentPerKwh() == null) {
            throw new ZvtContractViolationException(String.format(
                    "Zaehlpunkt %s: Zeitfenster 1 aktiv, aber ohne Preis in den Tarif-Stammdaten.", zp));
        }
        if (w2Active && billingMasterdata.getTariffTime2CentPerKwh() == null) {
            throw new ZvtContractViolationException(String.format(
                    "Zaehlpunkt %s: Zeitfenster 2 aktiv, aber ohne Preis in den Tarif-Stammdaten.", zp));
        }

        // Konsistenz-Guard: mitgesendete Fenster == aktuelle Masterdata-Fenster
        Map<String, AllocationTimeWindow> sent = new HashMap<>();
        if (allocation.getTimeWindows() != null) {
            for (AllocationTimeWindow tw : allocation.getTimeWindows()) {
                if (sent.put(tw.getKey(), tw) != null) {
                    throw new ZvtContractViolationException(String.format(
                            "Zaehlpunkt %s: Zeitfenster-Key %s mehrfach im Payload.", zp, tw.getKey()));
                }
            }
        }
        assertWindowMatches(zp, "T1", w1Active,
                billingMasterdata.getTariffTime1From(), billingMasterdata.getTariffTime1To(), sent.get("T1"));
        assertWindowMatches(zp, "T2", w2Active,
                billingMasterdata.getTariffTime2From(), billingMasterdata.getTariffTime2To(), sent.get("T2"));

        // Bucket-Keys: eindeutig und nur fuer aktive Fenster
        Set<String> seenKeys = new HashSet<>();
        for (AllocationBucket bucket : allocation.getBuckets()) {
            String key = String.valueOf(bucket.getKey());
            if (!seenKeys.add(key)) {
                throw new ZvtContractViolationException(String.format(
                        "Zaehlpunkt %s: Bucket-Key %s mehrfach im Payload.", zp, key));
            }
            switch (key) {
                case "BASE" -> { /* immer erlaubt */ }
                case "T1" -> {
                    if (!w1Active) throw new ZvtContractViolationException(String.format(
                            "Zaehlpunkt %s: Bucket T1, aber Zeitfenster 1 ist im Tarif nicht aktiv.", zp));
                }
                case "T2" -> {
                    if (!w2Active) throw new ZvtContractViolationException(String.format(
                            "Zaehlpunkt %s: Bucket T2, aber Zeitfenster 2 ist im Tarif nicht aktiv.", zp));
                }
                default -> throw new ZvtContractViolationException(String.format(
                        "Zaehlpunkt %s: unbekannter Bucket-Key '%s' (erwartet BASE/T1/T2).", zp, key));
            }
        }
    }

    private static void assertWindowMatches(String zp, String key, boolean active,
                                            String masterFrom, String masterTo, AllocationTimeWindow sent) {
        if (active) {
            if (sent == null) {
                throw new ZvtContractViolationException(String.format(
                        "Zaehlpunkt %s: Zeitfenster %s ist im Tarif aktiv, fehlt aber im Payload (timeWindows). " +
                        "Tarif wurde vermutlich zwischenzeitlich geaendert - Abrechnung bitte neu starten.", zp, key));
            }
            if (!StringUtils.equals(StringUtils.trim(masterFrom), StringUtils.trim(sent.getFrom()))
                    || !StringUtils.equals(StringUtils.trim(masterTo), StringUtils.trim(sent.getTo()))) {
                throw new ZvtContractViolationException(String.format(
                        "Zaehlpunkt %s: Zeitfenster %s weicht von den aktuellen Tarif-Stammdaten ab " +
                        "(Payload %s-%s, Tarif %s-%s). Tarif wurde vermutlich zwischenzeitlich geaendert - " +
                        "Abrechnung bitte neu starten.", zp, key,
                        sent.getFrom(), sent.getTo(), masterFrom, masterTo));
            }
        } else if (sent != null) {
            throw new ZvtContractViolationException(String.format(
                    "Zaehlpunkt %s: Zeitfenster %s im Payload, ist im Tarif aber nicht aktiv. " +
                    "Tarif wurde vermutlich zwischenzeitlich geaendert - Abrechnung bitte neu starten.", zp, key));
        }
    }

    /** Kontraktverletzung zeitbasierter Tarif (ZVT) - fuehrt zum Lauf-Abbruch (FAILED im Async-Pfad). */
    public static class ZvtContractViolationException extends RuntimeException {
        public ZvtContractViolationException(String message) { super(message); }
    }

    /**
     * Erzeugt eine Energie-Position (Einfach: genau eine je ZP; ZVT: eine je
     * Bucket). Rabatt/USt/Rundung je Position wie bisher; freie kWh nur im
     * Einfach-Modus (applyFreeKwh).
     */
    private void createEnergyDocumentItem(BillingDocument billingDocument,
                                          List<BillingDocumentItem> billingDocumentItems,
                                          BillingMasterdata billingMasterdata,
                                          BigDecimal amount,
                                          BigDecimal tariffPpuInCent,
                                          String timeWindowLabel,
                                          boolean applyFreeKwh,
                                          boolean keepZeroPosition) {

        BillingDocumentItem newBillingDocumentItem = new BillingDocumentItem();
        newBillingDocumentItem.setItemType(BillingDocumentItemType.ENERGY);
        newBillingDocumentItem.setMeteringPointId(billingMasterdata.getMeteringPointId());
        newBillingDocumentItem.setMeteringPointType(billingMasterdata.getMeteringPointType());
        newBillingDocumentItem.setText(timeWindowLabel == null
                ? buildItemText(billingMasterdata)
                : buildItemText(billingMasterdata) + "\n" + timeWindowLabel);
        final String documentText = billingMasterdata.getTariffText();
        newBillingDocumentItem.setDocumentText(StringUtils.isNotEmpty(documentText) ?
                documentText.replace("##", "\n"): documentText);
        newBillingDocumentItem.setTariffName(billingMasterdata.getTariffName());
        newBillingDocumentItem.setTariffId(billingMasterdata.getTariffId());
        newBillingDocumentItem.setTariffVersion(billingMasterdata.getTariffVersion());

        BigDecimal tariffFreekwh = BigDecimalTools.makeZeroIfNull(billingMasterdata.getTariffFreekwh())
                .setScale(2, RoundingMode.HALF_UP);

        // Freie kWh berücksichtigen
        if (applyFreeKwh && billingMasterdata.getMeteringPointType()==MeteringPointType.CONSUMER &&
                !BigDecimalTools.isNullOrZero(tariffFreekwh)) {
                String newText = newBillingDocumentItem.getText();
                BigDecimal newAmount = amount.subtract(tariffFreekwh);
                newAmount = newAmount.compareTo(BigDecimal.ZERO) <= 0 ? BigDecimal.ZERO : newAmount;
                newText += String.format(
                        "\nMenge (%s) = Verbrauch (%s) abzgl. freie kWh (%s)",
                        BigDecimalTools.makeGermanString(newAmount, "kWh"),
                        BigDecimalTools.makeGermanString(amount, "kWh"),
                        BigDecimalTools.makeGermanString(tariffFreekwh, "kWh")
                );
                newBillingDocumentItem.setText(newText);
                amount = newAmount;
        }

        BigDecimal discountPercent = BigDecimalTools.makeZeroIfNull(billingMasterdata.getTariffDiscount());
        BigDecimal netValue = amount.multiply(tariffPpuInCent).divide(BigDecimal.valueOf(100.0))
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal discountValue = netValue.multiply(discountPercent.divide(BigDecimal.valueOf(100.0)))
                .setScale(2, RoundingMode.HALF_UP);
        netValue = netValue.subtract(discountValue);
        // „USt nein“: die Position traegt 0 %, nicht den im Tarif stehengebliebenen Satz (261027-mm1)
        BigDecimal vatPercent = billingMasterdata.getTariffUseVat()
                ? BigDecimalTools.makeZeroIfNull(billingMasterdata.getTariffVatInPercent()) : BigDecimal.ZERO;
        BigDecimal vatEuro = BigDecimal.valueOf(0);
        if (billingMasterdata.getTariffUseVat()) {
            vatEuro = netValue.multiply(vatPercent.divide(BigDecimal.valueOf(100.0)))
                    .setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal grossValue = netValue.add(vatEuro);

        // Nullpositionen (0 €) werden i.d.R. unterdrueckt. ZVT-Positionen mit Energie bleiben
        // auch bei 0 € (keepZeroPosition); ZVT-Optionen mit 0 kWh legt der Aufrufer gar nicht an.
        if (!keepZeroPosition && BigDecimalTools.isNullOrZero(grossValue)) return;

        newBillingDocumentItem.setAmount(amount);
        newBillingDocumentItem.setPricePerUnit(tariffPpuInCent);
        newBillingDocumentItem.setDiscountPercent(discountPercent);
        newBillingDocumentItem.setVatPercent(vatPercent);
        newBillingDocumentItem.setNetValue(netValue);
        newBillingDocumentItem.setVatValueInEuro(vatEuro);
        newBillingDocumentItem.setGrossValue(grossValue);
        newBillingDocumentItem.setBillingDocument(billingDocument);

        billingDocumentItems.add(newBillingDocumentItem);

    }

    /**
     * NOTE that custom billing document items do not support amount nor discount! Also ppuUnit is always €.
     */
    private void createCustomBillingDocumentItem(BillingDocument billingDocument,
                                           List<BillingDocumentItem> billingDocumentItems,
                                           String text,
                                           String documentText,
                                           String tariffName,
                                           BigDecimal price,
                                           BigDecimal discountPercent,
                                           boolean useVat,
                                           BigDecimal vatPercent,
                                           BillingDocumentItemType itemType) {

        if (BigDecimalTools.isNullOrZero(price)) return;

        BillingDocumentItem newBillingDocumentItem = new BillingDocumentItem();

        BigDecimal discountPercentSafe = BigDecimalTools.makeZeroIfNull(discountPercent);
        BigDecimal discountValue = price.multiply(discountPercentSafe.divide(BigDecimal.valueOf(100.0)))
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal netValue = price.subtract(discountValue);
        // „USt nein“: 0 % statt des stehengebliebenen Satzes (261027-mm1)
        BigDecimal vatPercentSafe = useVat ? BigDecimalTools.makeZeroIfNull(vatPercent) : BigDecimal.ZERO;
        BigDecimal vatEuro = useVat ? netValue
                .multiply(vatPercentSafe.divide(BigDecimal.valueOf(100.0)))
                .setScale(2, RoundingMode.HALF_UP)
                    : BigDecimal.valueOf(0);
        BigDecimal grossValue = netValue.add(vatEuro);

        if (BigDecimalTools.isNullOrZero(grossValue)) return; // Keine Nullposition!

        newBillingDocumentItem.setItemType(itemType);
        newBillingDocumentItem.setText(text);
        newBillingDocumentItem.setDocumentText(documentText);
        newBillingDocumentItem.setTariffName(tariffName);
        newBillingDocumentItem.setAmount(BigDecimal.ONE);
        newBillingDocumentItem.setPricePerUnit(price);
        newBillingDocumentItem.setPpuUnit("€");
        newBillingDocumentItem.setDiscountPercent(discountPercentSafe);
        newBillingDocumentItem.setNetValue(netValue);
        newBillingDocumentItem.setVatPercent(vatPercentSafe);
        newBillingDocumentItem.setVatValueInEuro(vatEuro);
        newBillingDocumentItem.setGrossValue(grossValue);
        newBillingDocumentItem.setBillingDocument(billingDocument);

        billingDocumentItems.add(newBillingDocumentItem);

    }

    /**
     * The kind of an item, for every output (PDF, export, participant amounts): its item type; for items without
     * one (written before V1_18 or by an older image) a metering point fee by its text, an energy item by its
     * metering point, else the participant fee. The text decides before the type except for the joining fee, whose
     * text the community chooses (platform#260): a participant fee named „Zählpunktgebühr…“ counts as metering
     * point fee, as before (decision pending, CQ 261205-mm1-1).
     */
    public static BillingDocumentItemType itemKind(BillingDocumentItem item) {
        if (item.getItemType() == BillingDocumentItemType.JOINING_FEE) {
            return BillingDocumentItemType.JOINING_FEE;
        }
        if (item.getText() != null && item.getText().startsWith(ZAEHLPUNKTGEBUEHR_TEXT)) {
            return BillingDocumentItemType.METERING_POINT_FEE;
        }
        if (item.getItemType() != null) {
            return item.getItemType();
        }
        return item.getMeteringPointId() != null ? BillingDocumentItemType.ENERGY
                : BillingDocumentItemType.PARTICIPANT_FEE;
    }

    /**
     * An energy item with a kWh amount (PDF, export). An item without item type also needs a metering point type
     * (the rule used until V1_18).
     */
    public static boolean isEnergyItem(BillingDocumentItem item) {
        return itemKind(item) == BillingDocumentItemType.ENERGY
                && (item.getItemType() != null || item.getMeteringPointType() != null);
    }

    /**
     * Creates Meteringpoint fee items for customer invoices.
     * Regardless of the energy direction, all meteringpoint fees are shown in the invoice.
     */
    private void createMeteringPointFeeDocumentItem(BillingDocument billingDocument,
                                                    List<BillingDocumentItem> billingDocumentItems,
                                                    BillingMasterdata billingMasterdata) {
        BigDecimal pricePerMeter = billingMasterdata.getTariffMeteringPointFee();
        if (BigDecimalTools.isNullOrZero(pricePerMeter)) return;

        BigDecimal vatPercent;
        boolean useVat;
        if (billingMasterdata.getMeteringPointType() == MeteringPointType.CONSUMER) {
            // Fuer Verbraucher Zaehlpunkte wird der UST Satz vom (Verbraucher-)Tarif genommen
            // = USt Satz der EEG
            useVat = billingMasterdata.getTariffUseVat();
            vatPercent = BigDecimalTools.makeZeroIfNull(billingMasterdata.getTariffVatInPercent());
        } else {
            // Fuer Erzeuger Zaehlpunkte wird der UST Satz aus dem ZP-Ust Feld genommen
            // da der UST Satz des (Erzeuger-) Tarifes der UST Satz des Erzeugers enthaelt und
            // nicht den der EEG.
            vatPercent = BigDecimalTools.makeZeroIfNull(billingMasterdata.getTariffMeteringPointVat());
            useVat = vatPercent.compareTo(BigDecimal.ZERO)>0;
        }

        BillingDocumentItem newBillingDocumentItem = new BillingDocumentItem();

        // „USt nein“: 0 % statt des stehengebliebenen Satzes (261027-mm1)
        BigDecimal vatPercentSafe = useVat ? BigDecimalTools.makeZeroIfNull(vatPercent) : BigDecimal.ZERO;
        BigDecimal vatEuro = useVat ? pricePerMeter
                .multiply(vatPercentSafe.divide(BigDecimal.valueOf(100.0)))
                .setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;
        BigDecimal grossValue = pricePerMeter.add(vatEuro);

        if (BigDecimalTools.isNullOrZero(grossValue)) return; // Keine Nullposition!

        // Gruppierungsschluessel fuer die ZP-Bloecke im PDF; die Positionsart sagt itemKind.
        // Der ZP-Typ fuellt die Export-Spalte "Pos. Zählpunkttyp"; kWh-Ausgaben fragen isEnergyItem.
        newBillingDocumentItem.setItemType(BillingDocumentItemType.METERING_POINT_FEE);
        newBillingDocumentItem.setMeteringPointId(billingMasterdata.getMeteringPointId());
        newBillingDocumentItem.setMeteringPointType(billingMasterdata.getMeteringPointType());
        newBillingDocumentItem.setText(String.format(ZAEHLPUNKTGEBUEHR_TEXT + ": %s", billingMasterdata.getMeteringPointId()));
        final String documentText = billingMasterdata.getTariffMeteringPointFeeText();
        newBillingDocumentItem.setDocumentText(StringUtils.isNotEmpty(documentText) ?
                documentText.replace("##", "\n"): documentText);
        newBillingDocumentItem.setTariffName(ZAEHLPUNKTGEBUEHR_TEXT);
        newBillingDocumentItem.setAmount(BigDecimal.ONE);
        newBillingDocumentItem.setPricePerUnit(pricePerMeter);
        newBillingDocumentItem.setDiscountPercent(BigDecimal.ZERO);
        newBillingDocumentItem.setPpuUnit("€");
        newBillingDocumentItem.setNetValue(pricePerMeter);
        newBillingDocumentItem.setVatPercent(vatPercentSafe);
        newBillingDocumentItem.setVatValueInEuro(vatEuro);
        newBillingDocumentItem.setGrossValue(grossValue);
        newBillingDocumentItem.setBillingDocument(billingDocument);

        billingDocumentItems.add(newBillingDocumentItem);

    }

    /**
     * Regel 2 und Erweiterung 27.10.2026 (konzept-beitrittsgebuehr.md): Gebuehr > 0, in der Gemeinschaft noch kein
     * endgueltiger Beleg mit Beitrittsgebuehr, nicht ausserhalb bezahlt, und entweder die erste Energieabrechnung
     * (Energieposition in diesem Lauf, noch kein endgueltiger Beleg mit Energie) oder zur Verrechnung vorgemerkt.
     */
    private static boolean isJoiningFeeDue(BillingMasterdata billingMasterdata, boolean energyInThisRun,
                                           JoiningFeeHistory joiningFeeHistory) {
        String participantId = billingMasterdata.getParticipantId();
        boolean firstEnergyBilling = energyInThisRun && !joiningFeeHistory.energyBilled().contains(participantId);
        return BigDecimalTools.makeZeroIfNull(billingMasterdata.getTariffJoiningFee()).signum() > 0
                && !joiningFeeHistory.joiningFeeBilled().contains(participantId)
                && !joiningFeeHistory.paidExternally().contains(participantId)
                && (firstEnergyBilling || joiningFeeHistory.requested().contains(participantId));
    }

    /**
     * Position der Beitrittsgebühr: Tarifstand beim Abrechnen (Betrag und Bezeichnung), kein Rabatt, eigene
     * USt-Einstellung. Die Positionsart JOINING_FEE, nicht der Text, sagt, dass die Gebühr verrechnet ist.
     */
    private void createJoiningFeeItem(BillingDocument invoice, List<BillingDocumentItem> invoiceItems,
                                      BillingMasterdata billingMasterdata) {
        createCustomBillingDocumentItem(
                invoice,
                invoiceItems,
                StringUtils.defaultIfBlank(billingMasterdata.getTariffJoiningFeeText(), JOINING_FEE_TEXT),
                null,
                billingMasterdata.getTariffParticipantFeeName(),
                billingMasterdata.getTariffJoiningFee(),
                BigDecimal.ZERO,
                billingMasterdata.getTariffJoiningFeeUseVat(),
                billingMasterdata.getTariffJoiningFeeVatInPercent(),
                BillingDocumentItemType.JOINING_FEE
        );
    }

    /**
     * Zur Verrechnung vorgemerktes Mitglied ohne Zaehlpunkt in diesem Lauf: eigene Rechnung nur mit der
     * Beitrittsgebuehr (kein laufender Beitrag, keine Zaehlpunktgebuehr - es ist sonst nicht Teil des Laufs).
     */
    private void doJoiningFeeOnlyInvoice(List<BillingMasterdata> billingMasterdataList,
                                         DoBillingParams doBillingParams, BillingRun billingRun,
                                         DoBillingResults doBillingResults, JoiningFeeHistory joiningFeeHistory) {
        BillingMasterdata firstBillingMasterdata = billingMasterdataList.get(0);
        if (!isJoiningFeeDue(firstBillingMasterdata, false, joiningFeeHistory)) {
            return;
        }
        ParticipantAmount participantAmount = new ParticipantAmount();
        participantAmount.setId(UUID.fromString(firstBillingMasterdata.getParticipantId()));
        BillingDocument invoice = createBillingDocument(firstBillingMasterdata, BillingDocumentType.INVOICE,
                doBillingParams);
        List<BillingDocumentItem> invoiceItems = new ArrayList<>();
        createJoiningFeeItem(invoice, invoiceItems, firstBillingMasterdata);
        calculateGrossValues(invoice, invoiceItems);
        createAndAddDocumentNumber(invoice, firstBillingMasterdata, doBillingParams);
        saveInRun(invoice, invoiceItems, billingRun);
        billingPdfService.createAndSavePDF(invoice, invoiceItems, Map.of(),
                doBillingParams.getBillingConfig().getHeaderImageFileDataId(),
                doBillingParams.getBillingConfig().getFooterImageFileDataId(),
                doBillingParams.isPreview());
        participantAmountService.addParticipantAmountData(participantAmount, invoice, invoiceItems);
        doBillingResults.getParticipantAmounts().add(participantAmount);
    }

    private static Set<String> participantsWith(List<JoiningFeeRecord> records, JoiningFeeRecord.Kind kind) {
        return records.stream().filter(r -> r.getKind() == kind).map(JoiningFeeRecord::getParticipantId)
                .collect(Collectors.toSet());
    }

    /**
     * Mitglieder der Gemeinschaft mit Energie bzw. Beitrittsgebuehr auf einem endgueltigen Beleg, zur Verrechnung
     * vorgemerkt bzw. als ausserhalb bezahlt erfasst.
     */
    private record JoiningFeeHistory(Set<String> energyBilled, Set<String> joiningFeeBilled,
                                     Set<String> requested, Set<String> paidExternally) {
    }

    /**
     * Mehr als zwei USt-Saetze ueber 0 % auf einem Beleg - fachlicher Abbruch des Laufs. Nennt die Mitgliedsnummer,
     * nicht den Namen: die Meldung steht auch im Server-Log (BillingRunLauncher).
     */
    public static class VatRateLimitException extends RuntimeException {
        public VatRateLimitException(String participantNumber, BigDecimal rate1, BigDecimal rate2, BigDecimal rate3) {
            super(String.format("Mitglied %s: mehr als zwei verschiedene USt-Sätze über 0 %% auf einem Beleg"
                            + " (%s, %s, %s). Bitte die USt-Sätze der Tarife prüfen.",
                    StringUtils.defaultIfBlank(participantNumber, "ohne Mitgliedsnummer"),
                    BigDecimalTools.makeGermanString(rate1, "%"), BigDecimalTools.makeGermanString(rate2, "%"),
                    BigDecimalTools.makeGermanString(rate3, "%")));
        }
    }

    // Beträge der Position (item) zu Gesamtbeträgen aufsummieren
    private void calculateGrossValues(BillingDocument billingDocument,
                                      List<BillingDocumentItem> billingDocumentItems) {

        billingDocumentItems.forEach( billingDocumentItem -> {

            // Werte aus aktueller Position (Item) auslesen
            final BigDecimal vatPercent = billingDocumentItem.getVatPercent();
            final BigDecimal vatEuro = billingDocumentItem.getVatValueInEuro();

            // Wir unterstützen bis zu 2 unterschiedliche UST Sätze
            if (vatPercent.compareTo(BigDecimal.valueOf(0))!=0) {

                // In Dokument bislang aufgelaufene UST Sätze (bis zu 2) und deren Summe auslesen
                BigDecimal invoiceVat1Percent = BigDecimalTools.makeZeroIfNull(billingDocument.getVat1Percent());
                BigDecimal invoiceVat1SumInEuro = BigDecimalTools.makeZeroIfNull(billingDocument.getVat1SumInEuro());
                BigDecimal invoiceVat2Percent = BigDecimalTools.makeZeroIfNull(billingDocument.getVat2Percent());
                BigDecimal invoiceVat2SumInEuro = BigDecimalTools.makeZeroIfNull(billingDocument.getVat2SumInEuro());
                // Neuer UST Satz bereits in erstem oder zweiten UST Summenbetrag berücksichtigt?
                // Saetze numerisch vergleichen (compareTo): 20 und 20.0 sind ein Satz (261027-mm1)
                if (invoiceVat1Percent.compareTo(BigDecimal.valueOf(0))==0) {
                    invoiceVat1Percent = vatPercent;
                    billingDocument.setVat1Percent(vatPercent);
                } else if (invoiceVat1Percent.compareTo(vatPercent)!=0 &&
                        invoiceVat2Percent.compareTo(BigDecimal.valueOf(0))==0) {
                    invoiceVat2Percent = vatPercent;
                    billingDocument.setVat2Percent(vatPercent);
                }
                // Neuen UST Betrag im passenden UST Satz aufsummieren
                if (invoiceVat1Percent.compareTo(vatPercent)==0) {
                    billingDocument.setVat1SumInEuro(invoiceVat1SumInEuro.add(vatEuro));
                } else if (vatPercent.compareTo(invoiceVat2Percent)==0) {
                    billingDocument.setVat2SumInEuro(invoiceVat2SumInEuro.add(vatEuro));
                } else {
                    throw new VatRateLimitException(billingDocument.getRecipientParticipantNumber(),
                            invoiceVat1Percent, invoiceVat2Percent, vatPercent);
                }
            }
            BigDecimal netAmountInEuro = BigDecimalTools.makeZeroIfNull(billingDocument.getNetAmountInEuro());
            billingDocument.setNetAmountInEuro(netAmountInEuro.add(billingDocumentItem.getNetValue()));
            BigDecimal invoiceGrossAmountInEuro = BigDecimalTools.makeZeroIfNull(billingDocument.getGrossAmountInEuro());
            billingDocument.setGrossAmountInEuro(invoiceGrossAmountInEuro.add(billingDocumentItem.getGrossValue()));
        });

    }


}
