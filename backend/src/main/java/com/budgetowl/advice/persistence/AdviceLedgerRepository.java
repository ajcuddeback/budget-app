package com.budgetowl.advice.persistence;

import com.budgetowl.period.persistence.PeriodLedgerRepository;
import com.budgetowl.transaction.domain.Transaction;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * What Over by reads to say which account the spending past the plan was in
 * (docs/features/money-flow.md, "Over by"). <b>Read-only</b>: only {@code select}s.
 *
 * <p>Every table in each query carries its own {@code householdId = :householdId}, as {@link
 * PeriodLedgerRepository} does, and the unplanned rows are chosen by <b>its</b> predicates ({@link
 * PeriodLedgerRepository#OWNED}, {@link PeriodLedgerRepository#CARD_CHARGE_IN_PLAN}), so this split
 * by account cannot disagree with the total What's left subtracts. Each query is bounded by a month
 * or by the month's envelopes.
 */
public interface AdviceLedgerRepository extends Repository<Transaction, UUID> {

    /** The month's unplanned outflows, by account and day: the rows {@code notInPlan} sums. */
    @Query(
            """
            select new com.budgetowl.advice.persistence.AccountDayOutflow(
                       t.accountId, t.date, sum(t.amount))
            from Transaction t
            join Account a on a.id = t.accountId
            where t.householdId = :householdId
              and a.householdId = :householdId
              and a.currency = :currency
              and t.transferGroupId is null
              and t.balanceCorrection = false
              and t.amount < 0
              and t.date >= :from and t.date <= :to
              and not
            """
                    + PeriodLedgerRepository.OWNED
                    + """
              and not
            """
                    + PeriodLedgerRepository.CARD_CHARGE_IN_PLAN
                    + """
            group by t.accountId, t.date
            """)
    List<AccountDayOutflow> unplannedByAccountAndDay(
            @Param("householdId") UUID householdId,
            @Param("currency") String currency,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);

    /**
     * The entries of the given envelopes, by day and by the account each entry's transaction is in
     * (none for an entry recorded without one).
     */
    @Query(
            """
            select new com.budgetowl.advice.persistence.EnvelopeDaySpend(
                       e.envelopeId, t.accountId, e.date, sum(e.amount))
            from EnvelopeEntry e
            left join Transaction t
                   on t.id = e.transactionId and t.householdId = :householdId
            where e.householdId = :householdId
              and e.envelopeId in :envelopeIds
            group by e.envelopeId, t.accountId, e.date
            """)
    List<EnvelopeDaySpend> envelopeSpendByDay(
            @Param("householdId") UUID householdId,
            @Param("envelopeIds") Collection<UUID> envelopeIds);
}
