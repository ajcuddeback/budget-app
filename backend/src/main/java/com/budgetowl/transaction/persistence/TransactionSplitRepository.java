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
