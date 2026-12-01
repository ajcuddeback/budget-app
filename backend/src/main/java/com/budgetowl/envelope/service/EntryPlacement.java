package com.budgetowl.envelope.service;

import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.envelope.domain.Envelope;
import com.budgetowl.envelope.domain.EnvelopeEntry;
import com.budgetowl.envelope.persistence.EnvelopeRepository;
import com.budgetowl.envelope.persistence.EnvelopeSeriesRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Which envelope an entry sits in, and the months a repeat has been copied into.
 *
 * <p>An entry whose purchase moves into another month follows it: it goes to that month's copy of
 * the same envelope, or the whole change is refused. It never lands in an envelope that merely
 * happens to exist that month. Everything here joins the caller's database transaction and reads
 * only the entry's own household.
 */
@Component
public class EntryPlacement {

    private static final Logger log = LoggerFactory.getLogger(EntryPlacement.class);

    private final EnvelopeRepository envelopes;
    private final EnvelopeSeriesRepository series;
    private final Clock clock;

    public EntryPlacement(
            EnvelopeRepository envelopes, EnvelopeSeriesRepository series, Clock clock) {
        this.envelopes = envelopes;
        this.series = series;
        this.clock = clock;
    }

    /**
     * Copies every repeating envelope into {@code period} and the months before it that it has not
     * reached yet (ADR-0051). Nothing beyond {@link EnvelopeService#FILL_LEAD_MONTHS} ahead is
     * written, so no read of a far month writes anything.
     */
    public void fill(UUID householdId, YearMonth period) {
        if (period.isAfter(YearMonth.now(clock).plusMonths(EnvelopeService.FILL_LEAD_MONTHS))) {
            return;
        }
        LocalDate through = period.atDay(1);
        List<UUID> due = series.lockToFill(householdId, through);
        if (due.isEmpty()) {
            return;
        }
        int copied = series.fill(householdId, due, through);
        series.filledTo(householdId, due, through);
        log.info(
                "envelope repeats filled householdId={} repeats={} copies={} through={}",
                householdId,
                due.size(),
                copied,
                period);
    }

    /**
     * The purchase an entry follows was dated {@code oldDate} and is now dated {@code newDate}.
     *
     * <ul>
     *   <li>An entry dated otherwise than {@code oldDate} carries a date its owner chose, and is
     *       left alone.
     *   <li>In the same month, the entry takes the new date.
     *   <li>In another month, the entry moves to the same envelope in the new month (the same
     *       repeat, else the unarchived envelope of the same name and category) and takes the new
     *       date, but only when its envelope is the old month's. One filed in a neighbouring month
     *       on purpose (ADR-0031) keeps its envelope and its date.
     * </ul>
     *
     * @throws ConflictException {@code envelope-missing-in-month} when the new month has no such
     *     envelope; nothing has been changed by then
     */
    public void followDate(EnvelopeEntry entry, LocalDate oldDate, LocalDate newDate) {
        if (!entry.date().equals(oldDate)) {
            return;
        }
        YearMonth month = YearMonth.from(newDate);
        if (!month.equals(YearMonth.from(oldDate))) {
            Envelope current =
                    envelopes
                            .findByIdAndHouseholdId(entry.envelopeId(), entry.householdId())
                            .orElseThrow(
                                    () -> new IllegalStateException("an entry has no envelope"));
            if (!current.period().equals(YearMonth.from(oldDate))) {
                return;
            }
            move(entry, current, month);
        }
        entry.on(newDate);
    }

    private void move(EnvelopeEntry entry, Envelope current, YearMonth month) {
        UUID householdId = entry.householdId();
        fill(householdId, month);
        List<Envelope> inMonth = envelopes.findAllForPeriod(householdId, month.atDay(1));
        Envelope target =
                inMonth.stream()
                        .filter(candidate -> !candidate.isArchived())
                        .filter(
                                candidate ->
                                        current.seriesId().isPresent()
                                                && candidate.seriesId().equals(current.seriesId()))
                        .findFirst()
                        .or(
                                () ->
                                        inMonth.stream()
                                                .filter(candidate -> !candidate.isArchived())
                                                .filter(candidate -> sameKind(current, candidate))
                                                .findFirst())
                        .orElseThrow(
                                () ->
                                        new ConflictException(
                                                ErrorCode.ENVELOPE_MISSING_IN_MONTH,
                                                "the envelope has no copy in the month the purchase moved to",
                                                orderedParams(current, month)));
        entry.moveTo(target);
    }

    private static boolean sameKind(Envelope current, Envelope candidate) {
        return candidate.name().strip().equalsIgnoreCase(current.name().strip())
                && candidate.categoryId().equals(current.categoryId());
    }

    /** In a fixed order, so the problem body reads the same on every run. */
    private static Map<String, Object> orderedParams(Envelope envelope, YearMonth month) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("envelope", envelope.name());
        params.put("period", month.toString());
        return params;
    }
}
