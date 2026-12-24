package com.budgetowl.calendar.persistence;

import com.budgetowl.auth.domain.UserStatus;
import com.budgetowl.calendar.domain.CalendarFeed;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Calendar links (ADR-0075). Every method names the household, as every household-owned
 * repository's must; the member's own are further scoped by user.
 */
public interface CalendarFeedRepository extends Repository<CalendarFeed, UUID> {

    CalendarFeed save(CalendarFeed feed);

    void delete(CalendarFeed feed);

    /** The member's link, if they have one: at most one ({@code uq_calendar_feeds_member}). */
    Optional<CalendarFeed> findByHouseholdIdAndUserId(UUID householdId, UUID userId);

    /** One link, if it is this member's. Someone else's is indistinguishable from none. */
    Optional<CalendarFeed> findByIdAndHouseholdIdAndUserId(UUID id, UUID householdId, UUID userId);

    /**
     * The public route's one lookup: the token's hash, in the household, while the switch is on,
     * for a member who still belongs and whose user is active. Every refusal is the same empty
     * answer from the same query, so none is cheaper than another.
     */
    @Query(
            """
            select f from CalendarFeed f, InstanceSettings s, HouseholdMember m
             where f.tokenHash = :tokenHash
               and f.householdId = :householdId
               and s.id = 1 and s.calendarFeedsEnabled = true
               and m.household.id = f.householdId and m.user.id = f.userId
               and m.user.status = :active
            """)
    Optional<CalendarFeed> findLive(
            @Param("tokenHash") String tokenHash,
            @Param("householdId") UUID householdId,
            @Param("active") UserStatus active);

    /**
     * Records a fetch, as a statement rather than a dirty entity: a link deleted between the lookup
     * and here updates nothing, which the caller reads as gone, where a flushed entity would fail
     * the commit with a {@code 500}.
     *
     * @return 1, or 0 when the link no longer exists
     */
    @Modifying(flushAutomatically = true)
    @Query(
            """
            update CalendarFeed f set f.lastUsedAt = :now
             where f.id = :id and f.householdId = :householdId
            """)
    int recordUse(
            @Param("id") UUID id,
            @Param("householdId") UUID householdId,
            @Param("now") Instant now);

    /**
     * Replacing a link removes the old row before the new one is inserted, in one statement, so
     * {@code uq_calendar_feeds_member} never sees two.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from CalendarFeed f where f.householdId = :householdId and f.userId = :userId")
    int deleteByMember(@Param("householdId") UUID householdId, @Param("userId") UUID userId);

    /**
     * Every link in the household: what switching calendar links off does (ADR-0075). Not {@code
     * clearAutomatically}: it runs inside the administrator's change, whose settings row must stay
     * managed, and no link is loaded there to go stale.
     */
    @Modifying(flushAutomatically = true)
    @Query("delete from CalendarFeed f where f.householdId = :householdId")
    int deleteAllInHousehold(@Param("householdId") UUID householdId);
}
