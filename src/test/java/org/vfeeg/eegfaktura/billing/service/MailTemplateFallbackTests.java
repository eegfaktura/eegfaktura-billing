package org.vfeeg.eegfaktura.billing.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.vfeeg.eegfaktura.billing.domain.BillingRun;
import org.vfeeg.eegfaktura.billing.repos.BillingDocumentFileRepository;
import org.vfeeg.eegfaktura.billing.repos.BillingDocumentItemRepository;
import org.vfeeg.eegfaktura.billing.repos.BillingDocumentRepository;
import org.vfeeg.eegfaktura.billing.repos.BillingRunRepository;
import org.vfeeg.eegfaktura.billing.repos.FileDataRepository;

import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.mockito.Mockito.when;

/**
 * {@code mailTemplateFallback} of a run: true when its mails went out (SENT) and that send used the default text
 * because the EEG's mail text could not be used (platform#280; column {@code mail_template_fallback} since CQ
 * 261205-mm1-2, the migration of stored protocols is in {@code MailTemplateFallbackMigrationTests}).
 */
@ExtendWith(MockitoExtension.class)
class MailTemplateFallbackTests {

    @Mock private BillingRunRepository billingRunRepository;
    @Mock private BillingDocumentRepository billingDocumentRepository;
    @Mock private BillingDocumentItemRepository billingDocumentItemRepository;
    @Mock private BillingDocumentFileRepository billingDocumentFileRepository;
    @Mock private FileDataRepository fileDataRepository;

    private BillingRunService service;

    @BeforeEach
    void setUp() {
        service = new BillingRunService(billingRunRepository, billingDocumentRepository,
                billingDocumentItemRepository, billingDocumentFileRepository, fileDataRepository);
    }

    @Test
    void sentRunWithTheFallback() {
        assertThat(fallback("SENT", true), is(true));
    }

    @Test
    void sentRunWithoutTheFallback() {
        assertThat(fallback("SENT", false), is(false));
    }

    @Test
    void failedOrRunningSendIsNoFallback() {
        assertThat(fallback("FAILED", true), is(false));
        assertThat(fallback("IN PROGRESS", true), is(false));
    }

    @Test
    void runWithoutMailRun() {
        assertThat(fallback(null, false), is(false));
    }

    private boolean fallback(String mailStatus, boolean templateFallback) {
        BillingRun run = new BillingRun();
        UUID id = UUID.randomUUID();
        run.setId(id);
        run.setMailStatus(mailStatus);
        run.setMailTemplateFallback(templateFallback);
        when(billingRunRepository.findById(id)).thenReturn(Optional.of(run));
        return service.get(id).isMailTemplateFallback();
    }
}
