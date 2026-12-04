package com.budgetowl.networth.service;

import com.budgetowl.debt.domain.PayoffPlanSnapshot;
import com.budgetowl.debt.persistence.PayoffPlanSnapshotRepository;
import com.budgetowl.networth.persistence.DebtPlanPointRepository;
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
import java.util.UUID;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Rebuilds one stale household's cached days, in one transaction: delete the range, insert the new
 * rows, and clear the mark unless a newer change moved it meanwhile
 * (docs/features/net-worth-history.md, ADR-0055).
 *
 * <p>It writes <b>two caches in one pass</b>: net worth's days, and since #73 the debt plan's total
 * per day and currency ({@code debt_plan_points}). Both read the same debts through the same
 * readers, so each debt's payments are walked once, oldest day first, however many things are asked
 * of each day. The two have their own start, so each is replaced from its own first day.
 *
 * <p><b>Read-only on financial data.</b> It writes only {@code net_worth_points}, its parts, {@code
 * net_worth_starts}, {@code debt_plan_points}, {@code debt_plan_starts} and {@code
 * net_worth_dirty}, only for the household it is given, and takes no input from any request. A
 * separate class from {@link NetWorthHistoryJob} so that the transaction is a real proxy call per
 * household, not a self-invocation.
 *
 * <p>Logs name a household id and a count.
 */
@Service
public class NetWorthHistoryRebuilder {

    private static final Logger log = LoggerFactory.getLogger(NetWorthHistoryRebuilder.class);

    private final NetWorthHistoryEngine engine;
    private final NetWorthPointRepository points;
    private final DebtPlanPointRepository planPoints;
    private final PayoffPlanSnapshotRepository snapshots;
    private final NetWorthDirtyRepository dirty;
    private final Clock clock;

    public NetWorthHistoryRebuilder(
            NetWorthHistoryEngine engine,
            NetWorthPointRepository points,
            DebtPlanPointRepository planPoints,
            PayoffPlanSnapshotRepository snapshots,
            NetWorthDirtyRepository dirty,
            Clock clock) {
        this.engine = engine;
        this.points = points;
        this.planPoints = planPoints;
        this.snapshots = snapshots;
        this.dirty = dirty;
        this.clock = clock;
    }

    /**
     * Rebuilds {@code [fromDay or the start, yesterday]}. Today is never cached: the endpoints
     * compute it live.
     *
     * <p>Days before the start are removed, because a change can move the start later; and when the
     * start has moved <em>earlier</em> than anything cached, the rebuild reaches back to it,
     * because the days between were never built.
     *
     * @param mark the dirty row as the job read it
     * @return how many net worth days were written
     */
    @Transactional
    public int rebuild(Dirty mark) {
        var household = mark.householdId();
        LocalDate yesterday = LocalDate.now(clock).minusDays(1);
        NetWorthHistoryEngine.Loaded loaded = engine.loadBoth(household);
        NetWorthSweep.Inputs inputs = loaded.netWorth();
        DebtPlanSweep.Inputs planInputs = loaded.plan();
        NetWorthSweep.Start start = NetWorthSweep.start(inputs);
        DebtPlanSweep.Start planStart =
                DebtPlanSweep.start(planInputs, planStartedOn(household).orElse(null));

        points.saveStart(
                household,
                start.day(),
                start.part() == null ? null : start.part().name(),
                start.itemId());
        planPoints.saveStart(
                household,
                planStart.day(),
                planStart.day() == null ? null : planStart.debtId() == null ? "PLAN" : "DEBT",
                planStart.debtId());

        LocalDate netWorthFrom;
        if (start.day() == null) {
            points.deleteAll(household);
            netWorthFrom = null;
        } else {
            points.deleteBefore(household, start.day());
            netWorthFrom = resumeFrom(mark, start.day(), points.earliestDay(household));
            points.deleteFrom(household, netWorthFrom);
        }
        LocalDate planFrom;
        if (planStart.day() == null) {
            planPoints.deleteAll(household);
            planFrom = null;
        } else {
            planPoints.deleteBefore(household, planStart.day());
            planFrom = resumeFrom(mark, planStart.day(), planPoints.earliestDay(household));
            planPoints.deleteFrom(household, planFrom);
        }

        int written = 0;
        if (netWorthFrom != null || planFrom != null) {
            LocalDate from =
                    netWorthFrom == null
                            ? planFrom
                            : planFrom == null || netWorthFrom.isBefore(planFrom)
                                    ? netWorthFrom
                                    : planFrom;
            Function<LocalDate, NetWorthSweep.Day> reader = NetWorthSweep.reader(inputs);
            // A year at a time: computed, written and let go, so a history back to 1900 is never
            // all in memory at once. Days are read oldest first, because the debts' cursors only
            // move forward.
            for (LocalDate chunk = from; !chunk.isAfter(yesterday); chunk = chunk.plusYears(1)) {
                LocalDate end = chunk.plusYears(1).minusDays(1);
                if (end.isAfter(yesterday)) {
                    end = yesterday;
                }
                List<NewPoint> rows = new ArrayList<>();
                List<DebtPlanPointRepository.NewPoint> planRows = new ArrayList<>();
                for (LocalDate day = chunk; !day.isAfter(end); day = day.plusDays(1)) {
                    if (netWorthFrom != null && !day.isBefore(netWorthFrom)) {
                        rows.add(row(reader.apply(day)));
                    }
                    if (planFrom != null && !day.isBefore(planFrom)) {
                        for (var total : DebtPlanSweep.on(planInputs, day).entrySet()) {
                            planRows.add(
                                    new DebtPlanPointRepository.NewPoint(
                                            day,
                                            total.getKey().getCurrencyCode(),
                                            total.getValue().amount()));
                        }
                    }
                }
                points.insertAll(household, rows);
                planPoints.insertAll(household, planRows);
                written += rows.size();
            }
        }
        dirty.clear(household, mark.markedAt());
        log.info("net worth history rebuilt householdId={} days={}", household, written);
        return written;
    }

    /**
     * The first day to write again: the dirty day, unless history now starts earlier than anything
     * cached (then all of it) or the dirty day is before the start (then the start).
     */
    private static LocalDate resumeFrom(Dirty mark, LocalDate start, Optional<LocalDate> cached) {
        boolean everything =
                mark.fromDay() == null || cached.isEmpty() || cached.get().isAfter(start);
        return everything || mark.fromDay().isBefore(start) ? start : mark.fromDay();
    }

    /**
     * The day, in the instance's zone, the household's plan was first saved: its first snapshot. A
     * snapshot a planned extra wrote is not the plan being saved (ADR-0057).
     */
    private Optional<LocalDate> planStartedOn(UUID household) {
        return snapshots
                .findFirstByHouseholdIdAndCauseOrderByTakenAtAscIdAsc(
                        household, PayoffPlanSnapshot.Cause.PLAN)
                .map(snapshot -> LocalDate.ofInstant(snapshot.takenAt(), clock.getZone()));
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
