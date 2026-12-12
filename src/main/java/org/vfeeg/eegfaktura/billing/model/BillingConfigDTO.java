package org.vfeeg.eegfaktura.billing.model;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;


@Getter
@Setter
public class BillingConfigDTO {

    private UUID id;
    @NotNull
    private String tenantId;
    private UUID headerImageFileDataId;
    private UUID footerImageFileDataId;
    private boolean isCreateCreditNotesForAllProducers;
    // null in a request = unchanged (an older web does not send these two); a response always has them
    private Boolean ccToEeg;
    private Boolean printIssuerPhone;
    private String beforeItemsTextInvoice;
    private String beforeItemsTextCreditNote;
    private String beforeItemsTextInfo;
    private String afterItemsTextInvoice;
    private String afterItemsTextCreditNote;
    private String afterItemsTextInfo;
    private String termsTextInvoice;
    private String termsTextCreditNote;
    private String termsTextInfo;
    private String footerText;
    private int documentNumberSequenceLength;
    private UUID customTemplateFileDataId;
    private String invoiceNumberPrefix;
    private Long invoiceNumberStart;
    private String creditNoteNumberPrefix;
    private Long creditNoteNumberStart;
}
