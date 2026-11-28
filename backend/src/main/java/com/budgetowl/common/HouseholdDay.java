package com.budgetowl.common;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;

/**
 * The day a write records things on, in the household's own calendar (ADR-0043,
 * docs/features/weekly-check-in.md; docs/features/debt-plan.md, The split, rule 8;
 * docs/features/bills-and-income.md).
 *
 * <p>There is no household time zone and the server's clock is UTC, so on the morning of the 1st in
 * Sydney the server is still on the 31st. A bill marked paid then, dated by the server, lands in
 * the month before: for a debt's bill, a month already booked, so its payment is all principal and
 * the new month is never charged. So the client sends its own date — with a check-in's completion,
 * with a bill's one-tap mark-paid, and with an income change dated "today" — and that is the day a
 * bill is marked paid on, and the day a pay change or retirement takes effect.
 *
 * @param markedPaidOn the day a bill marked paid is dated, and its debt payment: the client's date
 *     when it sent one, else the server's (a client that does not send the field)
 * @param latest the latest date a payment may carry: the client's date, or, without one, the latest
 *     date anywhere on Earth, so a true date is never moved into the month before
 */
public final class HouseholdDay {

    /** The zone whose date is the latest on Earth. */
    private static final ZoneOffset LATEST_ZONE = ZoneOffset.ofHours(14);

    /** The zone whose date is the earliest on Earth. */
    private static final ZoneOffset EARLIEST_ZONE = ZoneOffset.ofHours(-12);

    private final LocalDate markedPaidOn;

    private final LocalDate latest;

    // Only of() makes one, so the earliest/latest check cannot be stepped around.
    private HouseholdDay(LocalDate markedPaidOn, LocalDate latest) {
        this.markedPaidOn = markedPaidOn;
        this.latest = latest;
    }

    public LocalDate markedPaidOn() {
        return markedPaidOn;
    }

    public LocalDate latest() {
        return latest;
    }

    /**
     * @param sent the client's own date, or null
     * @param serverToday the server's date, in UTC
     * @throws InvalidRequestException {@code 400 validation-failed} naming {@code today} for a date
     *     that is not today anywhere on Earth at {@code now}
     */
    public static HouseholdDay of(LocalDate sent, Instant now, LocalDate serverToday) {
        if (sent == null) {
            return new HouseholdDay(serverToday, latestToday(now));
        }
        if (sent.isBefore(earliestToday(now)) || sent.isAfter(latestToday(now))) {
            // Not a calendar anybody is living in now: a back- or forward-dated request.
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "today must be the date somewhere on Earth now",
                    Map.of("field", "today"));
        }
        return new HouseholdDay(sent, sent);
    }

    /** Today somewhere on Earth: the latest date any household can be living in at {@code now}. */
    public static LocalDate latestToday(Instant now) {
        return LocalDate.ofInstant(now, LATEST_ZONE);
    }

    /** The earliest date any household can be living in at {@code now}: today in UTC−12. */
    public static LocalDate earliestToday(Instant now) {
        return LocalDate.ofInstant(now, EARLIEST_ZONE);
    }

    /** {@code date}, or {@link #latest} when it is later: a debt payment is never future-dated. */
    public LocalDate noLaterThanToday(LocalDate date) {
        return date.isAfter(latest) ? latest : date;
    }
}
