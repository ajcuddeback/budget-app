package com.budgetowl.networth.service;

import com.budgetowl.networth.persistence.NetWorthDirtyRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * The background work behind net worth history: rebuild what is stale every few minutes, and
 * rebuild everything once a day as the safety net for any write that forgot to say it changed
 * something (docs/features/net-worth-history.md, ADR-0055).
 *
 * <p>Not transactional itself: each household is its own transaction ({@link
 * NetWorthHistoryRebuilder}), so one household's failure rolls back only its own rebuild, and its
 * mark stays to be tried again. The day is the instance's (ADR-0053), read when the work runs, so a
 * changed time zone takes effect without a restart.
 *
 * <p>A system actor across households, and read-only on financial data. Logs name a household id
 * and counts, never an amount or a name.
 */
@Service
public class NetWorthHistoryJob {

    private static final Logger log = LoggerFactory.getLogger(NetWorthHistoryJob.class);

    private final NetWorthDirtyRepository dirty;
    private final NetWorthHistoryRebuilder rebuilder;
    private final Clock clock;

    /** After a failure a household waits this long, and twice as long after each one more. */
    static final Duration FIRST_WAIT = Duration.ofMinutes(3);

    /** ...up to this long. A success, or the nightly rebuild, starts it again. */
    static final Duration LONGEST_WAIT = Duration.ofHours(1);

    private record Backoff(int failures, Instant retryAt) {}

    /** The day the safety net last ran; null until the first run after start-up. */
    private volatile LocalDate fullRebuildOn;

    /** Consecutive failures per household; only the job's own thread touches it. */
    private final Map<UUID, Backoff> failures = new ConcurrentHashMap<>();

    public NetWorthHistoryJob(
            NetWorthDirtyRepository dirty, NetWorthHistoryRebuilder rebuilder, Clock clock) {
        this.dirty = dirty;
        this.rebuilder = rebuilder;
        this.clock = clock;
    }

    /** What the scheduler runs. */
    public void runDueWork() {
        markEverythingOnANewDay();
        rebuildStale();
    }

    /**
     * Marks every household for a full rebuild the first time it runs on each calendar day in the
     * instance's zone, which is just after midnight, and on the first run after start-up: a server
     * that was off for a week then catches up at once.
     *
     * @return whether it marked
     */
    boolean markEverythingOnANewDay() {
        LocalDate today = LocalDate.now(clock);
        if (today.equals(fullRebuildOn)) {
            return false;
        }
        int households = dirty.markAll();
        // A household that kept failing gets another chance with the nightly rebuild, at once.
        failures.clear();
        fullRebuildOn = today;
        log.info("net worth history marked for a full rebuild households={}", households);
        return true;
    }

    /** 3 minutes, then double each time, to an hour. */
    static Duration waitAfter(int failures) {
        Duration wait = FIRST_WAIT;
        for (int i = 1; i < failures && wait.compareTo(LONGEST_WAIT) < 0; i++) {
            wait = wait.multipliedBy(2);
        }
        return wait.compareTo(LONGEST_WAIT) > 0 ? LONGEST_WAIT : wait;
    }

    /**
     * Rebuilds every stale household, the longest-waiting first.
     *
     * @return how many were rebuilt
     */
    public int rebuildStale() {
        int rebuilt = 0;
        for (NetWorthDirtyRepository.Dirty mark : dirty.findAll()) {
            UUID household = mark.householdId();
            Backoff waiting = failures.get(household);
            if (waiting != null && clock.instant().isBefore(waiting.retryAt())) {
                continue;
            }
            try {
                rebuilder.rebuild(mark);
                failures.remove(household);
                rebuilt++;
            } catch (Exception failure) {
                // One household must not stop the others, and its mark stays, so it is tried
                // again next time, up to a limit: a rebuild that can never succeed must not be
                // retried every few minutes for ever. An Error (out of memory) is not caught: it
                // is not this household's problem to log and carry on from.
                int failed = waiting == null ? 1 : waiting.failures() + 1;
                Duration wait = waitAfter(failed);
                failures.put(household, new Backoff(failed, clock.instant().plus(wait)));
                log.warn(
                        "net worth history not rebuilt householdId={} type={} failures={}"
                                + " retryInMinutes={}",
                        household,
                        failure.getClass().getSimpleName(),
                        failed,
                        wait.toMinutes());
            }
        }
        return rebuilt;
    }
}
