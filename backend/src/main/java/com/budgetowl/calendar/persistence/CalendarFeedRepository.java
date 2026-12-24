package com.budgetowl.calendar.persistence;

import com.budgetowl.calendar.domain.CalendarFeed;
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
     * The public route's lookup: an index probe on the hash of what was presented, in the one
     * household. The household comes from {@code HouseholdRepository.findCurrent}, never from the
     * request (there is nothing in the request but the token).
     */
    Optional<CalendarFeed> findByTokenHashAndHouseholdId(String tokenHash, UUID householdId);

    /**
     * Replacing a link removes the old row before the new one is inserted, in one statement, so
     * {@code uq_calendar_feeds_member} never sees two.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from CalendarFeed f where f.householdId = :householdId and f.userId = :userId")
    int deleteByMember(@Param("householdId") UUID householdId, @Param("userId") UUID userId);

    /** Every link in the household: what switching calendar links off does (ADR-0075). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from CalendarFeed f where f.householdId = :householdId")
    int deleteAllInHousehold(@Param("householdId") UUID householdId);
}
