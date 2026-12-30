package com.budgetowl.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** When the bank behind a figure was last reached, and whether it is failing to be now (#174). */
class BankCheckTest {

    private static final Instant NOW = Instant.parse("2026-12-25T15:12:00Z");

    private static Instant hoursAgo(long hours) {
        return NOW.minus(Duration.ofHours(hours));
    }

    @Test
    void aSyncThatLastSucceededIsNotFailing() {
        BankCheck check = BankCheck.of("OK", hoursAgo(2), hoursAgo(2), NOW);

        assertThat(check.checkedAt()).isEqualTo(hoursAgo(2));
        assertThat(check.failing()).isFalse();
    }

    @Test
    void aTryAfterTheLastSuccessIsFailingAndKeepsTheLastSuccess() {
        BankCheck check = BankCheck.of("PROVIDER_DOWN", hoursAgo(1), hoursAgo(7), NOW);

        assertThat(check.checkedAt()).isEqualTo(hoursAgo(7));
        assertThat(check.failing()).isTrue();
    }

    @Test
    void aStoppedConnectionIsFailingEvenWhenItsLastTrySucceeded() {
        assertThat(BankCheck.of("NEEDS_RECONNECT", hoursAgo(1), hoursAgo(1), NOW).failing())
                .isTrue();
        assertThat(BankCheck.of("SUSPENDED", hoursAgo(1), hoursAgo(1), NOW).failing()).isTrue();
        assertThat(BankCheck.of("KEY_UNAVAILABLE", hoursAgo(1), hoursAgo(1), NOW).failing())
                .isTrue();
    }

    @Test
    void twoMissedScheduledChecksAreFailingWhateverTheState() {
        assertThat(BankCheck.of("OK", hoursAgo(12), hoursAgo(12), NOW).failing()).isFalse();
        assertThat(BankCheck.of("OK", hoursAgo(14), hoursAgo(14), NOW).failing()).isTrue();
    }

    @Test
    void neverTriedIsNotFailingAndTriedButNeverReachedIs() {
        assertThat(BankCheck.of("OK", null, null, NOW)).isEqualTo(new BankCheck(null, false));
        assertThat(BankCheck.of("PROVIDER_DOWN", hoursAgo(1), null, NOW))
                .isEqualTo(new BankCheck(null, true));
    }

    // ------------------------------------------------------------- quiet banks, #184 rule 33f

    @Test
    void aBankFigureOlderThanADayAndAHalfBeforeASucceedingCheckIsQuiet() {
        // The owner's Northbank links: stuck at Dec 25 02:18 while every check succeeds.
        Instant figure = Instant.parse("2026-12-25T02:18:00Z");
        Instant checked = Instant.parse("2026-12-27T02:56:00Z");
        BankCheck check = BankCheck.of("OK", checked, checked, checked.plusSeconds(60));

        assertThat(check.failing()).isFalse();
        assertThat(check.quietSince(figure)).contains(figure);
    }

    @Test
    void quietStartsJustPastThirtySixHours() {
        BankCheck check = BankCheck.of("OK", NOW, NOW, NOW);

        assertThat(check.quietSince(NOW.minus(BankCheck.QUIET_AFTER))).isEmpty();
        assertThat(check.quietSince(NOW.minus(BankCheck.QUIET_AFTER).minusSeconds(1)))
                .contains(NOW.minus(BankCheck.QUIET_AFTER).minusSeconds(1));
        assertThat(check.quietSince(hoursAgo(1))).isEmpty();
    }

    @Test
    void aFailingCheckIsNeverAlsoQuietAndNoFigureIsNeverQuiet() {
        // A failing check says so already; quiet is only for checks that succeed.
        assertThat(
                        BankCheck.of("PROVIDER_DOWN", hoursAgo(1), hoursAgo(7), NOW)
                                .quietSince(hoursAgo(72)))
                .isEmpty();
        assertThat(BankCheck.of("OK", hoursAgo(1), hoursAgo(1), NOW).quietSince(null)).isEmpty();
        assertThat(BankCheck.of("OK", null, null, NOW).quietSince(hoursAgo(72))).isEmpty();
    }
}
