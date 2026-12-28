package com.budgetowl.logs.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** One download at a time per instance (docs/features/logs.md, API). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LogExportGateTest {

    private Instant now = Instant.parse("2026-12-27T09:00:00Z");

    private final Clock clock =
            new Clock() {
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
            };

    private final LogExportGate gate = new LogExportGate(clock);

    @Test
    void a_second_download_is_refused_while_the_first_runs_and_let_in_once_it_ends() {
        Optional<LogExportGate.Pass> first = gate.tryEnter();

        assertThat(first).isPresent();
        assertThat(gate.tryEnter()).isEmpty();

        first.orElseThrow().close();

        assertThat(gate.tryEnter()).isPresent();
    }

    @Test
    void a_pass_nobody_returned_lapses_so_downloads_are_not_blocked_for_good() {
        assertThat(gate.tryEnter()).isPresent();

        now = now.plus(LogExportGate.LEASE).minusSeconds(1);
        assertThat(gate.tryEnter()).isEmpty();

        now = now.plus(Duration.ofSeconds(1));
        assertThat(gate.tryEnter()).isPresent();
    }

    @Test
    void a_lapsed_pass_returned_late_does_not_free_the_one_that_replaced_it() {
        LogExportGate.Pass lapsed = gate.tryEnter().orElseThrow();
        now = now.plus(LogExportGate.LEASE);
        LogExportGate.Pass current = gate.tryEnter().orElseThrow();

        lapsed.close();

        assertThat(gate.tryEnter()).isEmpty();
        current.close();
        assertThat(gate.tryEnter()).isPresent();
    }
}
