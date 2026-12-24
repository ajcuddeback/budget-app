package com.budgetowl.advice.persistence;

import com.budgetowl.advice.domain.DismissedTip;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Tips a household has dismissed. Every method names the household (ADR-0008). */
public interface DismissedTipRepository extends Repository<DismissedTip, UUID> {

    /** Which of {@code keys} the household has dismissed. */
    @Query(
            """
            select d.tipKey from DismissedTip d
            where d.householdId = :householdId and d.tipKey in :keys
            """)
    List<String> dismissedAmong(
            @Param("householdId") UUID householdId, @Param("keys") Collection<String> keys);

    boolean existsByHouseholdIdAndTipKey(UUID householdId, String tipKey);

    /**
     * Records a dismissal once. Native, and the one place here that is: two members dismissing the
     * same tip at once must both succeed, and {@code on conflict do nothing} is the statement that
     * says so without a unique-violation surfacing as an error. Every value is a bound parameter.
     *
     * @return 1 when the row was written, 0 when it was already there
     */
    @Modifying
    @Query(
            value =
                    """
                    insert into dismissed_tips (id, household_id, tip_key, dismissed_by, dismissed_at)
                    values (:id, :householdId, :tipKey, :dismissedBy, :dismissedAt)
                    on conflict (household_id, tip_key) do nothing
                    """,
            nativeQuery = true)
    int dismiss(
            @Param("id") UUID id,
            @Param("householdId") UUID householdId,
            @Param("tipKey") String tipKey,
            @Param("dismissedBy") UUID dismissedBy,
            @Param("dismissedAt") Instant dismissedAt);
}
