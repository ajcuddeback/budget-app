package com.budgetowl.networth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.budgetowl.common.jobs.BackgroundJobs;
import com.budgetowl.common.jobs.JobResult;
import com.budgetowl.config.NetWorthHistoryProperties;
import com.budgetowl.networth.persistence.NetWorthDirtyRepository;
import com.budgetowl.networth.persistence.NetWorthDirtyRepository.Dirty;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** The job's handling of a household that keeps failing, with no database. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class NetWorthHistoryJobTest {

    /** A clock the test moves a day at a time. */
    private static final class Day extends Clock {
        private Instant now = Instant.parse("2026-08-20T12:00:00Z");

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

    private final NetWorthDirtyRepository dirty = mock(NetWorthDirtyRepository.class);
    private final NetWorthHistoryRebuilder rebuilder = mock(NetWorthHistoryRebuilder.class);
    private final Day clock = new Day();
    private final BackgroundJobs jobs = new BackgroundJobs(clock);
    private final NetWorthHistoryJob job =
            new NetWorthHistoryJob(
                    dirty,
                    rebuilder,
                    clock,
                    jobs,
                    new NetWorthHistoryProperties(true, Duration.ofMinutes(3)));

    private final Dirty broken = new Dirty(UUID.randomUUID(), null, Instant.EPOCH);
    private final Dirty healthy = new Dirty(UUID.randomUUID(), null, Instant.EPOCH.plusSeconds(1));

    private void later(long minutes) {
        clock.now = clock.now.plusSeconds(minutes * 60);
    }

    @Test
    void a_household_that_fails_waits_three_minutes_then_double_to_an_hour() {
        when(dirty.findAll()).thenReturn(List.of(broken, healthy));
        when(rebuilder.rebuild(broken)).thenThrow(new IllegalStateException("cannot rebuild"));

        job.rebuildStale(); // fails: waits 3
        later(2);
        job.rebuildStale(); // still waiting
        later(1);
        job.rebuildStale(); // tries again at 3, fails: waits 6
        later(5);
        job.rebuildStale(); // still waiting
        later(1);
        job.rebuildStale(); // tries at 6, fails: waits 12

        verify(rebuilder, times(3)).rebuild(broken);
        verify(rebuilder, times(5)).rebuild(healthy);
        assertThat(NetWorthHistoryJob.waitAfter(1)).hasMinutes(3);
        assertThat(NetWorthHistoryJob.waitAfter(2)).hasMinutes(6);
        assertThat(NetWorthHistoryJob.waitAfter(3)).hasMinutes(12);
        assertThat(NetWorthHistoryJob.waitAfter(5)).hasMinutes(48);
        assertThat(NetWorthHistoryJob.waitAfter(6)).hasMinutes(60);
        assertThat(NetWorthHistoryJob.waitAfter(40)).hasMinutes(60);
    }

    @Test
    void the_nightly_rebuild_ends_the_wait() {
        when(dirty.findAll()).thenReturn(List.of(broken));
        when(rebuilder.rebuild(broken)).thenThrow(new IllegalStateException("cannot rebuild"));
        job.rebuildStale();
        verify(rebuilder, times(1)).rebuild(broken);

        clock.now = clock.now.plusSeconds(60);
        assertThat(job.markEverythingOnANewDay()).isTrue();
        job.rebuildStale();

        verify(rebuilder, times(2)).rebuild(broken);
    }

    @Test
    void a_success_resets_the_wait() {
        when(dirty.findAll()).thenReturn(List.of(broken));
        when(rebuilder.rebuild(any()))
                .thenThrow(new IllegalStateException("one"))
                .thenReturn(1)
                .thenThrow(new IllegalStateException("two"));

        job.rebuildStale();
        later(3);
        job.rebuildStale(); // succeeds
        job.rebuildStale(); // fails: waits the first 3 again, not 6
        later(3);
        org.mockito.Mockito.doReturn(1).when(rebuilder).rebuild(any());
        job.rebuildStale();

        verify(rebuilder, times(4)).rebuild(broken);
    }

    @Test
    void an_error_is_not_swallowed() {
        when(dirty.findAll()).thenReturn(List.of(broken));
        when(rebuilder.rebuild(broken)).thenThrow(new OutOfMemoryError("heap"));

        org.assertj.core.api.Assertions.assertThatThrownBy(job::rebuildStale)
                .isInstanceOf(OutOfMemoryError.class);
    }

    private JobResult lastResult() {
        return jobs.statuses().getFirst().lastResult();
    }

    @Test
    void system_health_hears_how_each_pass_went() {
        when(dirty.findAll()).thenReturn(List.of(broken, healthy));
        when(rebuilder.rebuild(broken)).thenThrow(new IllegalStateException("cannot rebuild"));

        job.runDueWork();
        assertThat(lastResult()).isEqualTo(JobResult.PARTLY_FAILED);

        // The broken household is waiting out its backoff: not rebuilt, so not "worked".
        when(dirty.findAll()).thenReturn(List.of(broken));
        later(1);
        job.runDueWork();
        assertThat(lastResult()).isEqualTo(JobResult.FAILED);

        when(dirty.findAll()).thenReturn(List.of());
        job.runDueWork();
        assertThat(lastResult()).isEqualTo(JobResult.SUCCEEDED);
        assertThat(jobs.statuses().getFirst().key()).isEqualTo(NetWorthHistoryJob.JOB_KEY);
    }
}
