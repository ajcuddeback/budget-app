package com.budgetowl.common.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** How one job's runs are judged and kept (ADR-0070). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class JobRecorderTest {

    private static final Instant NOW = Instant.parse("2026-12-24T03:00:00Z");

    private final JobRecorder job =
            new JobRecorder("BANK_SYNC", Duration.ofHours(6), Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void work_that_returns_ends_well_and_is_remembered_as_the_last_success() {
        job.run(() -> {});

        JobStatus status = job.status();
        assertThat(status.lastResult()).isEqualTo(JobResult.SUCCEEDED);
        assertThat(status.lastSucceededAt()).isEqualTo(NOW);
        assertThat(status.lastFinishedAt()).isEqualTo(NOW);
        assertThat(status.consecutiveFailures()).isZero();
        assertThat(status.running()).isFalse();
    }

    @Test
    void a_judge_that_gives_no_verdict_counts_as_a_failure() {
        job.run(() -> "done", ignored -> null);

        assertThat(job.status().lastResult()).isEqualTo(JobResult.FAILED);
        assertThat(job.status().consecutiveFailures()).isEqualTo(1);
        assertThat(job.status().lastSucceededAt()).isNull();
    }

    @Test
    void a_judge_that_throws_counts_as_a_failure_and_the_exception_goes_on() {
        IllegalStateException unreadable = new IllegalStateException("unreadable");

        assertThatThrownBy(
                        () ->
                                job.run(
                                        () -> 3,
                                        ignored -> {
                                            throw unreadable;
                                        }))
                .isSameAs(unreadable);

        assertThat(job.status().lastResult()).isEqualTo(JobResult.FAILED);
        assertThat(job.status().running()).isFalse();
    }

    @Test
    void a_failure_after_a_success_keeps_when_it_last_succeeded() {
        Instant later = NOW.plus(Duration.ofHours(6));
        JobStatus succeeded =
                JobStatus.never("BANK_SYNC", Duration.ofHours(6))
                        .started(NOW)
                        .finished(NOW, JobResult.SUCCEEDED);

        JobStatus failed = succeeded.started(later).finished(later, JobResult.FAILED);

        assertThat(failed.lastSucceededAt()).isEqualTo(NOW);
        assertThat(failed.lastFinishedAt()).isEqualTo(later);
        assertThat(failed.lastStartedAt()).isEqualTo(later);
        assertThat(failed.consecutiveFailures()).isEqualTo(1);
    }

    @Test
    void a_run_that_starts_keeps_the_last_finished_run_on_show() {
        Instant later = NOW.plus(Duration.ofHours(6));
        JobStatus finished =
                JobStatus.never("BANK_SYNC", Duration.ofHours(6))
                        .started(NOW)
                        .finished(NOW, JobResult.PARTLY_FAILED);

        JobStatus running = finished.started(later);

        assertThat(running.running()).isTrue();
        assertThat(running.lastStartedAt()).isEqualTo(later);
        assertThat(running.lastFinishedAt()).isEqualTo(NOW);
        assertThat(running.lastResult()).isEqualTo(JobResult.PARTLY_FAILED);
        assertThat(running.consecutiveFailures()).isEqualTo(1);
        assertThat(running.key()).isEqualTo("BANK_SYNC");
        assertThat(running.every()).isEqualTo(Duration.ofHours(6));
    }
}
