package org.vfeeg.eegfaktura.billing.repos;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.vfeeg.eegfaktura.billing.domain.BillingRun;
import org.vfeeg.eegfaktura.billing.domain.BillingRunStatus;
import org.vfeeg.eegfaktura.billing.support.BillingScenarioBase;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

/**
 * CQ 261205-mm1-2, V1_22: a run whose stored send protocol holds the fallback note gets
 * {@code mail_template_fallback = true}, every other run keeps false. The rows are written as before V1_22 (flag
 * false), then the migration runs twice (it is idempotent).
 */
class MailTemplateFallbackMigrationTests extends BillingScenarioBase {

    // the wording of protocols stored before V1_22 (since 22.10.2026), written out on purpose
    private static final String STORED_NOTE = "HINWEIS: Die angepasste E-Mail-Vorlage konnte nicht verwendet werden, "
            + "es wurde der Standardtext versendet. ";

    @Autowired
    private BillingRunRepository billingRunRepository;

    @Test
    void runsWithTheNoteInTheirProtocolGetTheFlag() throws IOException {
        UUID sentWithNote = run("Abr_YM-2026-1", "SENT",
                "Send mail start at 2026-11-28T10:00+01:00: " + STORED_NOTE + "a@example.org OK,Send mail finished");
        UUID failedWithNote = run("Abr_YM-2026-2", "FAILED",
                "Send mail start at …: " + STORED_NOTE + "a@example.org FEHLER,Send mail finished at …");
        UUID sentWithoutNote = run("Abr_YM-2026-3", "SENT",
                "Send mail start at …: a@example.org OK,Send mail finished");
        UUID neverMailed = run("Abr_YM-2026-4", null, null);

        migrate();
        migrate();

        assertThat(flag(sentWithNote), is(true));
        assertThat(flag(failedWithNote), is(true)); // the answer still needs SENT (BillingRunService)
        assertThat(flag(sentWithoutNote), is(false));
        assertThat(flag(neverMailed), is(false));
    }

    private void migrate() throws IOException {
        jdbc.execute(new ClassPathResource("db/migration/V1_22__migration.sql")
                .getContentAsString(StandardCharsets.UTF_8));
    }

    private UUID run(String identifier, String mailStatus, String protocol) {
        BillingRun run = new BillingRun();
        run.setTenantId(tenant);
        run.setClearingPeriodType(PERIOD_TYPE);
        run.setClearingPeriodIdentifier(identifier);
        run.setRunStatus(BillingRunStatus.DONE);
        run.setMailStatus(mailStatus);
        run.setSendMailProtocol(protocol);
        UUID id = billingRunRepository.save(run).getId();
        // as written before V1_22
        jdbc.update("update billing_run set mail_template_fallback = false where id = ?", id);
        return id;
    }

    private boolean flag(UUID id) {
        return jdbc.queryForObject("select mail_template_fallback from billing_run where id = ?", Boolean.class, id);
    }
}
