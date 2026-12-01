package com.budgetowl.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** Today is read in the instance's time zone (ADR-0053). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class InstanceTimeZoneTest {

    @Test
    void the_clock_runs_in_the_configured_zone_so_8pm_in_new_york_is_still_the_30th() {
        Clock clock = new CoreConfig().clock("America/New_York");
        assertThat(clock.getZone()).isEqualTo(ZoneId.of("America/New_York"));

        // 01:19 UTC on December 1 is 8:19 p.m. on November 30 in New York.
        Clock at = Clock.fixed(Instant.parse("2026-12-01T01:19:00Z"), clock.getZone());
        assertThat(LocalDate.now(at)).isEqualTo(LocalDate.parse("2026-11-30"));
    }

    @Test
    void unset_it_is_utc_as_before() {
        assertThat(new CoreConfig().clock("UTC").getZone()).isEqualTo(ZoneId.of("UTC"));
    }

    @Test
    void a_zone_that_does_not_exist_stops_the_app_rather_than_falling_back() {
        assertThatThrownBy(() -> new CoreConfig().clock("Mars/Olympus_Mons"))
                .isInstanceOf(DateTimeException.class);
    }
}
