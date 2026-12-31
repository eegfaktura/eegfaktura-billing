package org.vfeeg.eegfaktura.billing.domain;

import jakarta.persistence.*;
import lombok.*;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;


@Entity
@EntityListeners(AuditingEntityListener.class)
@Getter
@Setter
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class BillingDocument {

    @Id
    @Column(nullable = false, updatable = false)
    @GeneratedValue
    private UUID id;

    @Column
    private String documentNumber;

    @Column
    private LocalDate documentDate;

    @Column
    private String status;

    @Column
    private String clearingPeriodType;

    @Column
    private String beforeItemsText;

    @Column
    private String afterItemsText;

    @Column
    private String termsText;

    @Column
    private String footerText;

    @Column
    private String tenantId;

    @Column
    private String participantId;

    @Column
    private String recipientName;

    @Column
    private String recipientFirstname;

    @Column
    private String recipientLastname;

    @Column
    private String recipientParticipantNumber;

    @Column
    private String recipientAddressLine1;

    @Column
    private String recipientAddressLine2;

    @Column
    private String recipientAddressLine3;

    @Column
    private String recipientBankName;

    @Column
    private String recipientBankIban;

    @Column
    private String recipientBankOwner;

    @Column
    private String recipientSepaMandateReference;

    @Column
    private LocalDate recipientSepaMandateIssueDate;

    @Column
    private String recipientSepaDirectDebit; // Einzugsart (B2B oder CORE) Mitglieds

    @Column
    private String recipientEmail;

    @Column
    private String recipientTaxId;

    @Column
    private String recipientVatId;

    @Column
    private String issuerName;

    @Column
    private String issuerAddressLine1;

    @Column
    private String issuerAddressLine2;

    @Column
    private String issuerAddressLine3;

    @Column
    private String issuerPhone;

    @Column
    private String issuerMail;

    @Column
    private String issuerWebsite;

    @Column
    private String issuerTaxId;

    @Column
    private String issuerVatId;

    @Column
    private String issuerCompanyRegisterNumber;

    // Rechtsform der Gemeinschaft beim Erstellen (verein, genossenschaft, gesellschaft, keine), waehlt die
    // Bezeichnung der Registernummer; null bei Belegen vor platform#263 ("Firmennummer")
    @Column
    private String issuerLegalForm;

    @Column
    private String issuerBankName;

    @Column
    private String issuerBankIBAN;

    @Column
    private String issuerBankOwner;

    @Column
    private String issuerBankCreditorId; // Creditor ID Mitglied

    // Explicit name: since Hibernate 7 the default naming strategy puts an underscore after a digit
    // (vat1_percent); the column was created as vat1percent.
    @Column(name = "vat1percent")
    private BigDecimal vat1Percent;

    @Column(name = "vat1sum_in_euro")
    private BigDecimal vat1SumInEuro;

    @Column(name = "vat2percent")
    private BigDecimal vat2Percent;

    @Column(name = "vat2sum_in_euro")
    private BigDecimal vat2SumInEuro;

    @Column
    private BigDecimal netAmountInEuro;

    @Column
    private BigDecimal grossAmountInEuro;

    @Column
    private String clearingPeriodIdentifier;

    @Column
    private BillingDocumentType billingDocumentType;

    /** Outcome of the last mail hand-over; null = never mailed (platform#252). Written only by the mail run. */
    @Column
    @Enumerated(EnumType.STRING)
    private MailOutcome mailOutcome;

    @Column
    private OffsetDateTime mailOutcomeAt;

    /** Short German reason for the EEG, e.g. the address parts that were left out. */
    @Column
    private String mailOutcomeDetail;

    @ManyToOne(fetch = FetchType.LAZY)
    private BillingRun billingRun;

    @CreatedDate
    @Column(nullable = false, updatable = false)
    private OffsetDateTime dateCreated;

    @LastModifiedDate
    @Column(nullable = false)
    private OffsetDateTime lastUpdated;


    public static String getDocumentTypeName(BillingDocumentType billingDocumentType) {
        return switch(billingDocumentType) {
            case INVOICE -> "Rechnung";
            case CREDIT_NOTE, CREDIT_NOTE_RC -> "Gutschrift";
            case INFO -> "Information";
            default -> "Dokument";
        };
    }


}
