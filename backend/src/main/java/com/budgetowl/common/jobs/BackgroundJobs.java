package com.budgetowl.common.jobs;

import java.time.Clock;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Every background job this server runs, and how each one's last run went — what the admin
 * console's System health block reads (docs/features/system-health.md, ADR-0070).
 *
 * <p><b>A job registers itself.</b> The class that does the work calls {@link #register} once, in
 * its constructor, and wraps its scheduled entry point in {@link JobRecorder#run}. Nothing here has
 * a list of jobs to keep up to date, so a feature that adds a job (as bank sync did) appears on the
 * page by being written, not by somebody remembering this class.
 *
 * <p><b>In memory, on purpose.</b> A run's record lives as long as the process: no table, no
 * migration, and nothing written on every tick of every job. After a restart a job reads "not run
 * since the server started", which is true, and the page shows when that was. The jobs that matter
 * run within minutes of start-up.
 *
 * <p>What is recorded is a result and two instants. <b>Never an exception's message, a class name,
 * an amount or a household id</b>: those stay in the log, where the job already writes them without
 * amounts or names.
 */
@Component
public class BackgroundJobs {

    /** A key is an API value: {@code SCREAMING_SNAKE_CASE}, as every enum on the wire is. */
    private static final Pattern KEY = Pattern.compile("[A-Z][A-Z0-9_]{0,63}");

    private final Clock clock;
    private final Map<String, JobRecorder> jobs = new ConcurrentHashMap<>();

    public BackgroundJobs(Clock clock) {
        this.clock = clock;
    }

    /**
     * Adds a job to the list.
     *
     * @param key the job's stable name on the wire, which the clients translate. One per job
     * @param every how long the scheduler waits between runs, so a client can say how often it runs
     *     and the page can notice one that has stopped
     * @throws IllegalArgumentException for a key that is not {@code SCREAMING_SNAKE_CASE}
     * @throws IllegalStateException for a key already registered, which is two jobs answering to
     *     one name and a bug
     */
    public JobRecorder register(String key, Duration every) {
        if (key == null || !KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("a job key is SCREAMING_SNAKE_CASE: " + key);
        }
        if (every == null || every.isNegative() || every.isZero()) {
            throw new IllegalArgumentException("a job runs at an interval above zero: " + key);
        }
        JobRecorder recorder = new JobRecorder(key, every, clock);
        if (jobs.putIfAbsent(key, recorder) != null) {
            throw new IllegalStateException("a job called " + key + " is already registered");
        }
        return recorder;
    }

    /** Every registered job's last run, in key order so the page does not reshuffle. */
    public List<JobStatus> statuses() {
        return jobs.values().stream()
                .map(JobRecorder::status)
                .sorted(Comparator.comparing(JobStatus::key))
                .toList();
    }
}
