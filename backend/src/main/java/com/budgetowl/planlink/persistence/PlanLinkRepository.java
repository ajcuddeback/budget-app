package com.budgetowl.planlink.persistence;

import com.budgetowl.period.persistence.PeriodLedgerRepository;
import com.budgetowl.transaction.domain.Transaction;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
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

    /** The pick-list's rows: money out, no transfer, in this currency, in a date range, unowned. */
    String UNOWNED_OUTFLOWS =
            """
            select t from Transaction t, Account a
            where t.householdId = :householdId
              and a.householdId = :householdId
              and a.id = t.accountId
              and a.currency = :currency
              and t.amount < 0
              and t.transferGroupId is null
              and t.balanceCorrection = false
              and (:accountId is null or t.accountId = :accountId)
              and t.date >= :from and t.date <= :to
              and not\s
            """
                    + PeriodLedgerRepository.OWNED;

    /** From the date on, nearest first. */
    @Query(UNOWNED_OUTFLOWS + " order by t.date asc, t.id asc")
    List<Transaction> unownedOutflowsFrom(
            @Param("householdId") UUID householdId,
            @Param("currency") String currency,
            @Param("accountId") UUID accountId,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to,
            Pageable page);

    /** Before the date, nearest first. */
    @Query(UNOWNED_OUTFLOWS + " order by t.date desc, t.id desc")
    List<Transaction> unownedOutflowsBefore(
            @Param("householdId") UUID householdId,
            @Param("currency") String currency,
            @Param("accountId") UUID accountId,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to,
            Pageable page);
}
