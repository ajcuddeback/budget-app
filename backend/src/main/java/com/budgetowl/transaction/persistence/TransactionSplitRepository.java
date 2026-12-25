package com.budgetowl.transaction.persistence;

import com.budgetowl.transaction.domain.TransactionSplit;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** The lines of split transactions. Every method takes the household. */
public interface TransactionSplitRepository extends Repository<TransactionSplit, UUID> {

    TransactionSplit save(TransactionSplit line);

    boolean existsByHouseholdIdAndTransactionId(UUID householdId, UUID transactionId);

    /**
     * Whether a debt payment names this row as the money that paid it (#170): the loan was counted
     * down by the whole row, so it has no categories to share out. A row the payment recorded
     * itself is the payment's own and may still be split (its lines then keep its amount).
     */
    @Query(
            """
            select count(p) > 0 from DebtPayment p
            where p.householdId = :householdId
              and p.transactionId = :transactionId
              and p.recordedTransaction = false
            """)
    boolean isDebtPayment(
            @Param("householdId") UUID householdId, @Param("transactionId") UUID transactionId);

    /** The lines of these transactions with their category names, in the order entered. */
    @Query(
            """
            select new com.budgetowl.transaction.persistence.SplitLineRow(
                       s.id, s.transactionId, s.categoryId, c.name, p.name, s.amount)
            from TransactionSplit s
            left join Category c on c.id = s.categoryId and c.householdId = :householdId
            left join Category p on p.id = c.parentId and p.householdId = :householdId
            where s.householdId = :householdId
              and s.transactionId in :transactionIds
            order by s.transactionId, s.position
            """)
    List<SplitLineRow> linesOf(
            @Param("householdId") UUID householdId,
            @Param("transactionIds") Collection<UUID> transactionIds);

    @Modifying
    @Query(
            "delete from TransactionSplit s"
                    + " where s.householdId = :householdId and s.transactionId = :transactionId")
    void deleteLines(
            @Param("householdId") UUID householdId, @Param("transactionId") UUID transactionId);
}
