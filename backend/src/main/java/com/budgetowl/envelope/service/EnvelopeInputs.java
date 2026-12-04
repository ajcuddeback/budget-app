package com.budgetowl.envelope.service;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.Currency;
import java.util.List;
import java.util.UUID;

/**
 * Everything a month's envelope term reads, loaded once (ADR-0061).
 *
 * @param month the month's envelopes, archived ones included
 * @param unfilled repeats the month would carry that have not been copied in yet, read without
 *     writing
 * @param startingLater repeats that begin after the month
 * @param latestEarlier the envelopes of the latest earlier month that has any
 */
public record EnvelopeInputs(
        Currency currency,
        YearMonth period,
        List<EnvelopeRow> month,
        List<SeriesRow> unfilled,
        List<SeriesRow> startingLater,
        List<EnvelopeRow> latestEarlier) {

    /** One envelope of one month, as a value. */
    public record EnvelopeRow(UUID id, String name, BigDecimal amount, boolean archived) {}

    /** One repeating envelope, as a value. */
    public record SeriesRow(UUID id, String name, BigDecimal amount, YearMonth firstPeriod) {}

    /** The same inputs with another month and other repeats: what an overlay builds. */
    public EnvelopeInputs with(List<EnvelopeRow> otherMonth, List<SeriesRow> otherUnfilled) {
        return new EnvelopeInputs(
                currency,
                period,
                List.copyOf(otherMonth),
                List.copyOf(otherUnfilled),
                startingLater,
                latestEarlier);
    }

    @Override
    public String toString() {
        return "EnvelopeInputs[month=" + month.size() + "]";
    }
}
