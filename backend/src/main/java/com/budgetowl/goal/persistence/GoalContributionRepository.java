package com.budgetowl.goal.persistence;

import com.budgetowl.goal.domain.GoalContribution;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Contributions to goals.
 *
 * <p>Every method names a household, and the ones that take a contribution id also name its goal:
 * an id from a path is a lookup key, and a contribution of the right household but the wrong goal
 * is still the wrong contribution for the request that asked for it (threat model, attack 4).
 */
public interface GoalContributionRepository extends Repository<GoalContribution, UUID> {

    GoalContribution saveAndFlush(GoalContribution contribution);

    void delete(GoalContribution contribution);

    /**
     * The same, held {@code FOR UPDATE} until the transaction ends: what makes two removals of one
     * contribution queue, so the second finds it gone ({@code 404}) rather than failing on a stale
     * row, and a removal and an edit never interleave over the transaction it recorded (#89).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(
            """
            select c from GoalContribution c
            where c.id = :id
              and c.goalId = :goalId
              and c.householdId = :householdId
            """)
    Optional<GoalContribution> findInGoalForUpdate(
            @Param("id") UUID id,
            @Param("goalId") UUID goalId,
            @Param("householdId") UUID householdId);

    @Query(
            """
            select c from GoalContribution c
            where c.id = :id
              and c.goalId = :goalId
              and c.householdId = :householdId
            """)
    Optional<GoalContribution> findInGoal(
            @Param("id") UUID id,
            @Param("goalId") UUID goalId,
            @Param("householdId") UUID householdId);

    /**
     * The history, newest first. Ties are broken by insertion time and then id: several rows
     * routinely share a date, and a random UUID alone is a coin flip (docs/memory/gotchas.md).
     */
    @Query(
            value =
                    """
                    select c from GoalContribution c
                    where c.householdId = :householdId
                      and c.goalId = :goalId
                    order by c.contributedOn desc, c.createdAt desc, c.id desc
                    """,
            countQuery =
                    """
                    select count(c) from GoalContribution c
                    where c.householdId = :householdId
                      and c.goalId = :goalId
                    """)
    Page<GoalContribution> findHistory(
            @Param("householdId") UUID householdId,
            @Param("goalId") UUID goalId,
            Pageable pageable);

    /**
     * The set-asides of a bill's funds, newest first, paged in the query (ADR-0093, L7). The ids
     * are the bill's funds, resolved through the bill by {@code BillFunds}.
     */
    @Query(
            value =
                    """
                    select c from GoalContribution c
                    where c.householdId = :householdId
                      and c.goalId in :goalIds
                    order by c.contributedOn desc, c.createdAt desc, c.id desc
                    """,
            countQuery =
                    """
                    select count(c) from GoalContribution c
                    where c.householdId = :householdId
                      and c.goalId in :goalIds
                    """)
    Page<GoalContribution> findHistoryOfGoals(
            @Param("householdId") UUID householdId,
            @Param("goalIds") Collection<UUID> goalIds,
            Pageable pageable);

    /** For the per-goal cap. */
    long countByHouseholdIdAndGoalId(UUID householdId, UUID goalId);

    /**
     * Each goal's contributions summed by the month they count towards.
     *
     * <p><b>Batched by design</b>, and the only shape the figures are read in. {@code saved}, this
     * month's recorded amount, and the left-over figure's {@code monthContribution} are all sums
     * over these rows; reading them from one grouped query means the list, the detail page and the
     * period summary all work from the same totals.
     */
    @Query(
            """
            select new com.budgetowl.goal.persistence.GoalPeriodTotal(
                       c.goalId, c.period, c.provenance, sum(c.amount))
            from GoalContribution c
            where c.householdId = :householdId
              and c.goalId in :goalIds
            group by c.goalId, c.period, c.provenance
            """)
    List<GoalPeriodTotal> totalsByPeriod(
            @Param("householdId") UUID householdId, @Param("goalIds") Collection<UUID> goalIds);

    /**
     * The contribution this transaction is already evidence for, if any.
     *
     * <p>{@code ux_goal_contributions_transaction_id} is the control; this is the good message in
     * front of it.
     */
    @Query(
            """
            select c from GoalContribution c
            where c.householdId = :householdId
              and c.transactionId = :transactionId
            """)
    Optional<GoalContribution> findByTransaction(
            @Param("householdId") UUID householdId, @Param("transactionId") UUID transactionId);

    /**
     * Whether a contribution recorded this transaction (#89, and V44's transfers). One plan item
     * per recorded transaction: removing the contribution deletes it, so nothing else may be
     * attached to it.
     */
    @Query(
            """
            select count(c) > 0 from GoalContribution c
            where c.householdId = :householdId
              and c.transactionId = :transactionId
              and c.recordedTransaction = true
            """)
    boolean existsRecordedBy(
            @Param("householdId") UUID householdId, @Param("transactionId") UUID transactionId);

    /** The contributions linked to any of these transactions: a transfer's two legs, say. */
    @Query(
            """
            select c from GoalContribution c
            where c.householdId = :householdId
              and c.transactionId in :transactionIds
            """)
    List<GoalContribution> findByTransactions(
            @Param("householdId") UUID householdId,
            @Param("transactionIds") Collection<UUID> transactionIds);

    /** The goal each of these transactions counts toward, for the ledger's chips. One query. */
    @Query(
            """
            select new com.budgetowl.goal.persistence.FundingContribution(
                c.transactionId, c.id, g.id, g.name, g.billId)
            from GoalContribution c, Goal g
            where c.householdId = :householdId
              and g.householdId = :householdId
              and g.id = c.goalId
              and c.transactionId in :transactionIds
            """)
    List<FundingContribution> findFunding(
            @Param("householdId") UUID householdId,
            @Param("transactionIds") Collection<UUID> transactionIds);

    /**
     * Whether this goal is a bill's fund (ADR-0093), for the transaction-keyed paths that follow a
     * contribution's row: a fund's set-aside keeps its label month (N1). Allow-listed in {@code
     * BillFundBoundaryArchitectureTest}: it reads the flag, never the fund.
     */
    @Query(
            """
            select count(g) > 0 from Goal g
            where g.householdId = :householdId
              and g.id = :goalId
              and g.billId is not null
            """)
    boolean isFund(@Param("householdId") UUID householdId, @Param("goalId") UUID goalId);

    /** The contribution one row stands for, locked as its own writers lock it. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(
            """
            select c from GoalContribution c
            where c.householdId = :householdId
              and c.transactionId = :transactionId
            """)
    Optional<GoalContribution> lockByTransaction(
            @Param("householdId") UUID householdId, @Param("transactionId") UUID transactionId);
}
