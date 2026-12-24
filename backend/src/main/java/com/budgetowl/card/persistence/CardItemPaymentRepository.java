package com.budgetowl.card.persistence;

import com.budgetowl.card.domain.CardItemPayment;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Card items and the payments that paid them. Every method takes the household, and every
 * transaction it reads is held to that household as well as the allocation (ADR-0017).
 *
 * <p>The card-item predicate here is {@code CardItems.isItem} in JPQL: money leaving the card, not
 * a transfer leg, recorded at or after {@code :since}.
 */
public interface CardItemPaymentRepository extends Repository<CardItemPayment, UUID> {

    CardItemPayment saveAndFlush(CardItemPayment payment);

    /** The allocations a payment made, as ids. */
    @Query(
            """
            select a.id from CardItemPayment a
            where a.householdId = :householdId and a.paymentId = :paymentId
            """)
    List<UUID> allocationIdsOf(
            @Param("householdId") UUID householdId, @Param("paymentId") UUID paymentId);

    /** The items one payment paid any of. */
    @Query(
            """
            select a.itemId from CardItemPayment a
            where a.householdId = :householdId and a.paymentId = :paymentId
            """)
    List<UUID> itemIdsPaidBy(
            @Param("householdId") UUID householdId, @Param("paymentId") UUID paymentId);

    /** When one payment first paid anything: its own time, whatever its legs' is. */
    @Query(
            """
            select min(a.createdAt) from CardItemPayment a
            where a.householdId = :householdId and a.paymentId = :paymentId
            """)
    Instant firstPaidAt(@Param("householdId") UUID householdId, @Param("paymentId") UUID paymentId);

    /** These allocations, gone: the items they paid return to unpaid. */
    @Modifying(flushAutomatically = true)
    @Query(
            """
            delete from CardItemPayment a
            where a.householdId = :householdId and a.id in :ids
            """)
    int deleteByIds(@Param("householdId") UUID householdId, @Param("ids") Collection<UUID> ids);

    /** The card's unpaid items, oldest first and then in the order they were recorded. */
    @Query(
            """
            select new com.budgetowl.card.persistence.CardItemRow(
                       t.id, t.accountId, t.date, t.payeeId, t.note, t.cardCharge, t.amount,
                       t.transferGroupId, t.createdAt,
                       (select sum(a.amount) from CardItemPayment a
                         where a.itemId = t.id and a.householdId = :householdId),
                       false)
            from Transaction t
            where t.householdId = :householdId
              and t.accountId = :cardId
              and t.amount < 0
              and t.transferGroupId is null
              and t.balanceCorrection = false
              and t.createdAt >= :since
              and -t.amount > coalesce((select sum(a.amount) from CardItemPayment a
                                         where a.itemId = t.id
                                           and a.householdId = :householdId), 0)
            order by t.date asc, t.createdAt asc, t.id asc
            """)
    List<CardItemRow> unpaidItems(
            @Param("householdId") UUID householdId,
            @Param("cardId") UUID cardId,
            @Param("since") Instant since,
            Pageable pageable);

    /**
     * The household's unpaid card items dated on or after {@code from}, on its open cards, newest
     * first: only what a reminder needs, never an amount, payee or note.
     */
    @Query(
            """
            select new com.budgetowl.card.persistence.CardReminderRow(t.id, t.accountId, t.date)
            from Transaction t
            join Account a on a.id = t.accountId
            where t.householdId = :householdId
              and a.householdId = :householdId
              and a.type = com.budgetowl.account.domain.AccountType.CREDIT_CARD
              and a.archived = false
              and t.date >= :from
              and t.amount < 0
              and t.transferGroupId is null
              and t.balanceCorrection = false
              and (a.cardItemsSince is null or t.createdAt >= a.cardItemsSince)
              and -t.amount > coalesce((select sum(p.amount) from CardItemPayment p
                                         where p.itemId = t.id
                                           and p.householdId = :householdId), 0)
            order by t.date desc, t.id asc
            """)
    List<CardReminderRow> unpaidItemsSince(
            @Param("householdId") UUID householdId,
            @Param("from") LocalDate from,
            Pageable pageable);

    /** How many of the card's items are unpaid, all of them. */
    @Query(
            """
            select count(t) from Transaction t
            where t.householdId = :householdId
              and t.accountId = :cardId
              and t.amount < 0
              and t.transferGroupId is null
              and t.balanceCorrection = false
              and t.createdAt >= :since
              and -t.amount > coalesce((select sum(a.amount) from CardItemPayment a
                                         where a.itemId = t.id
                                           and a.householdId = :householdId), 0)
            """)
    long countUnpaidItems(
            @Param("householdId") UUID householdId,
            @Param("cardId") UUID cardId,
            @Param("since") Instant since);

