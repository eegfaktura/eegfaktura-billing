package org.vfeeg.eegfaktura.billing.support;

import org.vfeeg.eegfaktura.billing.domain.BillingRun;
import org.vfeeg.eegfaktura.billing.model.DoBillingParams;
import org.vfeeg.eegfaktura.billing.model.DoBillingResults;
import org.vfeeg.eegfaktura.billing.service.BillingService;

/**
 * A billing run in the calling thread, in the steps of the REST path (accept, claim, execute), for tests that
 * assert on the result. Exceptions of the calculation propagate after the run is marked FAILED as the
 * asynchronous launcher does.
 */
public final class SyncBilling {

    private SyncBilling() {
    }

    public static DoBillingResults doBilling(BillingService billingService, DoBillingParams params) {
        BillingRun run = billingService.acceptBillingRun(params);
        if (!billingService.claimBillingRun(run.getId())) {
            throw new IllegalStateException("The run " + run.getId() + " could not be claimed");
        }
        try {
            return billingService.executeBillingRun(run.getId(), params);
        } catch (RuntimeException e) {
            // as the launcher: the committed RUNNING run must not stay behind
            billingService.markBillingRunFailed(run.getId(), "Abrechnung fehlgeschlagen: " + e.getMessage());
            throw e;
        }
    }
}
