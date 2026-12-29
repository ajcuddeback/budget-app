package com.budgetowl.common;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;

/**
 * When Nightjar Budget last heard from the bank behind a figure, and whether it is having trouble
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

    /**
     * How long a bank's own figure may stand still while checks succeed before it is called quiet
     * (#184, rule 33f): a day and a half, so one slow day at a bank is not news, but six missed
     * checks in a row are.
     */
    public static final Duration QUIET_AFTER = Duration.ofHours(36);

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

    /**
     * When the bank last sent something new, if it has been quiet (#184, rule 33f): its figure is
     * older than {@link #QUIET_AFTER} before the last successful check. Not while the check itself
     * is failing, which says so already, and never a failure: nothing is suspended for it.
     *
     * @param figureAt the bank's own date for its latest figure; null when it sent none
     */
    public Optional<Instant> quietSince(Instant figureAt) {
        if (failing || checkedAt == null || figureAt == null) {
            return Optional.empty();
        }
        return figureAt.isBefore(checkedAt.minus(QUIET_AFTER))
                ? Optional.of(figureAt)
                : Optional.empty();
    }
}
