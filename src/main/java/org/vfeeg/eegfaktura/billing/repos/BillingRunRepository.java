package org.vfeeg.eegfaktura.billing.repos;

import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.vfeeg.eegfaktura.billing.domain.BillingRun;
import org.vfeeg.eegfaktura.billing.domain.BillingRunStatus;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;


public interface BillingRunRepository extends JpaRepository<BillingRun, UUID> {

    List<BillingRun> findByTenantIdIgnoreCaseAndRunStatus(String tenantId, BillingRunStatus runStatus);

    /**
     * The final runs that count (DONE with documents) of the community, tenant compared case-insensitively: the
     * overlap check of a final run and the settlement state read the same runs.
     */
    @Query("select b from BillingRun b where upper(b.tenantId) = upper(:tenantId)"
            + " and b.runStatus = org.vfeeg.eegfaktura.billing.domain.BillingRunStatus.DONE"
            + " and exists (select d.id from BillingDocument d where d.billingRun = b)")
    List<BillingRun> findFinalRunsWithDocuments(@Param("tenantId") String tenantId);

    /**
     * Runs of the community (tenant compared case-insensitively) with at least one mailed document, newest mail run
     * first: the send reports (platform#252). Runs mailed before the outcome was stored have none and are not listed.
     */
    @Query("select b from BillingRun b where upper(b.tenantId) = upper(:tenantId)"
            + " and exists (select d.id from BillingDocument d where d.billingRun = b and d.mailOutcome is not null)"
            + " order by b.mailStatusDateTime desc nulls first, b.dateCreated desc")
    List<BillingRun> findMailReportRuns(@Param("tenantId") String tenantId, Pageable pageable);

    /** The run of the id if at least one of its documents has a mail outcome: the send report of one run (platform#309). */
    @Query("select b from BillingRun b where b.id = :id"
            + " and exists (select d.id from BillingDocument d where d.billingRun = b and d.mailOutcome is not null)")
    Optional<BillingRun> findMailReportRun(@Param("id") UUID id);

    List<BillingRun> findByTenantIdAndClearingPeriodTypeAndClearingPeriodIdentifier(String tenantId,
                                                                                    String clearingPeriodType,
                                                                                    String clearingPeriodIdentifier);

    /**
     * Atomarer Claim fuer den asynchronen Abrechnungslauf: setzt RUNNING nur,
     * wenn der Lauf aktuell NEW oder FAILED ist (genau ein Gewinner bei
     * konkurrierenden Starts, auch ueber mehrere Replicas).
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update BillingRun b set b.runStatus = org.vfeeg.eegfaktura.billing.domain.BillingRunStatus.RUNNING, "
            + "b.runStatusDateTime = :now, b.errorSummary = null "
            + "where b.id = :id and b.runStatus in (org.vfeeg.eegfaktura.billing.domain.BillingRunStatus.NEW, "
            + "org.vfeeg.eegfaktura.billing.domain.BillingRunStatus.FAILED)")
    int claimRun(@Param("id") UUID id, @Param("now") LocalDateTime now);

    /**
     * Setzt einen zuvor geclaimten Lauf (RUNNING) auf den uebergebenen Status
     * zurueck - fuer den Rollback, wenn der Executor den Lauf ablehnt, sowie
     * fuer die FAILED-Markierung aus dem Async-Wrapper.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update BillingRun b set b.runStatus = :to, b.runStatusDateTime = :now, b.errorSummary = :errorSummary "
            + "where b.id = :id and b.runStatus = org.vfeeg.eegfaktura.billing.domain.BillingRunStatus.RUNNING")
    int releaseClaim(@Param("id") UUID id, @Param("to") BillingRunStatus to,
                     @Param("errorSummary") String errorSummary, @Param("now") LocalDateTime now);

    /** The runs of every community in this status: for the recovery at start only, not for requests. */
    List<BillingRun> findByRunStatus(BillingRunStatus runStatus);

    /**
     * Sets the run to FAILED if it is still RUNNING and was claimed before {@code startedAt} (or has no claim time):
     * its calculation died with an earlier process (tracking billing 261105-mm1, eegfaktura-dev#54 #11). FAILED can
     * be claimed again, so the run can be restarted.
     */
    @Modifying
    @Transactional
    @Query("update BillingRun b set b.runStatus = org.vfeeg.eegfaktura.billing.domain.BillingRunStatus.FAILED, "
            + "b.runStatusDateTime = :now, b.errorSummary = :errorSummary "
            + "where b.id = :id and b.runStatus = org.vfeeg.eegfaktura.billing.domain.BillingRunStatus.RUNNING "
            + "and (b.runStatusDateTime is null or b.runStatusDateTime < :startedAt)")
    int failRunning(@Param("id") UUID id, @Param("startedAt") LocalDateTime startedAt,
                    @Param("errorSummary") String errorSummary, @Param("now") LocalDateTime now);

    /** The run with its row locked until the transaction ends: its status cannot change under a deletion. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from BillingRun b where b.id = :id")
    Optional<BillingRun> findForDeletion(@Param("id") UUID id);

    /** Atomic claim of the mail run: only a run without a status or one that sent nothing (exactly one winner). */
    @Modifying
    @Transactional
    @Query("update BillingRun b set b.mailStatus = :status "
            + "where b.id = :id and (b.mailStatus is null or b.mailStatus = '' or b.mailStatus = 'FAILED')")
    int claimMailRun(@Param("id") UUID id, @Param("status") String status);

}
