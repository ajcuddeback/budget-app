package com.budgetowl.networth.service;

import com.budgetowl.common.Money;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.domain.PayoffPlanSnapshot;
import com.budgetowl.debt.persistence.DebtRepository;
import com.budgetowl.debt.persistence.PayoffPlanSnapshotRepository;
import com.budgetowl.debt.service.PayoffPlanService;
import com.budgetowl.debt.service.PlanView;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.networth.persistence.DebtPlanPointRepository;
import com.budgetowl.networth.persistence.DebtPlanPointRepository.StoredPoint;
import com.budgetowl.networth.persistence.DebtPlanPointRepository.StoredStart;
import com.budgetowl.networth.service.DebtPlanHistoryView.Kind;
import com.budgetowl.networth.service.DebtPlanHistoryView.Milestone;
import com.budgetowl.networth.service.DebtPlanHistoryView.MonthPaid;
import com.budgetowl.networth.service.DebtPlanHistoryView.Part;
import com.budgetowl.networth.service.DebtPlanHistoryView.Point;
import com.budgetowl.networth.service.DebtPlanHistoryView.StartsWith;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The debt plan over time (docs/features/debt-plan.md, "Actual progress and the Today line", #73):
 * the cached days from {@code debt_plan_points}, and today computed live by {@link
 * PayoffPlanService}, so the line always ends where the plan's headline says it does.
 *
 * <p>Read-only. The household is resolved from the caller's verified membership and never from the
 * request, every query below is scoped to it, and a {@code VIEWER} may read. Nothing here logs a
 * name or an amount.
 */
@Service
public class DebtPlanHistoryService {

    private final MembershipService memberships;
    private final PayoffPlanService plans;
    private final DebtPlanPointRepository points;
    private final PayoffPlanSnapshotRepository snapshots;
    private final DebtRepository debts;
    private final Clock clock;

    public DebtPlanHistoryService(
            MembershipService memberships,
            PayoffPlanService plans,
            DebtPlanPointRepository points,
            PayoffPlanSnapshotRepository snapshots,
            DebtRepository debts,
            Clock clock) {
        this.memberships = memberships;
        this.plans = plans;
        this.points = points;
        this.snapshots = snapshots;
        this.debts = debts;
        this.clock = clock;
    }

    /**
     * @param range {@code 1y} or {@code all}
     * @throws com.budgetowl.common.InvalidRequestException {@code validation-failed} for any other
     */
    @Transactional(readOnly = true)
    public DebtPlanHistoryView history(UUID actorId, String range) {
        PlanHistoryRange wanted = PlanHistoryRange.parse(range);
        Household household = memberships.requireMembership(actorId).household();
        UUID householdId = household.id();
        String currency = household.baseCurrency().getCurrencyCode();
        ZoneId zone = clock.getZone();
        LocalDate today = LocalDate.now(clock);
        LocalDate yesterday = today.minusDays(1);
        LocalDate lastYear = today.minusYears(1);

        StoredStart start = points.findStart(householdId).orElse(null);
        LocalDate startsOn = start == null ? null : start.startsOn();
        if (startsOn == null) {
            // No plan yet (or a debt nothing is known about): there is no history, and no Actual
            // line to end at today.
            return new DebtPlanHistoryView(currency, null, null, List.of(), List.of(), List.of());
        }

        // Where the line is drawn from: the whole history, or the last year.
        LocalDate shownFrom =
                wanted == PlanHistoryRange.ALL || startsOn.isAfter(lastYear) ? startsOn : lastYear;

        List<Point> found = new ArrayList<>();
        if (!startsOn.isAfter(yesterday)) {
            if (wanted == PlanHistoryRange.ALL && startsOn.isBefore(lastYear)) {
                // Month ends before the last year, which is daily.
                for (StoredPoint point :
                        points.findMonthEnds(
                                householdId, currency, startsOn, startsOn, lastYear.minusDays(1))) {
                    found.add(new Point(point.day(), point.balance()));
                }
            }
            LocalDate dailyFrom = startsOn.isAfter(lastYear) ? startsOn : lastYear;
            for (StoredPoint point :
                    points.findBetween(householdId, currency, dailyFrom, yesterday)) {
                found.add(new Point(point.day(), point.balance()));
            }
        }
        found.add(new Point(today, liveTotal(actorId, household)));

        return new DebtPlanHistoryView(
                currency,
                startsOn,
                startsWith(householdId, start),
                found,
                milestones(householdId, currency, startsOn, shownFrom, zone),
                paidByMonth(householdId, currency, shownFrom, today));
    }

    /**
     * What the plan's headline shows now, in the base currency: the same figure {@code GET
     * /api/debt-plan} reports, and 0 when the plan ranks no debt in it.
     */
    private BigDecimal liveTotal(UUID actorId, Household household) {
        String code = household.baseCurrency().getCurrencyCode();
        PlanView view = plans.plan(actorId);
        for (PlanView.CurrencyGroup group : view.groups()) {
            if (group.currency().equals(code)) {
                return group.owed().amount();
            }
        }
        return Money.zero(household.baseCurrency()).amount();
    }

    /**
     * What sets the start, named as it is now: the debt is looked up in the household, never by an
     * id alone, and is null when it is gone since the last rebuild.
     */
    private StartsWith startsWith(UUID householdId, StoredStart start) {
        if (start.part() == null) {
            return null;
        }
        if ("PLAN".equals(start.part())) {
            return new StartsWith(Part.PLAN, null);
        }
        return debts.findByIdAndHouseholdId(start.itemId(), householdId)
                .map(debt -> new StartsWith(Part.DEBT, debt.name()))
                .orElse(null);
    }

    /**
     * Each unarchived base-currency debt's payoff day, and each time the plan was changed.
     *
     * <p><b>What a snapshot can say.</b> It stores the strategy and the monthly <em>total</em>, not
     * the extra, and not the custom order. A change is therefore reported when the strategy or the
     * total differs from the snapshot before it, and when the strategy is {@code CUSTOM} with
     * neither moved: a snapshot is written only when something changed, so the only thing left is
     * the order. A snapshot that changed only the order of a plan that is not custom shows nothing
     * on the timeline and is left out. The first snapshot is the plan's start, not a change.
     */
    private List<Milestone> milestones(
            UUID householdId, String currency, LocalDate startsOn, LocalDate from, ZoneId zone) {
        List<Milestone> found = new ArrayList<>();
        for (Debt debt : debts.findAllForHousehold(householdId, false)) {
            if (!debt.currency().getCurrencyCode().equals(currency) || debt.paidOffAt().isEmpty()) {
                continue;
            }
            LocalDate day = LocalDate.ofInstant(debt.paidOffAt().get(), zone);
            if (!day.isBefore(startsOn) && !day.isBefore(from)) {
                found.add(new Milestone(day, Kind.PAID_OFF, debt.name(), null, null, null, null));
            }
        }
        PayoffPlanSnapshot previous = null;
        for (PayoffPlanSnapshot snapshot :
                // Plan snapshots only: a planned extra writes one too (ADR-0057), and changes
                // neither the strategy nor the total, so it is not a moment worth marking. Left
                // out of the comparison, so the next real change is compared with the last real
                // one.
                snapshots.findByHouseholdIdAndCurrencyAndCauseOrderByTakenAtAscIdAsc(
                        householdId, currency, PayoffPlanSnapshot.Cause.PLAN)) {
            if (previous != null) {
                boolean strategyMoved = !previous.strategy().equals(snapshot.strategy());
                boolean amountMoved =
                        previous.monthlyAmount().compareTo(snapshot.monthlyAmount()) != 0;
                LocalDate day = LocalDate.ofInstant(snapshot.takenAt(), zone);
                if ((strategyMoved || amountMoved || "CUSTOM".equals(snapshot.strategy()))
                        && !day.isBefore(startsOn)
                        && !day.isBefore(from)) {
                    found.add(
                            new Milestone(
                                    day,
                                    Kind.PLAN_CHANGED,
                                    null,
                                    snapshot.strategy(),
                                    snapshot.monthlyAmount(),
                                    previous.strategy(),
                                    previous.monthlyAmount()));
                }
            }
            previous = snapshot;
        }
        found.sort(
                Comparator.comparing(Milestone::day)
                        .thenComparing(Milestone::kind)
                        .thenComparing(
                                milestone ->
                                        milestone.debtName() == null ? "" : milestone.debtName()));
        return found;
    }

    /**
     * What was paid toward the plan's debts in each month that has passed, from the month the line
     * is drawn from; months with no payment read 0. The month in progress is not a passed month.
     */
    private List<MonthPaid> paidByMonth(
            UUID householdId, String currency, LocalDate from, LocalDate today) {
        YearMonth first = YearMonth.from(from);
        YearMonth last = YearMonth.from(today).minusMonths(1);
        if (first.isAfter(last)) {
            return List.of();
        }
        Map<YearMonth, BigDecimal> paid = new HashMap<>();
        for (DebtPlanPointRepository.MonthPaid row :
                points.paidByMonth(householdId, currency, first.atDay(1), last.atEndOfMonth())) {
            paid.put(row.month(), row.paid());
        }
        Map<YearMonth, BigDecimal> planned = new HashMap<>();
        for (DebtPlanPointRepository.MonthPaid row :
                points.plannedExtraByMonth(
                        householdId, currency, first.atDay(1), last.atEndOfMonth())) {
            planned.put(row.month(), row.paid());
        }
        List<MonthPaid> months = new ArrayList<>();
        for (YearMonth month = first; !month.isAfter(last); month = month.plusMonths(1)) {
            months.add(
                    new MonthPaid(
                            month,
                            paid.getOrDefault(month, new BigDecimal("0.0000")),
                            planned.get(month)));
        }
        return months;
    }
}
