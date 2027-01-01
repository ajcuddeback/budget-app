package com.budgetowl.goal.persistence;

import com.budgetowl.goal.domain.Goal;
import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Bills' funds: the goals rows with {@code billId} set (ADR-0093). <b>The only reader of them</b>,
 * and reached only through {@code BillFunds}, which only the bill package calls ({@code
 * ArchitectureTest}). Every method names the household; the lookups also name the bill, so a fund
 * is always reached through its bill.
 */
public interface BillFundRepository extends Repository<Goal, UUID> {

    /** See {@code GoalRepository.saveAndFlush}. */
    Goal saveAndFlush(Goal fund);

    /** Every fund one bill has had, newest first. At most 12 ({@code save-up-limit}). */
    @Query(
            """
            select g from Goal g
            where g.householdId = :householdId
              and g.billId = :billId
            order by g.savingFrom desc, g.id asc
            """)
    List<Goal> findForBill(@Param("billId") UUID billId, @Param("householdId") UUID householdId);

    /** One fund of one bill, held {@code FOR UPDATE}: the last lock of every fund writer. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(
            """
            select g from Goal g
            where g.id = :id
              and g.householdId = :householdId
              and g.billId = :billId
            """)
    Optional<Goal> lockForBill(
            @Param("id") UUID id,
            @Param("billId") UUID billId,
            @Param("householdId") UUID householdId);

    /**
     * The funds that count in the month starting {@code periodStart}: {@code savingFrom <= P <
     * coalesce(savingUntil, infinity)}, whether or not switched off since (N2). Bounded by the cap
     * of 50 open funds and 12 per bill.
     */
    @Query(
            """
            select g from Goal g
            where g.householdId = :householdId
              and g.billId is not null
              and g.savingFrom <= :periodStart
              and (g.savingUntil is null or g.savingUntil > :periodStart)
            order by g.billId asc
            """)
    List<Goal> findActiveIn(
            @Param("householdId") UUID householdId, @Param("periodStart") LocalDate periodStart);

    /**
     * Every fund the household's bills have had, for Reports' spread (D11). Bounded by the caps.
     */
    @Query(
            """
            select g from Goal g
            where g.householdId = :householdId
              and g.billId is not null
            order by g.billId asc, g.savingFrom asc
            """)
    List<Goal> findAllForHousehold(@Param("householdId") UUID householdId);

    /** For the household's cap of open funds. */
    @Query(
            """
            select count(g) from Goal g
            where g.householdId = :householdId
              and g.billId is not null
              and g.savingUntil is null
            """)
    long countOpen(@Param("householdId") UUID householdId);

    /**
     * What goals kept in no account have linked to rows in this account, net (N6): money in the
     * account that such a goal already claims.
     */
    @Query(
            """
            select coalesce(sum(c.amount), 0)
            from GoalContribution c, Goal g, Transaction t
            where c.householdId = :householdId
              and g.householdId = :householdId
              and t.householdId = :householdId
              and g.id = c.goalId
              and g.billId is null
              and g.accountId is null
              and g.archived = false
              and t.id = c.transactionId
              and t.accountId = :accountId
            """)
    BigDecimal linkedByGoalsKeptNowhere(
            @Param("householdId") UUID householdId, @Param("accountId") UUID accountId);
}
