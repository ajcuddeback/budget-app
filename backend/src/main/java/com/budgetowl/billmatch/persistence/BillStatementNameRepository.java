package com.budgetowl.billmatch.persistence;

import com.budgetowl.billmatch.domain.BillStatementName;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Bills' statement names (ADR-0083). Every method names a household. */
public interface BillStatementNameRepository extends Repository<BillStatementName, UUID> {

    BillStatementName saveAndFlush(BillStatementName name);

    void delete(BillStatementName name);

    long countByHouseholdId(UUID householdId);

    /**
     * Every name, oldest first. Bounded by {@link BillStatementName#MAXIMUM_PER_HOUSEHOLD}, so a
     * sync reads them all once and matches each row in memory.
     */
    @Query(
            """
            select n from BillStatementName n
            where n.householdId = :householdId
            order by n.createdAt asc, n.id asc
            """)
    List<BillStatementName> findAllForHousehold(@Param("householdId") UUID householdId);

    @Query(
            """
            select n from BillStatementName n
            where n.householdId = :householdId and n.billId = :billId
            order by n.createdAt asc, n.id asc
            """)
    List<BillStatementName> findForBill(
            @Param("householdId") UUID householdId, @Param("billId") UUID billId);

    @Query(
            """
            select n from BillStatementName n
            where n.householdId = :householdId and n.chargeRuleId = :chargeRuleId
            """)
    Optional<BillStatementName> findCopyOf(
            @Param("householdId") UUID householdId, @Param("chargeRuleId") UUID chargeRuleId);
}
