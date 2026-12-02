package com.budgetowl.networth.service;

import com.budgetowl.networth.persistence.NetWorthDirtyRepository;
import com.budgetowl.networth.persistence.NetWorthDirtyRepository.Dirty;
import com.budgetowl.networth.persistence.NetWorthPointRepository;
import com.budgetowl.networth.persistence.NetWorthPointRepository.NewPoint;
import com.budgetowl.networth.persistence.NetWorthPointRepository.PartRow;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Rebuilds one stale household's cached days, in one transaction: delete the range, insert the new
 * rows, and clear the mark unless a newer change moved it meanwhile
 * (docs/features/net-worth-history.md, ADR-0055).
 *
 * <p><b>Read-only on financial data.</b> It writes only {@code net_worth_points}, its parts and
 * {@code net_worth_dirty}, only for the household it is given, and takes no input from any request.
 * A separate class from {@link NetWorthHistoryJob} so that the transaction is a real proxy call per
 * household, not a self-invocation.
 *
 * <p>Logs name a household id and a count.
 */
@Service
public class NetWorthHistoryRebuilder {

    private static final Logger log = LoggerFactory.getLogger(NetWorthHistoryRebuilder.class);

    private final NetWorthHistoryEngine engine;
    private final NetWorthPointRepository points;
    private final NetWorthDirtyRepository dirty;
    private final Clock clock;

    public NetWorthHistoryRebuilder(
            NetWorthHistoryEngine engine,
            NetWorthPointRepository points,
            NetWorthDirtyRepository dirty,
            Clock clock) {
        this.engine = engine;
        this.points = points;
        this.dirty = dirty;
        this.clock = clock;
    }

    /**
     * Rebuilds {@code [fromDay or the start, yesterday]}. Today is never cached: the endpoint
     * computes it live.
     *
     * <p>Days before the start are removed, because a change can move the start later; and when the
     * start has moved <em>earlier</em> than anything cached, the rebuild reaches back to it,
     * because the days between were never built.
     *
     * @param mark the dirty row as the job read it
     * @return how many days were written
     */
    @Transactional
    public int rebuild(Dirty mark) {
        var household = mark.householdId();
        LocalDate yesterday = LocalDate.now(clock).minusDays(1);
        NetWorthSweep.Inputs inputs = engine.load(household);
        NetWorthSweep.Start start = NetWorthSweep.start(inputs);

        int written = 0;
        points.saveStart(
                household,
                start.day(),
                start.part() == null ? null : start.part().name(),
                start.itemId());
        if (start.day() == null) {
            points.deleteAll(household);
        } else {
            points.deleteBefore(household, start.day());
            Optional<LocalDate> cached = points.earliestDay(household);
            boolean everything =
                    mark.fromDay() == null || cached.isEmpty() || cached.get().isAfter(start.day());
            LocalDate from =
                    everything || mark.fromDay().isBefore(start.day())
                            ? start.day()
                            : mark.fromDay();
            points.deleteFrom(household, from);
            // A year at a time: computed, written and let go, so a history back to 1900 is never
            // all in memory at once.
            for (LocalDate chunk = from; !chunk.isAfter(yesterday); chunk = chunk.plusYears(1)) {
                LocalDate end = chunk.plusYears(1).minusDays(1);
                if (end.isAfter(yesterday)) {
                    end = yesterday;
                }
                List<NewPoint> rows = new ArrayList<>();
                for (NetWorthSweep.Day day : NetWorthSweep.sweep(inputs, chunk, end)) {
                    rows.add(row(day));
                }
                points.insertAll(household, rows);
                written += rows.size();
            }
        }
        dirty.clear(household, mark.markedAt());
        log.info("net worth history rebuilt householdId={} days={}", household, written);
        return written;
    }

    private static NewPoint row(NetWorthSweep.Day day) {
        var counted = day.counted();
        List<PartRow> parts = new ArrayList<>();
        for (NetWorthSweep.PartAmount part : day.parts()) {
            parts.add(new PartRow(part.part().name(), part.type(), part.amount().amount()));
        }
        return new NewPoint(
                day.day(),
                counted.netWorth().amount(),
                counted.assets().amount(),
                counted.accounts().amount(),
                counted.debts().amount(),
                parts);
    }
}
