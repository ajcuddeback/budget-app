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
}
