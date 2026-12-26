package com.budgetowl.debt.persistence;

import com.budgetowl.debt.domain.CardPaymentExtra;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * What card payments count toward planned extras (V92, #172). Every method takes a {@code
 * householdId}, as everywhere (ADR-0017): an id from a request is a lookup key, never the
 * predicate.
 *
 * <p>The sums here are the card half of what {@link DebtPaymentRepository} sums for debt payments;
 * {@code PlannedExtraLedger} and the link checks add the two, so every reader agrees.
 */
public interface CardPaymentExtraRepository extends Repository<CardPaymentExtra, UUID> {

    CardPaymentExtra saveAndFlush(CardPaymentExtra row);

    @Query(
            """
            select e from CardPaymentExtra e
            where e.householdId = :householdId
              and e.transactionId = :transactionId
            """)
    Optional<CardPaymentExtra> findByTransaction(
            @Param("householdId") UUID householdId, @Param("transactionId") UUID transactionId);

    @Query(
            """
            select e from CardPaymentExtra e
            where e.householdId = :householdId
              and e.transactionId in :transactionIds
            """)
    List<CardPaymentExtra> findByTransactions(
            @Param("householdId") UUID householdId,
            @Param("transactionIds") Collection<UUID> transactionIds);

    /** How much card payments count toward each planned extra of the household. */
    @Query(
            """
            select new com.budgetowl.debt.persistence.PlannedExtraPaid(
                       e.plannedExtraId, sum(e.part))
            from CardPaymentExtra e
            where e.householdId = :householdId
              and e.plannedExtraId is not null
            group by e.plannedExtraId
            """)
    List<PlannedExtraPaid> plannedExtraPaid(@Param("householdId") UUID householdId);

    /**
     * What the card payments counted toward one planned extra carry, but one: the sum a new count
     * is checked against, taken while the planned extra's row is locked. Null for none.
     */
    @Query(
            """
            select sum(e.part) from CardPaymentExtra e
            where e.householdId = :householdId
              and e.plannedExtraId = :plannedExtraId
              and e.transactionId <> :exceptTransactionId
            """)
    BigDecimal plannedExtraPaidExcept(
            @Param("householdId") UUID householdId,
            @Param("plannedExtraId") UUID plannedExtraId,
            @Param("exceptTransactionId") UUID exceptTransactionId);

    /** How many card payments count toward a planned extra: a row with any cannot move. */
    @Query(
            """
            select count(e) from CardPaymentExtra e
            where e.householdId = :householdId
              and e.plannedExtraId = :plannedExtraId
            """)
    long countLinkedToPlannedExtra(
            @Param("householdId") UUID householdId, @Param("plannedExtraId") UUID plannedExtraId);

    /**
     * What card payments dated in a range count toward planned extras, per debt: added to the debt
     * payments' parts, the current month's already paid that the projection takes out of the
     * regular month (ADR-0057). Dated on the card's leg, the one date the payment has.
     */
    @Query(
            """
            select new com.budgetowl.debt.persistence.DebtPlannedPart(e.debtId, sum(e.part))
            from CardPaymentExtra e, Transaction t
            where e.householdId = :householdId
              and t.householdId = :householdId
              and t.id = e.transactionId
              and e.plannedExtraId is not null
              and t.date >= :from
              and t.date <= :to
            group by e.debtId
            """)
    List<DebtPlannedPart> plannedPartsByDebt(
            @Param("householdId") UUID householdId,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);

    /**
     * Card payments between two dates nothing has been said about yet: money arriving on an open
     * card from an account that is not a card, in the card's currency. Newest first. The question
     * "Count the extra?" is asked about these, when the card's debt has a planned extra open that
     * month.
     */
    @Query(
            """
            select new com.budgetowl.debt.persistence.CardPaymentLeg(
                       t.id, t.transferGroupId, a.id, a.name, t.date, t.amount, f.id, f.name,
                       a.currency)
            from Transaction t, Account a, Transaction o, Account f
            where t.householdId = :householdId
              and a.householdId = :householdId
              and o.householdId = :householdId
              and f.householdId = :householdId
              and a.id = t.accountId
              and a.type = com.budgetowl.account.domain.AccountType.CREDIT_CARD
              and a.archived = false
              and t.amount > 0
              and t.transferGroupId is not null
              and t.date >= :from
              and t.date <= :to
              and o.transferGroupId = t.transferGroupId
              and o.id <> t.id
              and f.id = o.accountId
              and f.type <> com.budgetowl.account.domain.AccountType.CREDIT_CARD
              and f.currency = a.currency
              and not exists (
                  select 1 from CardPaymentExtra e
                  where e.householdId = :householdId and e.transactionId = t.id)
            order by t.date desc, t.id asc
            """)
    List<CardPaymentLeg> unansweredBetween(
            @Param("householdId") UUID householdId,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to,
            Pageable page);

    /** One card payment, by its transfer: the card's leg and where the money came from. */
    @Query(
            """
            select new com.budgetowl.debt.persistence.CardPaymentLeg(
                       t.id, t.transferGroupId, a.id, a.name, t.date, t.amount, f.id, f.name,
                       a.currency)
            from Transaction t, Account a, Transaction o, Account f
            where t.householdId = :householdId
              and a.householdId = :householdId
              and o.householdId = :householdId
              and f.householdId = :householdId
              and t.transferGroupId = :transferGroupId
              and a.id = t.accountId
              and a.type = com.budgetowl.account.domain.AccountType.CREDIT_CARD
              and t.amount > 0
              and o.transferGroupId = t.transferGroupId
              and o.id <> t.id
              and f.id = o.accountId
              and f.type <> com.budgetowl.account.domain.AccountType.CREDIT_CARD
              and f.currency = a.currency
            """)
    Optional<CardPaymentLeg> findLeg(
            @Param("householdId") UUID householdId, @Param("transferGroupId") UUID transferGroupId);

    /** Removes what these legs said, before their transfer is undone or split. */
    @Modifying(flushAutomatically = true)
    @Query(
            """
            delete from CardPaymentExtra e
            where e.householdId = :householdId
              and e.transactionId in :transactionIds
            """)
    int deleteByTransactions(
            @Param("householdId") UUID householdId,
            @Param("transactionIds") Collection<UUID> transactionIds);
}
