package com.budgetowl.planlink.persistence;

import com.budgetowl.period.persistence.PeriodLedgerRepository;
import com.budgetowl.transaction.domain.Transaction;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** What owns a transaction. Every method names a household. */
public interface PlanLinkRepository extends Repository<Transaction, UUID> {

    /**
     * Whether anything in the plan owns this transaction: an envelope entry, a bill, a debt
     * payment, a goal contribution, a paycheck or an asset sale. It is the very predicate What's
     * left uses for "owned" (ADR-0064), so a row is attachable exactly when it counts as unplanned.
     */
    @Query(
            "select case when count(t) > 0 then true else false end from Transaction t"
                    + " where t.householdId = :householdId and t.id = :transactionId and "
                    + PeriodLedgerRepository.OWNED)
    boolean isOwned(
            @Param("householdId") UUID householdId, @Param("transactionId") UUID transactionId);
}
