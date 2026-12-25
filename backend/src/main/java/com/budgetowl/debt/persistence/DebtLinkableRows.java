package com.budgetowl.debt.persistence;

import com.budgetowl.transaction.domain.Transaction;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Whether a ledger row is free to be named as a debt payment's own movement (#170): what else in
 * the plan already owns it, and whether it is split. Read-only; every table in each query carries
 * its own {@code householdId = :householdId}.
 *
 * <p>A debt payment that names a row is how "Match to a bill or debt" says the money already moved
 * (ADR-0045): no second row is written. So a row another plan item, a card payment or a split
 * already accounts for must not also count the loan down.
 */
public interface DebtLinkableRows extends Repository<Transaction, UUID> {

    /**
     * Whether anything other than a debt payment's own {@code transaction_id} owns the row: a bill,
     * a paycheck, a goal, an envelope, a card payment (either leg, or the allocation that names
     * it), cash back, an asset bought or sold, money moved to or from an investment, or a debt
     * payment a bill's mark logged for it. The one-per-row look-up on {@code transaction_id} itself
     * is {@code DebtPaymentService.link}'s, with its own code.
     */
    @Query(
            """
            select count(t) > 0 from Transaction t
            where t.householdId = :householdId
              and t.id = :transactionId
              and (t.cardPaymentGroupId is not null
                   or exists (select 1 from BillOccurrence o
                              where o.householdId = :householdId and o.transactionId = t.id)
                   or exists (select 1 from IncomeReceipt r
                              where r.householdId = :householdId and r.transactionId = t.id)
                   or exists (select 1 from GoalContribution g
                              where g.householdId = :householdId and g.transactionId = t.id)
                   or exists (select 1 from EnvelopeEntry e
                              where e.householdId = :householdId and e.transactionId = t.id)
                   or exists (select 1 from CardItemPayment c
                              where c.householdId = :householdId and c.paymentId = t.id)
                   or exists (select 1 from CardCashBack k
                              where k.householdId = :householdId and k.transactionId = t.id)
                   or exists (select 1 from MetalEntry m
                              where m.householdId = :householdId and m.transactionId = t.id)
                   or exists (select 1 from Asset s
                              where s.householdId = :householdId and s.soldTransactionId = t.id)
                   or exists (select 1 from InvestmentMove v
                              where v.householdId = :householdId and v.transactionId = t.id)
                   or exists (select 1 from DebtPayment p
                              where p.householdId = :householdId
                                and p.planLinkTransactionId = t.id))
            """)
    boolean isOwnedElsewhere(
            @Param("householdId") UUID householdId, @Param("transactionId") UUID transactionId);

    /** Whether the row is split across categories (#96). */
    @Query(
            """
            select count(s) > 0 from TransactionSplit s
            where s.householdId = :householdId and s.transactionId = :transactionId
            """)
    boolean isSplit(
            @Param("householdId") UUID householdId, @Param("transactionId") UUID transactionId);
}
