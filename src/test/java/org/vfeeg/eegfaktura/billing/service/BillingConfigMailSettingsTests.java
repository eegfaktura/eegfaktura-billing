package org.vfeeg.eegfaktura.billing.service;

import org.junit.jupiter.api.Test;
import org.vfeeg.eegfaktura.billing.model.BillingConfigDTO;
import org.vfeeg.eegfaktura.billing.support.BillingScenarioBase;

import java.util.UUID;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

/**
 * platform#252 (copy to the EEG) and platform#305 (phone number on the document): the two settings of the billing
 * configuration, their defaults and the update of an older web that does not send them (the phone number on the
 * document: {@link IssuerPhoneSettingTests}).
 */
class BillingConfigMailSettingsTests extends BillingScenarioBase {

    @Test
    void createWithoutTheSettingsGetsTheDefaults() {
        insert(world().master(consumer(1, "C1"), "100"), false);

        BillingConfigDTO stored = billingConfigService.getByTenantId(tenant);

        assertThat(stored.getCcToEeg(), is(false));
        assertThat(stored.getPrintIssuerPhone(), is(true));
    }

    @Test
    void updateStoresTheSettingsAndAnUpdateWithoutThemKeepsThem() {
        insert(world().master(consumer(1, "C1"), "100"), false);
        UUID id = billingConfigService.getByTenantId(tenant).getId();

        BillingConfigDTO set = billingConfigService.get(id);
        set.setCcToEeg(true);
        set.setPrintIssuerPhone(false);
        billingConfigService.update(id, set);
        assertThat(billingConfigService.get(id).getCcToEeg(), is(true));
        assertThat(billingConfigService.get(id).getPrintIssuerPhone(), is(false));

        // an older web sends neither field: the stored values stay
        BillingConfigDTO olderWeb = billingConfigService.get(id);
        olderWeb.setCcToEeg(null);
        olderWeb.setPrintIssuerPhone(null);
        olderWeb.setFooterText("geaendert");
        billingConfigService.update(id, olderWeb);
        BillingConfigDTO after = billingConfigService.get(id);
        assertThat(after.getFooterText(), is("geaendert"));
        assertThat(after.getCcToEeg(), is(true));
        assertThat(after.getPrintIssuerPhone(), is(false));

        // and the reverse values are stored as well
        after.setCcToEeg(false);
        after.setPrintIssuerPhone(true);
        billingConfigService.update(id, after);
        assertThat(billingConfigService.get(id).getCcToEeg(), is(false));
        assertThat(billingConfigService.get(id).getPrintIssuerPhone(), is(true));
    }
}
