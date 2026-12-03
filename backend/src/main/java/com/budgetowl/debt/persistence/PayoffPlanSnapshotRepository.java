package com.budgetowl.debt.persistence;

import com.budgetowl.debt.domain.PayoffPlanSnapshot;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.repository.Repository;

/**
 * What the plan projected when it last changed.
 *
 * <p><b>Write-once.</b> There is no update and no delete: a snapshot that could be rewritten is not
 * a record of what was true, and one that can be deleted is a comparison that quietly disappears.
 *
 * <p>Read since #73 for the plan's history: the first snapshot is the day the plan started, and the
 * run of them in one currency is the markers on the timeline. Both reads are scoped to the
 * household, like every financial query.
 */
public interface PayoffPlanSnapshotRepository extends Repository<PayoffPlanSnapshot, UUID> {

    PayoffPlanSnapshot save(PayoffPlanSnapshot snapshot);

    /**
     * The household's earliest plan snapshot in any currency: the day its plan began. A snapshot a
     * planned extra wrote (ADR-0057) is not a plan, so it does not start one.
     */
    Optional<PayoffPlanSnapshot> findFirstByHouseholdIdAndCauseOrderByTakenAtAscIdAsc(
            UUID householdId, PayoffPlanSnapshot.Cause cause);

    /** Whether a snapshot in this currency was already written at this instant. */
    boolean existsByHouseholdIdAndTakenAtAndCurrency(
            UUID householdId, java.time.Instant takenAt, String currency);

    /** One currency's snapshots of one cause, oldest first. */
    List<PayoffPlanSnapshot> findByHouseholdIdAndCurrencyAndCauseOrderByTakenAtAscIdAsc(
            UUID householdId, String currency, PayoffPlanSnapshot.Cause cause);

    /** One currency's snapshots, oldest first. A plan change writes one row per currency. */
    List<PayoffPlanSnapshot> findByHouseholdIdAndCurrencyOrderByTakenAtAscIdAsc(
            UUID householdId, String currency);
}
