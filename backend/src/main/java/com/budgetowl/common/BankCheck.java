package com.budgetowl.common;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;

/**
 * When Budget Owl last heard from the bank behind a figure, and whether it is having trouble
 * hearing from it now (#174, docs/features/bank-connections.md rule 33b). A figure the bank sent
 * carries its own date; this is the other fact, kept apart so a screen never mixes the two.
 *
 * @param checkedAt the connection's last successful sync; null before the first
 * @param failing the last try failed, the connection is stopped, or two scheduled checks have
 *     passed with no success
 */
public record BankCheck(Instant checkedAt, boolean failing) {

    /**
     * Two scheduled checks (every 6 hours, rule 13) and an hour to spare. Past this with no success
     * the schedule is not reaching the bank, whatever the reason.
     */
    public static final Duration STALE_AFTER = Duration.ofHours(13);

    /** States in which the schedule does not run at all (rule 33). */
    private static final Set<String> STOPPED =
            Set.of("SUSPENDED", "KEY_UNAVAILABLE", "NEEDS_RECONNECT");

    /**
     * @param status the connection's state, by name
     * @param lastAttemptAt its last try, successful or not; null before the first
     * @param lastSuccessAt its last successful sync; null before the first
     */
    public static BankCheck of(
            String status, Instant lastAttemptAt, Instant lastSuccessAt, Instant now) {
        boolean triedSince =
                lastAttemptAt != null
                        && (lastSuccessAt == null || lastAttemptAt.isAfter(lastSuccessAt));
        boolean stale = lastSuccessAt != null && lastSuccessAt.isBefore(now.minus(STALE_AFTER));
        return new BankCheck(lastSuccessAt, STOPPED.contains(status) || triedSince || stale);
    }
}
