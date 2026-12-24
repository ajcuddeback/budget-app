package com.budgetowl.instance.service;

/**
 * Where the house price index comes from (ADR-0072). One implementation, FHFA's master file.
 *
 * <p><b>A download carries nothing in.</b> The method takes no argument: no household, home, area
 * or value can reach the request, which is the same {@code GET} of the same public file from every
 * instance.
 */
public interface HousePriceIndexSource {

    /** The host the file comes from, as the admin console names it beside the switch. */
    String host();

    /**
     * Downloads and reads the whole file.
     *
     * @throws Unavailable for any failure: unreachable, slow, too large, not a {@code 200}, or a
     *     file {@link HousePriceIndexFile} refuses. The caller keeps the stored index either way
     */
    HousePriceIndexFile.Contents download() throws Unavailable;

    /** A download that produced nothing usable. The reason is a fixed word, never file text. */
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
