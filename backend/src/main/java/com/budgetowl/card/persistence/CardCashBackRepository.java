package com.budgetowl.card.persistence;

import com.budgetowl.card.domain.CardCashBack;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Cash back a household's cards earned (V76). Every method names the household, and every table in
 * each query carries its own {@code householdId = :householdId} (ADR-0017); there is no {@code
 * findById}.
 */
public interface CardCashBackRepository extends Repository<CardCashBack, UUID> {

    CardCashBack saveAndFlush(CardCashBack cashBack);

    /** Executed at once, so the ledger row it names can be deleted after it in the same flush. */
    @Modifying(flushAutomatically = true)
    @Query(
            """
            delete from CardCashBack c
            where c.id = :id and c.householdId = :householdId
            """)
    int deleteByIdAndHouseholdId(@Param("id") UUID id, @Param("householdId") UUID householdId);

    Optional<CardCashBack> findByIdAndHouseholdIdAndCardAccountId(
            UUID id, UUID householdId, UUID cardAccountId);

    Optional<CardCashBack> findByHouseholdIdAndTransactionId(UUID householdId, UUID transactionId);

    boolean existsByHouseholdIdAndTransactionId(UUID householdId, UUID transactionId);

    boolean existsByHouseholdIdAndCardAccountId(UUID householdId, UUID cardAccountId);

    /** A card's cash back, newest first; the caller's page bounds it. */
    @Query(
            """
            select new com.budgetowl.card.persistence.CashBackRow(
                       c.id, c.transactionId, t.date, t.amount, t.accountId, a.name,
                       c.recordedTransaction, t.externalId)
            from CardCashBack c
            join Transaction t on t.id = c.transactionId
            join Account a on a.id = t.accountId
            where c.householdId = :householdId
              and t.householdId = :householdId
              and a.householdId = :householdId
              and c.cardAccountId = :cardId
            order by t.date desc, c.createdAt desc, c.id desc
            """)
    List<CashBackRow> recent(
            @Param("householdId") UUID householdId,
            @Param("cardId") UUID cardId,
            Pageable pageable);

    /**
     * Each card's cash back dated in {@code [lastYear, nextYear)}, split at {@code thisYear}: the
     * rows' own amounts, so an edit of a row is an edit of what it earned.
     */
    @Query(
            """
            select new com.budgetowl.card.persistence.CashBackTotal(
                       c.cardAccountId,
                       sum(case when t.date >= :thisYear then t.amount else 0 end),
                       sum(case when t.date < :thisYear then t.amount else 0 end))
            from CardCashBack c
            join Transaction t on t.id = c.transactionId
            where c.householdId = :householdId
              and t.householdId = :householdId
              and t.date >= :lastYear and t.date < :nextYear
            group by c.cardAccountId
            """)
    List<CashBackTotal> totals(
            @Param("householdId") UUID householdId,
            @Param("lastYear") LocalDate lastYear,
            @Param("thisYear") LocalDate thisYear,
            @Param("nextYear") LocalDate nextYear);

    /**
     * What was bought on a card in {@code [from, to]}, as a negative sum or null: its spending
     * rows, not transfers, balance corrections, interest or fees, which earn no cash back. Refunds
     * are not netted: the estimate is of what the purchases earn.
     */
    @Query(
            """
            select sum(t.amount) from Transaction t
            where t.householdId = :householdId
              and t.accountId = :cardId
              and t.amount < 0
              and t.transferGroupId is null
              and t.balanceCorrection = false
              and t.cardCharge is null
              and t.date >= :from and t.date <= :to
            """)
    BigDecimal purchases(
            @Param("householdId") UUID householdId,
            @Param("cardId") UUID cardId,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);
}
