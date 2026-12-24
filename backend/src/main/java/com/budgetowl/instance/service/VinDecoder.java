package com.budgetowl.instance.service;

/**
 * Where a VIN is decoded into a year, make, model and trim (#151, ADR-0073). One implementation
 * today, NHTSA's vPIC, so another can be added without touching the caller.
 *
 * <p>An implementation sends <b>only the VIN</b>: nothing about the vehicle's value, its owner, the
 * household or the user can reach it, because nothing else is passed in.
 */
public interface VinDecoder {

    /** The host requests go to, as the admin console names it beside the switch. */
    String host();

    /**
     * @param vin 17 characters, already checked against {@code Asset.VIN}
     * @throws Unavailable for any failure: unreachable, slow, refused or unreadable
     */
    Decoded decode(String vin) throws Unavailable;

    /**
     * What the decoder said, cleaned. Any part may be null; {@link #isEmpty} when it knew nothing.
     */
    record Decoded(Integer modelYear, String make, String model, String trim) {

        public boolean isEmpty() {
            return modelYear == null && make == null && model == null && trim == null;
        }

        /** Says what a car is: not logged. */
        @Override
        public String toString() {
            return "Decoded[redacted]";
        }
    }

    /** A decode that produced nothing usable. The reason is a fixed word, never response text. */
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
