package com.budgetowl.calendar.service;

import com.budgetowl.calendar.domain.CalendarFeed;
import java.time.Instant;
import java.util.UUID;

/**
 * One link as its member sees it in the list: when it was made and last fetched, and whether it
 * shows amounts. <b>Never the token</b>, which is shown once, when the link is made.
 */
public record CalendarFeedView(
        UUID id, Instant createdAt, Instant lastUsedAt, boolean includeAmounts) {

    static CalendarFeedView of(CalendarFeed feed) {
        return new CalendarFeedView(
                feed.id(), feed.createdAt(), feed.lastUsedAt(), feed.includesAmounts());
    }
}
