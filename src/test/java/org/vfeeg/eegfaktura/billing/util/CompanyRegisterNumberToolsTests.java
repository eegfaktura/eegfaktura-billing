package org.vfeeg.eegfaktura.billing.util;

import org.junit.jupiter.api.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

/** Label of the register number by legal form (platform#263). */
class CompanyRegisterNumberToolsTests {

    @Test
    void labelFollowsTheLegalForm() {
        assertThat(CompanyRegisterNumberTools.labelFor("verein"), is("ZVR-Zahl"));
        assertThat(CompanyRegisterNumberTools.labelFor("genossenschaft"), is("Firmenbuchnummer"));
        assertThat(CompanyRegisterNumberTools.labelFor("gesellschaft"), is("Firmenbuchnummer"));
        assertThat(CompanyRegisterNumberTools.labelFor("keine"), is("Registernummer"));
    }

    /** Documents created before platform#263 have no legal form and keep their print image. */
    @Test
    void withoutLegalFormTheLabelStaysFirmennummer() {
        assertThat(CompanyRegisterNumberTools.labelFor(null), is("Firmennummer"));
    }

    @Test
    void anUnknownLegalFormKeepsFirmennummer() {
        assertThat(CompanyRegisterNumberTools.labelFor(""), is("Firmennummer"));
        assertThat(CompanyRegisterNumberTools.labelFor("stiftung"), is("Firmennummer"));
    }
}
