package org.vfeeg.eegfaktura.billing.service;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.vfeeg.eegfaktura.billing.repos.BillingDocumentRepository;
import org.vfeeg.eegfaktura.billing.domain.BillingDocumentType;
import org.vfeeg.eegfaktura.billing.model.BillingConfigDTO;
import org.vfeeg.eegfaktura.billing.model.BillingDocumentDTO;
import org.vfeeg.eegfaktura.billing.model.DoBillingResults;
import org.vfeeg.eegfaktura.billing.support.BillingRunFixture;
import org.vfeeg.eegfaktura.billing.support.BillingScenarioBase;

import java.util.UUID;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;

/** platform#305: the EEG's phone number on a document (and so in the mail contact block) follows the setting. */
class IssuerPhoneSettingTests extends BillingScenarioBase {

    private static final String PHONE = "+43 555 123456";

    @Autowired
    private BillingDocumentRepository documentRepository;

    @Test
    void phoneIsPrintedByDefaultAndLeftOutWhenSwitchedOff() {
        BillingRunFixture world = insert(world().master(consumer(1, "C1"), "100"), false);

        DoBillingResults withPhone = bill(world, true);
        assertThat(issuerPhone(withPhone), is(PHONE));
        assertThat(contactBlock(withPhone), containsString("Telefon: " + PHONE));

        UUID id = billingConfigService.getByTenantId(tenant).getId();
        BillingConfigDTO off = billingConfigService.get(id);
        off.setPrintIssuerPhone(false);
        billingConfigService.update(id, off);

        DoBillingResults withoutPhone = bill(world, false);
        assertThat(issuerPhone(withoutPhone), is(nullValue(String.class)));
        assertThat(contactBlock(withoutPhone), not(containsString("Telefon")));
        assertThat(contactBlock(withoutPhone), containsString("E-Mail: "));
    }

    /** The contact block of the mail text, built from the stored document. */
    private String contactBlock(DoBillingResults results) {
        return MailTemplateService.values(documentRepository.findByBillingRunId(results.getBillingRunId()).get(0))
                .get("eeg.contactBlock");
    }

    private String issuerPhone(DoBillingResults results) {
        BillingDocumentDTO invoice = documents(results.getBillingRunId()).stream()
                .filter(d -> d.getBillingDocumentType() == BillingDocumentType.INVOICE)
                .findFirst().orElseThrow();
        return invoice.getIssuerPhone();
    }
}
