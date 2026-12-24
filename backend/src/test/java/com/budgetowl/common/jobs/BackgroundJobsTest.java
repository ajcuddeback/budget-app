package com.budgetowl.common.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/** The run record System health reads (ADR-0070): what is kept, and what is never kept. */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BackgroundJobsTest {

    private static final class Ticking extends Clock {
        Instant now = Instant.parse("2026-12-23T10:00:00Z");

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
            Instant at = now;
            now = now.plusSeconds(1);
            return at;
        }
    }

    private final Ticking clock = new Ticking();
    private final BackgroundJobs jobs = new BackgroundJobs(clock);

    @Test
    void a_registered_job_that_has_not_run_says_so() {
        jobs.register("METAL_PRICES", Duration.ofMinutes(5));

        JobStatus status = jobs.statuses().getFirst();
        assertThat(status.key()).isEqualTo("METAL_PRICES");
        assertThat(status.every()).isEqualTo(Duration.ofMinutes(5));
        assertThat(status.lastStartedAt()).isNull();
        assertThat(status.lastResult()).isNull();
        assertThat(status.running()).isFalse();
    }

    @Test
    void a_run_records_when_it_started_and_finished_and_how_it_ended() {
        JobRecorder job = jobs.register("NET_WORTH_HISTORY", Duration.ofMinutes(3));

        int value = job.run(() -> 7, stored -> JobResult.PARTLY_FAILED);

        assertThat(value).isEqualTo(7);
        JobStatus status = job.status();
        assertThat(status.lastStartedAt()).isEqualTo(Instant.parse("2026-12-23T10:00:00Z"));
        assertThat(status.lastFinishedAt()).isEqualTo(Instant.parse("2026-12-23T10:00:01Z"));
        assertThat(status.lastResult()).isEqualTo(JobResult.PARTLY_FAILED);
        assertThat(status.lastSucceededAt()).isNull();
        assertThat(status.consecutiveFailures()).isEqualTo(1);
    }

    @Test
    void a_success_clears_the_run_of_failures_and_a_skip_counts_as_well() {
        JobRecorder job = jobs.register("METAL_PRICES", Duration.ofMinutes(5));
        job.run(() -> 0, ignored -> JobResult.FAILED);
        job.run(() -> 0, ignored -> JobResult.FAILED);
        assertThat(job.status().consecutiveFailures()).isEqualTo(2);

        job.run(() -> 0, ignored -> JobResult.SKIPPED);

        assertThat(job.status().consecutiveFailures()).isZero();
        assertThat(job.status().lastSucceededAt()).isEqualTo(job.status().lastFinishedAt());
    }

    @Test
    void an_exception_is_recorded_as_failed_and_thrown_on_unchanged() {
        JobRecorder job = jobs.register("IDEMPOTENCY_PURGE", Duration.ofHours(1));
        IllegalStateException boom = new IllegalStateException("household 1234 rent 950.00");

        assertThatThrownBy(
                        () ->
                                job.run(
                                        () -> {
                                            throw boom;
                                        }))
                .isSameAs(boom);

        JobStatus status = job.status();
        assertThat(status.lastResult()).isEqualTo(JobResult.FAILED);
        assertThat(status.running()).isFalse();
        // Only the result: the message, which a job might fill with anything, is not kept.
        assertThat(status.toString()).doesNotContain("1234").doesNotContain("950.00");
    }

    @Test
    void a_run_in_progress_is_shown_as_running() {
        JobRecorder job = jobs.register("NET_WORTH_HISTORY", Duration.ofMinutes(3));
        boolean[] seen = new boolean[1];

        job.run(() -> seen[0] = job.status().running());

        assertThat(seen[0]).isTrue();
        assertThat(job.status().running()).isFalse();
    }

    @Test
    void jobs_are_listed_in_key_order() {
        jobs.register("NET_WORTH_HISTORY", Duration.ofMinutes(3));
        jobs.register("BANK_SYNC", Duration.ofHours(6));
        jobs.register("METAL_PRICES", Duration.ofMinutes(5));

        assertThat(jobs.statuses())
                .extracting(JobStatus::key)
                .containsExactly("BANK_SYNC", "METAL_PRICES", "NET_WORTH_HISTORY");
    }

    @Test
    void a_key_is_screaming_snake_case_and_registered_once() {
        jobs.register("METAL_PRICES", Duration.ofMinutes(5));

        assertThatThrownBy(() -> jobs.register("METAL_PRICES", Duration.ofMinutes(5)))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> jobs.register("metal-prices", Duration.ofMinutes(5)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> jobs.register("<script>", Duration.ofMinutes(5)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> jobs.register("BANK_SYNC", Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
