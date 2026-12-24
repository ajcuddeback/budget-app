package com.budgetowl.calendar.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class CalendarFeedTest {

    private static final UUID HOUSEHOLD = UUID.randomUUID();
    private static final UUID USER = UUID.randomUUID();
    private static final String HASH = "a".repeat(64);
    private static final Instant NOW = Instant.parse("2026-12-24T12:00:00Z");

    private static CalendarFeed issued() {
        return CalendarFeed.issue(HOUSEHOLD, USER, HASH, true, NOW);
    }

    /** As the row reads back after the feed's own UPDATE wrote last_used_at. */
    private static CalendarFeed lastUsed(Instant at) {
        CalendarFeed feed = issued();
        ReflectionTestUtils.setField(feed, "lastUsedAt", at);
        return feed;
    }

    @Test
    void issuing_keeps_what_it_was_given_and_has_never_been_used() {
        CalendarFeed feed = issued();

        assertThat(feed.id()).isNotNull();
        assertThat(feed.householdId()).isEqualTo(HOUSEHOLD);
        assertThat(feed.userId()).isEqualTo(USER);
        assertThat(feed.includesAmounts()).isTrue();
        assertThat(feed.createdAt()).isEqualTo(NOW);
        assertThat(feed.lastUsedAt()).isNull();
    }

    @Test
    void issuing_refuses_a_missing_owner_hash_or_time() {
        assertThatNullPointerException()
                .isThrownBy(() -> CalendarFeed.issue(null, USER, HASH, false, NOW));
        assertThatNullPointerException()
                .isThrownBy(() -> CalendarFeed.issue(HOUSEHOLD, null, HASH, false, NOW));
        assertThatNullPointerException()
                .isThrownBy(() -> CalendarFeed.issue(HOUSEHOLD, USER, null, false, NOW));
        assertThatNullPointerException()
                .isThrownBy(() -> CalendarFeed.issue(HOUSEHOLD, USER, HASH, false, null));
    }

    @Test
    void a_never_used_link_records_its_first_fetch() {
        assertThat(issued().dueForLastUsedAt(NOW)).isTrue();
    }

    @Test
    void last_used_is_written_at_most_once_per_resolution() {
        Duration resolution = CalendarFeed.LAST_USED_RESOLUTION;

        assertThat(lastUsed(NOW).dueForLastUsedAt(NOW.plus(resolution).minusSeconds(1))).isFalse();
        assertThat(lastUsed(NOW).dueForLastUsedAt(NOW.plus(resolution))).isTrue();
        assertThat(lastUsed(NOW).dueForLastUsedAt(NOW.plus(resolution).plusSeconds(1))).isTrue();
    }

    @Test
    void identity_is_the_id_alone() {
        CalendarFeed feed = issued();
        CalendarFeed sameRow = issued();
        ReflectionTestUtils.setField(sameRow, "id", feed.id());

        assertThat(feed).isEqualTo(sameRow).hasSameHashCodeAs(sameRow).isNotEqualTo(issued());
        assertThat(feed).isNotEqualTo("not a feed");
    }

    @Test
    void an_unsaved_shell_equals_nothing_but_itself() {
        CalendarFeed shell = new CalendarFeed();

        assertThat(shell).isNotEqualTo(new CalendarFeed()).isEqualTo(shell);
    }

    @Test
    void a_link_issued_without_amounts_says_so() {
        assertThat(CalendarFeed.issue(HOUSEHOLD, USER, HASH, false, NOW).includesAmounts())
                .isFalse();
    }

    @Test
    void the_last_fetch_reads_back() {
        assertThat(lastUsed(NOW).lastUsedAt()).isEqualTo(NOW);
    }

    @Test
    void links_with_different_ids_hash_apart() {
        CalendarFeed feed = issued();
        CalendarFeed other = issued();
        ReflectionTestUtils.setField(
                feed, "id", UUID.fromString("00000000-0000-0000-0000-000000000001"));
        ReflectionTestUtils.setField(
                other, "id", UUID.fromString("00000000-0000-0000-0000-000000000002"));

        assertThat(feed.hashCode()).isNotEqualTo(other.hashCode());
    }

    @Test
    void printing_shows_ids_and_never_the_hash() {
        CalendarFeed feed = issued();

        assertThat(feed.toString())
                .contains(feed.id().toString(), USER.toString())
                .doesNotContain(HASH);
    }
}
