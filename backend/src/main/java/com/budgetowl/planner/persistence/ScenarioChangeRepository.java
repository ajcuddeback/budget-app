package com.budgetowl.planner.persistence;

import com.budgetowl.planner.domain.ScenarioChange;
import com.budgetowl.planner.domain.TargetType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** A scenario's changes. Every finder names the household and the scenario. */
public interface ScenarioChangeRepository extends Repository<ScenarioChange, UUID> {

    ScenarioChange saveAndFlush(ScenarioChange change);

    void delete(ScenarioChange change);

    @Query(
            """
            select c from ScenarioChange c
            where c.householdId = :householdId and c.scenarioId = :scenarioId
            order by c.seq asc
            """)
    List<ScenarioChange> findAllForScenario(
            @Param("householdId") UUID householdId, @Param("scenarioId") UUID scenarioId);

    @Query(
            """
            select c from ScenarioChange c
            where c.householdId = :householdId
              and c.scenarioId = :scenarioId
              and c.id = :id
            """)
    Optional<ScenarioChange> findByIdInScenario(
            @Param("householdId") UUID householdId,
            @Param("scenarioId") UUID scenarioId,
            @Param("id") UUID id);

    /** The change to one item, if the scenario has one: a second edit updates it. */
    @Query(
            """
            select c from ScenarioChange c
            where c.householdId = :householdId
              and c.scenarioId = :scenarioId
              and c.targetType = :targetType
              and c.targetId = :targetId
            """)
    Optional<ScenarioChange> findForTarget(
            @Param("householdId") UUID householdId,
            @Param("scenarioId") UUID scenarioId,
            @Param("targetType") TargetType targetType,
            @Param("targetId") UUID targetId);

    /** The change to the debt plan's extra, which has no target id. */
    @Query(
            """
            select c from ScenarioChange c
            where c.householdId = :householdId
              and c.scenarioId = :scenarioId
              and c.targetType = com.budgetowl.planner.domain.TargetType.DEBT_PLAN
            """)
    Optional<ScenarioChange> findPlanChange(
            @Param("householdId") UUID householdId, @Param("scenarioId") UUID scenarioId);

    @Query(
            """
            select count(c) from ScenarioChange c
            where c.householdId = :householdId and c.scenarioId = :scenarioId
            """)
    long countInScenario(
            @Param("householdId") UUID householdId, @Param("scenarioId") UUID scenarioId);

    @Query(
            """
            select coalesce(max(c.seq), 0) from ScenarioChange c
            where c.householdId = :householdId and c.scenarioId = :scenarioId
            """)
    int highestSeq(@Param("householdId") UUID householdId, @Param("scenarioId") UUID scenarioId);

    /** Every change of these scenarios, for the list's counts. */
    @Query(
            """
            select c from ScenarioChange c
            where c.householdId = :householdId and c.scenarioId in :scenarioIds
            order by c.seq asc
            """)
    List<ScenarioChange> findAllForScenarios(
            @Param("householdId") UUID householdId,
            @Param("scenarioIds") Collection<UUID> scenarioIds);
}
