package com.budgetowl.checkin.persistence;

import com.budgetowl.checkin.domain.PayeeRule;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Payee rules. Every method names a household. */
public interface PayeeRuleRepository extends Repository<PayeeRule, UUID> {

    PayeeRule saveAndFlush(PayeeRule rule);

    void delete(PayeeRule rule);

    Optional<PayeeRule> findByIdAndHouseholdId(UUID id, UUID householdId);

    long countByHouseholdId(UUID householdId);

    @Query(
            """
            select r from PayeeRule r
            where r.householdId = :householdId and r.payeeId in :payeeIds
            """)
    List<PayeeRule> findForPayees(
            @Param("householdId") UUID householdId, @Param("payeeIds") Collection<UUID> payeeIds);

    /** Every rule, in the order they are tried (#97). At most the cap, so one list. */
    @Query(
            """
            select r from PayeeRule r
            where r.householdId = :householdId
            order by r.position asc, r.createdAt asc, r.id asc
            """)
    List<PayeeRule> findOrdered(@Param("householdId") UUID householdId);

    /** The top of the order, for a new rule to go above; null when there are none. */
    @Query("select min(r.position) from PayeeRule r where r.householdId = :householdId")
    Integer topPosition(@Param("householdId") UUID householdId);

    /**
     * The categories page's list, as a phone a release behind reads it: the rules that name a payee
     * and file it under a category. By payee name and then id for a stable page.
     */
    @Query(
            value =
                    """
                    select r from PayeeRule r, Payee p
                    where r.householdId = :householdId
                      and p.householdId = :householdId
                      and p.id = r.payeeId
                      and r.categoryId is not null
                    order by lower(p.name) asc, r.id asc
                    """,
            countQuery =
                    """
                    select count(r) from PayeeRule r
                    where r.householdId = :householdId
                      and r.payeeId is not null
                      and r.categoryId is not null
                    """)
    Page<PayeeRule> findPage(@Param("householdId") UUID householdId, Pageable pageable);
}
