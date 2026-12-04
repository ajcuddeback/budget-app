package com.budgetowl.planner.persistence;

import com.budgetowl.planner.domain.Scenario;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * A household's scenarios. Every finder names the household (ADR-0008, ADR-0017), and this
 * interface is used only by the planner's own service.
 */
public interface ScenarioRepository extends Repository<Scenario, UUID> {

    Scenario saveAndFlush(Scenario scenario);

    void delete(Scenario scenario);

    @Query("select s from Scenario s where s.id = :id and s.householdId = :householdId")
    Optional<Scenario> findByIdAndHouseholdId(
            @Param("id") UUID id, @Param("householdId") UUID householdId);

    /** The scenario, held for the rest of the transaction: two applies of one change queue here. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Scenario s where s.id = :id and s.householdId = :householdId")
    Optional<Scenario> findByIdAndHouseholdIdForUpdate(
            @Param("id") UUID id, @Param("householdId") UUID householdId);

    @Query(
            """
            select s from Scenario s
            where s.householdId = :householdId
            order by lower(s.name) asc, s.id asc
            """)
    List<Scenario> findAllForHousehold(@Param("householdId") UUID householdId);

    long countByHouseholdId(UUID householdId);

    @Query(
            """
            select count(s) from Scenario s
            where s.householdId = :householdId
              and lower(s.name) = lower(:name)
              and s.id <> :exceptId
            """)
    long countNamed(
            @Param("householdId") UUID householdId,
            @Param("name") String name,
            @Param("exceptId") UUID exceptId);

    /**
     * The household's row, held for the rest of the transaction, so two requests creating a
     * scenario or a change count and insert one after the other and cannot both pass a limit.
     * {@code FOR NO KEY UPDATE}, as the repeating envelopes' lock is.
     */
    @Query(
            value = "select h.id from households h where h.id = :householdId for no key update",
            nativeQuery = true)
    UUID lockHousehold(@Param("householdId") UUID householdId);
}
