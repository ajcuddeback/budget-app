package com.budgetowl.goal.persistence;

import com.budgetowl.goal.domain.Goal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Goals.
 *
 * <p>Every method takes a {@code householdId} or the entity itself — see {@code AccountRepository}
 * for the reasoning and {@code ArchitectureTest} for what fails the build if one does not. The
 * order is fixed in the query, never taken from a parameter.
 *
 * <p><b>No method here returns a bill's fund</b> (ADR-0093): every one filters {@code billId is
 * null}. A fund is read only by {@link BillFundRepository}, through its bill, and {@code
 * ArchitectureTest} fails the build on JPQL naming {@code Goal} that does neither.
 */
public interface GoalRepository extends Repository<Goal, UUID> {

    /** See {@code AccountRepository.saveAndFlush} — {@code @Version} is bumped at flush. */
    Goal saveAndFlush(Goal goal);

    /**
     * Deletes a goal and, by the two {@code ON DELETE CASCADE} foreign keys, its plan and its
     * contributions. No transaction goes with it: a contribution only ever pointed at one.
     */
    void delete(Goal goal);

    /** A goal the household sees; never a bill's fund, which is a {@code 404} here. */
    Optional<Goal> findByIdAndHouseholdIdAndBillIdIsNull(UUID id, UUID householdId);

    /**
     * For the cap. Archived goals count: they still hold rows a list read walks. Funds have caps of
     * their own ({@link BillFundRepository#countOpen}).
     */
    long countByHouseholdIdAndBillIdIsNull(UUID householdId);

    /**
     * One household's goals in the list's order: target month ascending with none last, then the
     * name case-insensitively, then the id so the order is total.
     */
    @Query(
            value =
                    """
                    select g from Goal g
                    where g.householdId = :householdId
                      and g.billId is null
                      and (:includeArchived = true or g.archived = false)
                    order by g.targetMonth asc nulls last, lower(g.name) asc, g.id asc
                    """,
            countQuery =
                    """
                    select count(g) from Goal g
                    where g.householdId = :householdId
                      and g.billId is null
                      and (:includeArchived = true or g.archived = false)
                    """)
    Page<Goal> findForHousehold(
            @Param("householdId") UUID householdId,
            @Param("includeArchived") boolean includeArchived,
            Pageable pageable);

    /**
     * Every goal, archived ones included, by name — what a month's left-over figure is made of and
     * what it leaves out.
     *
     * <p>Bounded by the per-household cap, so it needs no page.
     */
    @Query(
            """
            select g from Goal g
            where g.householdId = :householdId
              and g.billId is null
            order by lower(g.name) asc, g.id asc
            """)
    List<Goal> findAllForHousehold(@Param("householdId") UUID householdId);
}
