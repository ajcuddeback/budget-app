package com.budgetowl.bank.domain;

import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.RateLimitedException;
import java.time.Duration;
import java.time.Instant;

/**
 * A {@code 429} that says whose limit it is (rule 15): Nightjar's own budget of requests ({@code
 * bank-calls-limited}), or SimpleFIN's answer ({@code provider-rate-limited}). Both carry the wait
 * and the instant it ends, so a screen can say when to try again.
 */
public final class BankLimitException extends RateLimitedException {

    private static final long serialVersionUID = 1L;

    private BankLimitException(ErrorCode code, Duration wait, Instant until) {
        super(code, wait, until);
    }

    /** Nightjar's own budget, until {@code until}. */
    public static BankLimitException ours(Instant until, Instant now) {
        return of(ErrorCode.BANK_CALLS_LIMITED, until, now);
    }

    /** SimpleFIN answered 429; Nightjar Budget waits until {@code until}. */
    public static BankLimitException provider(Instant until, Instant now) {
        return of(ErrorCode.PROVIDER_RATE_LIMITED, until, now);
    }

    private static BankLimitException of(ErrorCode code, Instant until, Instant now) {
        Duration wait = Duration.between(now, until);
        if (wait.compareTo(Duration.ofSeconds(1)) < 0) {
            wait = Duration.ofSeconds(1);
        }
        return new BankLimitException(code, wait, now.plus(wait));
    }
}
