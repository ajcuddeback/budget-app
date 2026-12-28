package com.budgetowl.common.jobs;

import com.budgetowl.logs.domain.CorrelationIds;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;
import org.slf4j.MDC;

/**
 * One registered job's record of its runs. Obtained from {@link BackgroundJobs#register}.
 *
 * <p>Thread-safe: the state is one immutable {@link JobStatus} swapped atomically, so the page
 * never reads a run that is half started.
 */
public final class JobRecorder {

    private final Clock clock;
    private final AtomicReference<JobStatus> state;

    JobRecorder(String key, Duration every, Clock clock) {
        this.clock = clock;
        this.state = new AtomicReference<>(JobStatus.never(key, every));
    }

    /**
     * Runs {@code work}, recording when it started and finished and how it ended.
     *
     * <p>An exception is recorded as {@link JobResult#FAILED} and <b>thrown on</b>, unchanged, so
     * the scheduler and the log see exactly what they saw before this existed. Only the result is
     * kept: never its message or its type.
     *
     * @param judge how the value {@code work} returned is to be read, e.g. a count of failures
     * @return what {@code work} returned
     */
    public <T> T run(Supplier<T> work, Function<? super T, JobResult> judge) {
        state.updateAndGet(current -> current.started(clock.instant()));
        JobResult result = JobResult.FAILED;
        // Every line one run logs carries one id, so Admin → Logs can show the run as one story
        // (docs/features/logs.md rule 7). A run started inside a request keeps the request's.
        boolean ownId = MDC.get(CorrelationIds.MDC_KEY) == null;
        if (ownId) {
            MDC.put(CorrelationIds.MDC_KEY, CorrelationIds.fresh());
        }
        try {
            T value = work.get();
            result = judge.apply(value);
            return value;
        } finally {
            JobResult ended = result == null ? JobResult.FAILED : result;
            state.updateAndGet(current -> current.finished(clock.instant(), ended));
            if (ownId) {
                MDC.remove(CorrelationIds.MDC_KEY);
                MDC.remove(CorrelationIds.HOUSEHOLD_MDC_KEY);
            }
        }
    }

    /** As {@link #run(Supplier, Function)}, for work that ends well whenever it returns. */
    public void run(Runnable work) {
        run(
                () -> {
                    work.run();
                    return JobResult.SUCCEEDED;
                },
                Function.identity());
    }

    /** As of now. */
    public JobStatus status() {
        return state.get();
    }
}
