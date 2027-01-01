package com.budgetowl.period.persistence;

import com.budgetowl.transaction.domain.Transaction;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * What the month's unplanned-spending figure reads from the ledger (ADR-0064). <b>Read-only by
 * construction</b>: only {@code select}s, held by {@code PeriodArchitectureTest}.
 *
 * <p><b>Every table in each query carries its own {@code householdId = :householdId}</b>, the
 * reporting precedent: the composite foreign keys stop a row <em>referencing</em> another
 * household's and do nothing for a {@code WHERE} that forgot a table.
 *
 * <p>The row filters here are the ones that cannot be argued with: household, currency, transfer,
 * date, and what another plan record owns. A category is a label and never decides what counts
 * (ADR-0064, amended). Each query below is bounded by a date range or a page.
 */
public interface PeriodLedgerRepository extends Repository<Transaction, UUID> {

    /**
     * A row that something in the plan already owns, so it is that item's money and not unplanned:
     * a bill payment, a debt payment, a goal contribution or withdrawal, an envelope entry, a
     * paycheck, the sale of an asset (money in, and not income), cash back a card earned (money in,
     * and neither income nor a refund; #148), or money moved to or from an investment (#161: What's
     * left counts it as its own term, {@code movedToInvestments}). A <em>purchase</em> of an asset
     * is deliberately not here: gold bought from checking leaves the account and is not free to
     * spend.
     */
    String OWNED =
            """
            (exists (select 1 from BillOccurrence o
                     where o.householdId = :householdId and o.transactionId = t.id)
             or exists (select 1 from DebtPayment d
                        where d.householdId = :householdId and d.transactionId = t.id)
             or exists (select 1 from GoalContribution g
                        where g.householdId = :householdId and g.transactionId = t.id)
             or exists (select 1 from EnvelopeEntry e
                        where e.householdId = :householdId and e.transactionId = t.id)
             or exists (select 1 from IncomeReceipt r
                        where r.householdId = :householdId and r.transactionId = t.id)
             or exists (select 1 from MetalEntry m
                        where m.householdId = :householdId and m.transactionId = t.id
                          and m.kind = com.budgetowl.asset.domain.MetalEntryKind.SOLD)
             or exists (select 1 from Asset s
                        where s.householdId = :householdId and s.soldTransactionId = t.id)
             or exists (select 1 from CardCashBack k
                        where k.householdId = :householdId and k.transactionId = t.id)
             or exists (select 1 from InvestmentMove v
                        where v.householdId = :householdId and v.transactionId = t.id))
            """;

    /**
     * Interest or an annual fee on a card that is a debt in the plan: unarchived, in the base
     * currency, not paid off, with its balance read from the account. The debt's payments and the
     * plan's minimum already carry it.
     */
    String CARD_CHARGE_IN_PLAN =
            """
            (t.cardCharge is not null
             and exists (select 1 from Debt c
                         where c.householdId = :householdId
                           and c.accountId = t.accountId
                           and c.balanceFromAccount = true
                           and c.archived = false
                           and c.currency = :currency
                           and c.paidOffAt is null))
            """;

    /**
     * Base-currency, non-transfer rows in the range that no plan record owns, grouped by day and
     * category with outflows and inflows summed apart.
     */
    @Query(
            """
            select new com.budgetowl.period.persistence.SpendingGroup(
                       t.date, t.categoryId,
                       sum(case when t.amount < 0 then t.amount else 0 end),
                       sum(case when t.amount > 0 then t.amount else 0 end),
                       sum(case when t.amount < 0 then 1L else 0L end))
            from Transaction t
            join Account a on a.id = t.accountId
            where t.householdId = :householdId
              and a.householdId = :householdId
              and a.currency = :currency
              and t.transferGroupId is null
              and t.balanceCorrection = false
              and t.date >= :from and t.date <= :to
              and t.id not in :heldOut
              and not
            """
                    + OWNED
                    + """
              and not
            """
                    + CARD_CHARGE_IN_PLAN
                    + """
            group by t.date, t.categoryId
            """)
    List<SpendingGroup> spendingGroups(
            @Param("householdId") UUID householdId,
            @Param("currency") String currency,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to,
            @Param("heldOut") Collection<UUID> heldOut);

    /**
     * The largest outflows among the rows {@link #spendingGroups} sums, for the breakdown. Largest
     * first; the caller's page bounds it.
     */
    @Query(
            """
            select new com.budgetowl.period.persistence.SpendingItem(
                       t.id, t.date, p.name, a.name, t.amount)
            from Transaction t
            join Account a on a.id = t.accountId
            left join Payee p on p.id = t.payeeId
            where t.householdId = :householdId
              and a.householdId = :householdId
              and (t.payeeId is null or p.householdId = :householdId)
              and a.currency = :currency
              and t.transferGroupId is null
              and t.balanceCorrection = false
              and t.amount < 0
              and t.date >= :from and t.date <= :to
              and t.id not in :heldOut
              and not
            """
                    + OWNED
                    + """
              and not
            """
                    + CARD_CHARGE_IN_PLAN
                    + """
            order by t.amount asc, t.date desc, t.id asc
            """)
    List<SpendingItem> largestItems(
            @Param("householdId") UUID householdId,
            @Param("currency") String currency,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to,
            @Param("heldOut") Collection<UUID> heldOut,
            Pageable pageable);

    /**
     * Which of {@code ids} are among the rows {@link #spendingGroups} sums: the same filters, from
     * the same predicates, so a caller adjusting a total for one row cannot disagree with the query
     * that built it about whether the row was in it.
     */
    @Query(
            """
            select t.id
            from Transaction t
            join Account a on a.id = t.accountId
            where t.householdId = :householdId
              and a.householdId = :householdId
              and a.currency = :currency
              and t.transferGroupId is null
              and t.balanceCorrection = false
              and t.id in :ids
              and t.id not in :heldOut
              and not
            """
                    + OWNED
                    + """
              and not
            """
                    + CARD_CHARGE_IN_PLAN)
    List<UUID> countedAmong(
            @Param("householdId") UUID householdId,
            @Param("currency") String currency,
            @Param("ids") Collection<UUID> ids,
            @Param("heldOut") Collection<UUID> heldOut);

    /**
     * What was taken out of goals that count in {@code left}, recorded against {@code period}: the
     * withdrawals' total, as a negative number, or nothing. Unarchived goals in the base currency
     * only, the goals the goals term counts.
     */
    @Query(
            """
            select sum(c.amount)
            from GoalContribution c
            join Goal g on g.id = c.goalId
            where c.householdId = :householdId
              and g.householdId = :householdId
              and g.billId is null
              and g.archived = false
              and g.currency = :currency
              and c.period = :period
              and c.amount < 0
            """)
    Optional<BigDecimal> goalWithdrawals(
            @Param("householdId") UUID householdId,
            @Param("currency") String currency,
            @Param("period") LocalDate period);

    /**
     * Money moved to investments in {@code [from, to]}, less what came back out of them, from the
     * base currency's accounts (#161): positive when more went in. The rows' own amounts.
     */
    @Query(
            """
            select sum(-t.amount)
            from InvestmentMove m
            join Transaction t on t.id = m.transactionId
            join Account a on a.id = t.accountId
            where m.householdId = :householdId
              and t.householdId = :householdId
              and a.householdId = :householdId
              and a.currency = :currency
              and t.date >= :from and t.date <= :to
            """)
    Optional<BigDecimal> movedToInvestments(
            @Param("householdId") UUID householdId,
            @Param("currency") String currency,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);
}
