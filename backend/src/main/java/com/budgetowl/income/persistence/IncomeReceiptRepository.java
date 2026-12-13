package com.budgetowl.income.persistence;

import com.budgetowl.income.domain.IncomeReceipt;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Paychecks somebody marked received. Far fewer rows than paychecks: one with no row counts its
 * plan figure (ADR-0044), so an empty month is a month nobody recorded, not one without income.
 */
public interface IncomeReceiptRepository extends Repository<IncomeReceipt, UUID> {

    IncomeReceipt saveAndFlush(IncomeReceipt receipt);

    void delete(IncomeReceipt receipt);

    /** Every receipt dated within the range, for every source at once — no N+1 on the page. */
    @Query(
            """
            select r from IncomeReceipt r
            where r.householdId = :householdId
              and r.payDate between :from and :to
            order by r.payDate asc, r.id asc
            """)
    List<IncomeReceipt> findBetween(
            @Param("householdId") UUID householdId,
            @Param("from") LocalDate from,
            @Param("to") LocalDate to);

    @Query(
            """
            select r from IncomeReceipt r
            where r.householdId = :householdId
              and r.incomeSourceId = :sourceId
              and r.payDate = :payDate
            """)
    Optional<IncomeReceipt> findOne(
            @Param("householdId") UUID householdId,
            @Param("sourceId") UUID sourceId,
            @Param("payDate") LocalDate payDate);

    /** The paycheck each of these transactions was received as, for the ledger's chips. */
    @Query(
            """
            select new com.budgetowl.income.persistence.PayingReceipt(
                r.transactionId, s.id, s.name, r.payDate)
            from IncomeReceipt r, IncomeSource s
            where r.householdId = :householdId
              and s.householdId = :householdId
              and s.id = r.incomeSourceId
              and r.transactionId in :transactionIds
            """)
    List<PayingReceipt> findPaying(
            @Param("householdId") UUID householdId,
            @Param("transactionIds") java.util.Collection<UUID> transactionIds);

    /**
     * The deposit a paycheck has, as a bare id: read before the source is locked, so no receipt
     * entity is cached from before the lock and read stale after it.
     */
    @Query(
            """
            select r.transactionId from IncomeReceipt r
            where r.householdId = :householdId
              and r.incomeSourceId = :sourceId
              and r.payDate = :payDate
              and r.transactionId is not null
            """)
    Optional<UUID> findDepositId(
            @Param("householdId") UUID householdId,
            @Param("sourceId") UUID sourceId,
            @Param("payDate") LocalDate payDate);

    /** The receipt this transaction is the deposit of, if any. */
    @Query(
            """
            select r from IncomeReceipt r
            where r.householdId = :householdId
              and r.transactionId = :transactionId
            """)
    Optional<IncomeReceipt> findByTransaction(
            @Param("householdId") UUID householdId, @Param("transactionId") UUID transactionId);

    @Query(
            """
            select count(r) from IncomeReceipt r
            where r.householdId = :householdId
              and r.incomeSourceId = :sourceId
            """)
    long countForSource(@Param("householdId") UUID householdId, @Param("sourceId") UUID sourceId);

    /** The source's first received pay date, if anything was received. */
    @Query(
            """
            select min(r.payDate) from IncomeReceipt r
            where r.householdId = :householdId
              and r.incomeSourceId = :sourceId
            """)
    Optional<LocalDate> earliestPayDate(
            @Param("householdId") UUID householdId, @Param("sourceId") UUID sourceId);

    /** The source's last received pay date, if anything was received. */
    @Query(
            """
            select max(r.payDate) from IncomeReceipt r
            where r.householdId = :householdId
              and r.incomeSourceId = :sourceId
            """)
    Optional<LocalDate> latestPayDate(
            @Param("householdId") UUID householdId, @Param("sourceId") UUID sourceId);

    /**
     * Whether a paycheck's receipt recorded this transaction (#87). One plan item per recorded
     * transaction: undoing the receipt deletes it, so nothing else may be attached to it.
     */
    @Query(
            """
            select count(r) > 0 from IncomeReceipt r
            where r.householdId = :householdId
              and r.transactionId = :transactionId
              and r.recordedTransaction = true
            """)
    boolean existsRecordedBy(
            @Param("householdId") UUID householdId, @Param("transactionId") UUID transactionId);
}
