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

    /**
     * Whether anything but a paycheck's receipt holds this transaction: a bill, a debt payment, a
     * goal contribution, an envelope entry, a metal entry, a sold asset, a cash back or an
     * investment move (0.10.2). A paycheck's recorded deposit that something else also counts is
     * not the paycheck's alone to delete ("Use this bank deposit instead").
     */
    @Query(
            """
            select case when count(t) > 0 then true else false end from Transaction t
            where t.householdId = :householdId and t.id = :transactionId and (
                exists (select 1 from BillOccurrence o
                        where o.householdId = :householdId and o.transactionId = t.id)
                or exists (select 1 from DebtPayment d
                           where d.householdId = :householdId and d.transactionId = t.id)
                or exists (select 1 from GoalContribution g
                           where g.householdId = :householdId and g.transactionId = t.id)
                or exists (select 1 from EnvelopeEntry e
                           where e.householdId = :householdId and e.transactionId = t.id)
                or exists (select 1 from MetalEntry m
                           where m.householdId = :householdId and m.transactionId = t.id)
                or exists (select 1 from Asset s
                           where s.householdId = :householdId and s.soldTransactionId = t.id)
                or exists (select 1 from CardCashBack k
                           where k.householdId = :householdId and k.transactionId = t.id)
                or exists (select 1 from InvestmentMove v
                           where v.householdId = :householdId and v.transactionId = t.id))
            """)
    boolean isHeldBesidesItsPaycheck(
            @Param("householdId") UUID householdId, @Param("transactionId") UUID transactionId);

    /**
     * The pick-lists' rows: money out (or, with {@code inflow}, money in), no transfer, in this
     * currency, in a date range, unowned.
     */
    String UNOWNED =
            """
            select t from Transaction t, Account a
            where t.householdId = :householdId
              and a.householdId = :householdId
              and a.id = t.accountId
              and a.currency = :currency
              and ((:inflow = true and t.amount > 0) or (:inflow = false and t.amount < 0))
              and t.transferGroupId is null
              and t.balanceCorrection = false
              and (:accountId is null or t.accountId = :accountId)
              and t.date >= :from and t.date <= :to
              and not\s
            """
                    + PeriodLedgerRepository.OWNED;

    /** From the date on, nearest first. */
    @Query(UNOWNED + " order by t.date asc, t.id asc")
    List<Transaction> unownedFrom(
            @Param("householdId") UUID householdId,
            @Param("inflow") boolean inflow,
            @Param("currency") String currency,
            @Param("accountId") UUID accountId,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to,
            Pageable page);

    /** Before the date, nearest first. */
    @Query(UNOWNED + " order by t.date desc, t.id desc")
    List<Transaction> unownedBefore(
            @Param("householdId") UUID householdId,
            @Param("inflow") boolean inflow,
            @Param("currency") String currency,
            @Param("accountId") UUID accountId,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to,
            Pageable page);
}
