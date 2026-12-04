package com.budgetowl.card.persistence;

import com.budgetowl.card.domain.CardPaymentGroup;
import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * The lump sums a household paid over several cards. Every method names the household, as
 * everywhere (ADR-0017); there is no {@code findById}.
 */
public interface CardPaymentGroupRepository extends Repository<CardPaymentGroup, UUID> {

    CardPaymentGroup saveAndFlush(CardPaymentGroup group);

    /** Locked {@code FOR UPDATE}: two undos of one group's cards queue here, after their cards. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(
            """
            select g from CardPaymentGroup g
            where g.id = :id and g.householdId = :householdId
            """)
    Optional<CardPaymentGroup> findByIdAndHouseholdIdForUpdate(
            @Param("id") UUID id, @Param("householdId") UUID householdId);

    /** What the arriving legs still in the group add up to (one per transfer); null with none. */
    @Query(
            """
            select sum(t.amount) from Transaction t
            where t.householdId = :householdId
              and t.cardPaymentGroupId = :groupId
              and t.amount > 0
            """)
    BigDecimal remainingTotal(
            @Param("householdId") UUID householdId, @Param("groupId") UUID groupId);

    /** Idempotent where {@code delete(entity)} is not: no row is no failure. */
    @Modifying(flushAutomatically = true)
    @Query(
            """
            delete from CardPaymentGroup g
            where g.id = :id and g.householdId = :householdId
            """)
    int deleteByIdAndHouseholdId(@Param("id") UUID id, @Param("householdId") UUID householdId);
}
