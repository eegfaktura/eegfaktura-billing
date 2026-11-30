package org.vfeeg.eegfaktura.billing.util;

import org.junit.jupiter.api.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;

/** Label of the register number by legal form and removal of a typed label (platform#263). */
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

    @Test
    void aTypedLabelIsRemoved() {
        assertThat(CompanyRegisterNumberTools.stripTypedLabel("ZVR-Zahl: 123"), is("123"));
        assertThat(CompanyRegisterNumberTools.stripTypedLabel("zvr: 123"), is("123"));
        assertThat(CompanyRegisterNumberTools.stripTypedLabel("ZVR-Nr.: 1446617102"), is("1446617102"));
        assertThat(CompanyRegisterNumberTools.stripTypedLabel("  ZVR-Zahl :1446617102 "), is("1446617102"));
        assertThat(CompanyRegisterNumberTools.stripTypedLabel("Firmenbuchnummer: FN 123456a"), is("FN 123456a"));
        assertThat(CompanyRegisterNumberTools.stripTypedLabel("FIRMENNUMMER: 4711"), is("4711"));
        assertThat(CompanyRegisterNumberTools.stripTypedLabel("Registernummer: 99"), is("99"));
    }

    @Test
    void aLabelWithoutNumberLeavesNothing() {
        assertThat(CompanyRegisterNumberTools.stripTypedLabel("ZVR-Zahl:"), is(""));
        assertThat(CompanyRegisterNumberTools.stripTypedLabel("ZVR-Zahl: "), is(""));
    }

    /** "FN" belongs to how the Firmenbuchnummer is written in Austria. */
    @Test
    void numbersWithoutTypedLabelStay() {
        assertThat(CompanyRegisterNumberTools.stripTypedLabel("FN 123456a"), is("FN 123456a"));
        assertThat(CompanyRegisterNumberTools.stripTypedLabel("FN4321A"), is("FN4321A"));
        assertThat(CompanyRegisterNumberTools.stripTypedLabel("1446617102"), is("1446617102"));
        assertThat(CompanyRegisterNumberTools.stripTypedLabel("ZVR 1446617102"), is("ZVR 1446617102"));
        assertThat(CompanyRegisterNumberTools.stripTypedLabel(null), is(nullValue()));
    }
}
