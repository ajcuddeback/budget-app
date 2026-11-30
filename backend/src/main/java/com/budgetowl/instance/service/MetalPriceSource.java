package com.budgetowl.instance.service;

import com.budgetowl.instance.domain.Metal;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Where spot prices come from (ADR-0049). One implementation today, so another provider can be
 * added without touching anything that reads a price.
 *
 * <p>An implementation sends <b>only the metal's symbol</b>: nothing about a holding, a household
 * or a user can reach it, because nothing but a {@link Metal} is passed in.
 */
public interface MetalPriceSource {

    /** The host requests go to, as the admin console names it beside the switch. */
    String host();

    /**
     * @throws Unavailable for any failure — unreachable, slow, refused, or an answer that is not a
     *     price. The caller keeps the last good price either way
     */
    Quote fetch(Metal metal) throws Unavailable;

    /**
     * A price as the provider stated it, per troy ounce in USD, not yet judged plausible.
     *
     * @param takenAt when the provider says it was true, or when it was received if it did not say
     */
    record Quote(Metal metal, BigDecimal pricePerOunce, Instant takenAt) {

        public Quote {
            Objects.requireNonNull(metal, "metal");
            Objects.requireNonNull(pricePerOunce, "pricePerOunce");
            Objects.requireNonNull(takenAt, "takenAt");
        }

        /** No price: a quote is logged by metal only. */
        @Override
        public String toString() {
            return "Quote[metal=" + metal + "]";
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
