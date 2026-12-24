package com.budgetowl.instance.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Where closing prices come from (ADR-0071). One implementation today, Tiingo, so another provider
 * can be added without touching anything that reads a price.
 *
 * <p>An implementation sends <b>only the ticker</b> (and the self-hoster's own key): nothing about
 * a position, a household or a user can reach it, because nothing but a ticker is passed in.
 */
public interface SecurityPriceSource {

    /** The host requests go to, as the admin console names it beside the switch. */
    String host();

    /** Whether the self-hoster has set a key. Without one nothing is ever asked. */
    boolean configured();

    /**
     * @param symbol a ticker that matches {@code InvestmentPosition.SYMBOL}
     * @throws Unavailable for any failure: unreachable, slow, refused, or an answer that is not a
     *     price. The caller keeps the last good price either way
     */
    Quote fetch(String symbol) throws Unavailable;

    /**
     * A closing price as the provider stated it, per share in USD, not yet judged plausible.
     *
     * @param takenAt the day the close was for, as the provider dated it
     */
    record Quote(String symbol, BigDecimal price, Instant takenAt) {

        public Quote {
            Objects.requireNonNull(symbol, "symbol");
            Objects.requireNonNull(price, "price");
            Objects.requireNonNull(takenAt, "takenAt");
        }

        /** No price and no ticker: a quote is not logged. */
        @Override
        public String toString() {
            return "Quote[redacted]";
        }
    }

    /** A fetch that produced no usable price. The reason is a fixed word, never response text. */
    final class Unavailable extends Exception {

        private static final long serialVersionUID = 1L;

        public Unavailable(String reason) {
            super(reason);
        }

        public Unavailable(String reason, Throwable cause) {
            super(reason, cause);
        }
    }
}
