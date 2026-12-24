package com.budgetowl.calendar.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.common.RateLimitedException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** Misses count per address, live fetches per token, and the map never grows past its cap. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CalendarFeedRateLimiterTest {

    private final MovableClock clock = new MovableClock(Instant.parse("2026-12-24T10:00:00Z"));
    private final CalendarFeedRateLimiter limiter = new CalendarFeedRateLimiter(clock);

    @Test
    void a_live_link_is_never_refused_for_its_addresss_misses() {
        // Behind the stack's nginx every caller shares one address: a stranger missing from it
        // must not stop anybody's calendar.
        for (int miss = 0; miss < CalendarFeedRateLimiter.PER_ADDRESS; miss++) {
            limiter.recordMiss("10.0.0.2");
        }

        assertThatCode(() -> limiter.requireTokenAllowed("live-link")).doesNotThrowAnyException();
    }

    @Test
    void an_address_that_keeps_missing_is_refused_until_the_window_rolls() {
        for (int miss = 0; miss < CalendarFeedRateLimiter.PER_ADDRESS; miss++) {
            limiter.recordMiss("192.0.2.9");
        }

        assertThatThrownBy(() -> limiter.recordMiss("192.0.2.9"))
                .isInstanceOf(RateLimitedException.class)
                .satisfies(
                        refused ->
                                assertThat(((RateLimitedException) refused).retryAfter())
                                        .isPositive()
                                        .isLessThanOrEqualTo(CalendarFeedRateLimiter.WINDOW));
        assertThatCode(() -> limiter.recordMiss("192.0.2.10"))
                .as("another address is unaffected")
                .doesNotThrowAnyException();

        clock.advance(CalendarFeedRateLimiter.WINDOW.plusSeconds(1));
        assertThatCode(() -> limiter.recordMiss("192.0.2.9"))
                .as("never a lock that does not lift")
                .doesNotThrowAnyException();
    }

    @Test
    void three_apple_devices_on_a_five_minute_refresh_stay_well_inside_one_links_limit() {
        for (int fetch = 0; fetch < 3 * 12; fetch++) {
            limiter.requireTokenAllowed("family-link");
        }

        assertThat(CalendarFeedRateLimiter.PER_TOKEN).isGreaterThanOrEqualTo(120);
        assertThatCode(() -> limiter.requireTokenAllowed("family-link")).doesNotThrowAnyException();
    }

    @Test
    void one_link_is_refused_past_its_limit() {
        for (int fetch = 0; fetch < CalendarFeedRateLimiter.PER_TOKEN; fetch++) {
            limiter.requireTokenAllowed("leaked");
        }

        assertThatThrownBy(() -> limiter.requireTokenAllowed("leaked"))
                .isInstanceOf(RateLimitedException.class);
        assertThatCode(() -> limiter.requireTokenAllowed("another")).doesNotThrowAnyException();
    }

    @Test
    void at_the_cap_a_new_key_is_refused_rather_than_stored() {
        for (int key = 0; key < CalendarFeedRateLimiter.MAXIMUM_TRACKED_ADDRESSES; key++) {
            limiter.recordMiss("198.51.100." + key);
        }

        assertThatThrownBy(() -> limiter.recordMiss("203.0.113.1"))
                .isInstanceOf(RateLimitedException.class);
        assertThat(limiter.trackedAddresses())
                .isEqualTo(CalendarFeedRateLimiter.MAXIMUM_TRACKED_ADDRESSES);

        clock.advance(CalendarFeedRateLimiter.WINDOW.plusSeconds(1));
        assertThatCode(() -> limiter.recordMiss("203.0.113.1"))
                .as("expired windows make room again")
                .doesNotThrowAnyException();
        assertThat(limiter.trackedAddresses()).isEqualTo(1);
    }

    @Test
    void a_full_address_map_never_refuses_a_live_link() {
        for (int key = 0; key < CalendarFeedRateLimiter.MAXIMUM_TRACKED_ADDRESSES; key++) {
            limiter.recordMiss("198.51.100." + key);
        }
        assertThatThrownBy(() -> limiter.recordMiss("203.0.113.1"))
                .isInstanceOf(RateLimitedException.class);

        assertThatCode(() -> limiter.requireTokenAllowed("a-household-calendar"))
                .doesNotThrowAnyException();
        assertThatCode(() -> limiter.requireTokenAllowed("another-household-calendar"))
                .doesNotThrowAnyException();
    }

    private static final class MovableClock extends Clock {

        private Instant now;

        MovableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration by) {
            now = now.plus(by);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
