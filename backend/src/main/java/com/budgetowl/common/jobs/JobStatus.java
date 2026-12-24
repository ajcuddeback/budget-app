package com.budgetowl.common.jobs;

import java.time.Duration;
import java.time.Instant;

/**
 * One background job, as of now.
 *
 * @param key the job's stable name, which the clients translate
 * @param every how long the scheduler waits between runs
 * @param running whether a run has started and not finished
 * @param lastStartedAt when the last run began; null if none has since the server started
 * @param lastFinishedAt when the last run ended; null while the first is still going
 * @param lastResult how the last finished run ended; null if none has finished
 * @param lastSucceededAt when a run last ended {@link JobResult#SUCCEEDED} or {@link
 *     JobResult#SKIPPED}
 * @param consecutiveFailures finished runs in a row that ended failed or partly failed
 */
public record JobStatus(
        String key,
        Duration every,
        boolean running,
        Instant lastStartedAt,
        Instant lastFinishedAt,
        JobResult lastResult,
        Instant lastSucceededAt,
        int consecutiveFailures) {

    static JobStatus never(String key, Duration every) {
        return new JobStatus(key, every, false, null, null, null, null, 0);
    }

    JobStatus started(Instant at) {
        return new JobStatus(
                key,
                every,
                true,
                at,
                lastFinishedAt,
                lastResult,
                lastSucceededAt,
                consecutiveFailures);
    }

    JobStatus finished(Instant at, JobResult result) {
        boolean good = result == JobResult.SUCCEEDED || result == JobResult.SKIPPED;
        return new JobStatus(
                key,
                every,
                false,
                lastStartedAt,
                at,
                result,
                good ? at : lastSucceededAt,
                good ? 0 : consecutiveFailures + 1);
    }
}
