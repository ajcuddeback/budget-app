package com.budgetowl.instance.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.budgetowl.instance.domain.InstanceSettings;
import com.budgetowl.instance.persistence.InstanceSettingsRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** Today is read in the instance's time zone, and a new zone applies at once (ADR-0053). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class InstanceTimeZoneTest {

    private final InstanceSettingsRepository settings = mock(InstanceSettingsRepository.class);
    private final InstanceTimeZone instanceZone = new InstanceTimeZone(settings);

    @Test
    void it_is_utc_until_one_is_chosen() {
        assertThat(instanceZone.clock().getZone()).isEqualTo(ZoneId.of("UTC"));
    }

    @Test
    void the_saved_zone_is_loaded_at_start_up() {
        InstanceSettings saved = mock(InstanceSettings.class);
        when(saved.timeZone()).thenReturn("Asia/Tokyo");
        when(settings.findCurrent()).thenReturn(Optional.of(saved));

        instanceZone.afterSingletonsInstantiated();

        assertThat(instanceZone.clock().getZone()).isEqualTo(ZoneId.of("Asia/Tokyo"));
    }

    @Test
    void a_zone_chosen_later_applies_to_the_clock_already_handed_out() {
        Clock clock = instanceZone.clock();
        // 01:19 UTC on December 1 is 8:19 p.m. on November 30 in New York.
        Instant instant = Instant.parse("2026-12-01T01:19:00Z");
        assertThat(LocalDate.ofInstant(instant, clock.getZone())).isEqualTo("2026-12-01");

        instanceZone.use("America/New_York");

        assertThat(clock.getZone()).isEqualTo(ZoneId.of("America/New_York"));
        assertThat(LocalDate.ofInstant(instant, clock.getZone())).isEqualTo("2026-11-30");
        assertThat(LocalDate.now(Clock.fixed(instant, clock.getZone()))).isEqualTo("2026-11-30");
    }

    @Test
    void the_clock_still_tells_real_time() {
        Instant before = Instant.now();

        assertThat(instanceZone.clock().instant()).isBetween(before, Instant.now());
    }
}