    /** The sum of every card item on the card, paid or not: negative, or null for none. */
    @Query(
            """
            select sum(t.amount) from Transaction t
            where t.householdId = :householdId
              and t.accountId = :cardId
              and t.amount < 0
              and t.transferGroupId is null
              and t.balanceCorrection = false
              and t.createdAt >= :since
            """)
    BigDecimal itemsTotal(
            @Param("householdId") UUID householdId,
            @Param("cardId") UUID cardId,
            @Param("since") Instant since);

    /** What payments have paid of the card's items, all of them: or null for nothing. */
    @Query(
            """
            select sum(a.amount) from CardItemPayment a, Transaction t
            where a.householdId = :householdId
              and t.householdId = :householdId
              and t.id = a.itemId
              and t.accountId = :cardId
            """)
    BigDecimal paidOfItems(@Param("householdId") UUID householdId, @Param("cardId") UUID cardId);

    /** These transactions as card items, with what each has been paid, in one query. */
    @Query(
            """
            select new com.budgetowl.card.persistence.CardItemRow(
                       t.id, t.accountId, t.date, t.payeeId, t.note, t.cardCharge, t.amount,
                       t.transferGroupId, t.createdAt,
                       (select sum(a.amount) from CardItemPayment a
                         where a.itemId = t.id and a.householdId = :householdId),
                       t.balanceCorrection)
            from Transaction t
            where t.householdId = :householdId
              and t.id in :ids
            """)
    List<CardItemRow> items(
            @Param("householdId") UUID householdId, @Param("ids") Collection<UUID> ids);

    /** Every allocation against these items, with the payment it came from. */
    @Query(
            """
            select new com.budgetowl.card.persistence.ItemPayment(
                       a.itemId, a.amount, pay.date, pay.transferGroupId, source.accountId)
            from CardItemPayment a, Transaction pay, Transaction source
            where a.householdId = :householdId
              and a.itemId in :itemIds
              and pay.householdId = :householdId
              and pay.id = a.paymentId
              and source.householdId = :householdId
              and source.transferGroupId = pay.transferGroupId
              and source.id <> pay.id
            """)
    List<ItemPayment> paymentsOf(
            @Param("householdId") UUID householdId, @Param("itemIds") Collection<UUID> itemIds);

    /**
     * Payments into the card, newest first: every transfer leg arriving on it, whether or not
     * <b>Pay from</b> made it, with how many items it paid.
     */
    @Query(
            """
            select new com.budgetowl.card.persistence.CardPaymentRow(
                       pay.id, pay.transferGroupId, pay.date, pay.amount, source.accountId,
                       (select count(a) from CardItemPayment a
                         where a.paymentId = pay.id and a.householdId = :householdId),
                       pay.cardPaymentGroupId)
            from Transaction pay, Transaction source
            where pay.householdId = :householdId
              and pay.accountId = :cardId
              and pay.amount > 0
              and pay.transferGroupId is not null
              and source.householdId = :householdId
              and source.transferGroupId = pay.transferGroupId
              and source.id <> pay.id
            order by pay.date desc, pay.createdAt desc, pay.id desc
            """)
    List<CardPaymentRow> payments(
            @Param("householdId") UUID householdId,
            @Param("cardId") UUID cardId,
            Pageable pageable);

    /**
     * What arrived on the card by transfer between two dates, both included: the card's payments
     * that month. Null for none.
     */
    @Query(
            """
            select sum(t.amount) from Transaction t
            where t.householdId = :householdId
              and t.accountId = :cardId
              and t.amount > 0
              and t.transferGroupId is not null
              and t.date >= :from
              and t.date <= :to
            """)
    BigDecimal paidBetween(
            @Param("householdId") UUID householdId,
            @Param("cardId") UUID cardId,
            @Param("from") java.time.LocalDate from,
            @Param("to") java.time.LocalDate to);

    /** The payments that arrived on the card between two dates, oldest first. */
    @Query(
            """
            select t from Transaction t
            where t.householdId = :householdId
              and t.accountId = :cardId
              and t.amount > 0
              and t.transferGroupId is not null
              and t.date >= :from
              and t.date <= :to
            order by t.date asc, t.createdAt asc, t.id asc
            """)
    List<com.budgetowl.transaction.domain.Transaction> incomingBetween(
            @Param("householdId") UUID householdId,
            @Param("cardId") UUID cardId,
            @Param("from") java.time.LocalDate from,
            @Param("to") java.time.LocalDate to);

    /** Whether any payment arrived on the card dated on or after {@code since}. */
    @Query(
            """
            select count(t) > 0 from Transaction t
            where t.householdId = :householdId
              and t.accountId = :cardId
              and t.amount > 0
              and t.transferGroupId is not null
              and t.date >= :since
            """)
    boolean paidSince(
            @Param("householdId") UUID householdId,
            @Param("cardId") UUID cardId,
            @Param("since") java.time.LocalDate since);
}
