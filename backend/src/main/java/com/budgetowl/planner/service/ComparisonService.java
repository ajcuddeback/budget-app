package com.budgetowl.planner.service;

import com.budgetowl.bill.service.BillView;
import com.budgetowl.bill.service.BillsForPeriod;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.MonthTerm;
import com.budgetowl.debt.service.PlanPayoffs;
import com.budgetowl.envelope.service.EnvelopePlan;
import com.budgetowl.goal.service.GoalPlan;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.income.service.IncomePlan;
import com.budgetowl.income.service.IncomeView;
import com.budgetowl.period.service.PeriodSummary;
import com.budgetowl.period.service.PeriodSummaryService;
import com.budgetowl.period.service.PlanInputs;
import com.budgetowl.planner.domain.TargetType;
import com.budgetowl.planner.service.Comparison.Figures;
import com.budgetowl.planner.service.Comparison.Line;
import com.budgetowl.planner.service.Comparison.Mark;
import com.budgetowl.planner.service.Comparison.Note;
import com.budgetowl.planner.service.Comparison.PlanLine;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * One month of the real plan beside the same month with a scenario's changes laid over it
 * (ADR-0061).
 *
 * <p>The plan is loaded <b>once</b>. The real column is the summary computed from it as it is; the
 * scenario column is the very same summary compute run on a copy the overlay changed. There is no
 * second arithmetic here: with no changes the two columns are one computation. It reads and never
 * writes, and in particular never calls {@code EnvelopeService.fill}, which the live summary
 * endpoint does.
 *
 * <p><b>Future months follow the real rule.</b> A debt the payoff plan clears before the month is
 * left out of it with its bill, on each side by that side's own plan (ADR-0081). The response says
 * so in a {@code note} when it happens, rather than computing a planner-only rule.
 */
@Service
public class ComparisonService {

    /** How far ahead a month may be chosen. */
    public static final int MAXIMUM_MONTHS_AHEAD = 24;

    /** How many months {@link #run} reads, from next month. */
    public static final int RUN_MONTHS = 12;

    private final MembershipService memberships;
    private final ScenarioReader reader;
    private final PeriodSummaryService summaries;
    private final ComparisonRateLimiter limiter;

    public ComparisonService(
            MembershipService memberships,
            ScenarioReader reader,
            PeriodSummaryService summaries,
            ComparisonRateLimiter limiter) {
        this.memberships = memberships;
        this.reader = reader;
        this.summaries = summaries;
        this.limiter = limiter;
    }

    /**
     * @param month the month to compare, or null for next month
     * @throws com.budgetowl.common.ForbiddenException if the caller is not a member. A {@code
     *     VIEWER} may read this
     * @throws com.budgetowl.common.RateLimitedException past 30 reads a minute
     * @throws InvalidRequestException {@code validation-failed} naming {@code month} when it is
     *     before this month or more than 24 months ahead
     */
    @Transactional(readOnly = true)
    public Comparison compare(UUID actorId, UUID scenarioId, YearMonth month) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        limiter.requireAllowed(actorId.toString());
        YearMonth current = reader.currentMonth();
        YearMonth chosen = month == null ? current.plusMonths(1) : month;
        if (chosen.isBefore(current) || chosen.isAfter(current.plusMonths(MAXIMUM_MONTHS_AHEAD))) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "the month is this month or up to 24 months ahead",
                    Map.of("field", "month"));
        }
        ScenarioReader.Loaded loaded = reader.load(membership, scenarioId, false);
        Sides sides = sides(actorId, membership, loaded, chosen);
        PlanInputs real = sides.real();
        PlanInputs scenario = sides.overlaid().inputs();
        PeriodSummary realSummary = sides.realSummary();
        PeriodSummary scenarioSummary = sides.scenarioSummary();

        Figures realFigures = figures(realSummary);
        Figures scenarioFigures = figures(scenarioSummary);

        List<ScenarioOverlay.Resolved> resolved = sides.overlaid().changes();
        List<ChangeView> changes = new ArrayList<>(resolved.size());
        for (ScenarioOverlay.Resolved each : resolved) {
            changes.add(
                    PlannerService.changeView(each.change(), each.status(), each.debtRemoved()));
        }
        return new Comparison(
                chosen,
                realSummary.left().currency(),
                realFigures,
                scenarioFigures,
                scenarioFigures.minus(realFigures),
                billLines(
                        summaries.bills(real, sides.realPayoffs()),
                        summaries.bills(scenario, sides.scenarioPayoffs()),
                        resolved),
                incomeLines(real, scenario, resolved),
                envelopeLines(real, scenario, resolved),
                goalLines(real, scenario, resolved, chosen),
                planLine(realSummary, scenarioSummary, resolved),
                changes,
                note(chosen, sides.realPayoffs(), sides.scenarioPayoffs()));
    }

    /**
     * The next {@value #RUN_MONTHS} months from next month, each month's figures on both sides
     * exactly as {@link #compare} gives them (#86). The scenario is read and the payoff plan
     * projected once; each month is loaded and computed as its own comparison would be, so a month
     * in the run never disagrees with that month on its own. It counts as one read against the
     * limit.
     *
     * @throws com.budgetowl.common.ForbiddenException if the caller is not a member. A {@code
     *     VIEWER} may read this
     * @throws com.budgetowl.common.RateLimitedException past 30 reads a minute
     */
    @Transactional(readOnly = true)
    public ComparisonRun run(UUID actorId, UUID scenarioId) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        limiter.requireAllowed(actorId.toString());
        ScenarioReader.Loaded loaded = reader.load(membership, scenarioId, false);
        YearMonth first = reader.currentMonth().plusMonths(1);
        Sides opening = sides(actorId, membership, loaded, first);
        List<ComparisonRun.Month> months = new ArrayList<>(RUN_MONTHS);
        months.add(runMonth(first, opening));
        for (int i = 1; i < RUN_MONTHS; i++) {
            YearMonth month = first.plusMonths(i);
            PlanInputs real = reader.real(actorId, month);
            // The projection reads the debts and the plan, never the month, so the opening
            // month's projections serve every month of the run.
            Sides sides =
                    sides(
                            real,
                            reader.overlay(actorId, membership, real, loaded.changes()),
                            opening.realPayoffs(),
                            opening.scenarioPayoffs());
            months.add(runMonth(month, sides));
        }
        return new ComparisonRun(
                opening.realSummary().left().currency(),
                months,
                opening.realPayoffs().debtFreeMonth(),
                opening.scenarioPayoffs().debtFreeMonth());
    }

    /** One month's plan on both sides, each with its payoffs and its summary. */
    private record Sides(
            PlanInputs real,
            ScenarioOverlay.Result overlaid,
            PlanPayoffs realPayoffs,
            PlanPayoffs scenarioPayoffs,
            PeriodSummary realSummary,
            PeriodSummary scenarioSummary) {}

    private Sides sides(
            UUID actorId,
            HouseholdMember membership,
            ScenarioReader.Loaded loaded,
            YearMonth month) {
        PlanInputs real = reader.real(actorId, month);
        ScenarioOverlay.Result overlaid =
                reader.overlay(actorId, membership, real, loaded.changes());
        // Always computed, even with no changes: the identity of an unedited scenario is a fact
        // about the compute, and a shortcut here would make a test of it vacuous.
        return sides(real, overlaid, summaries.payoffs(real), summaries.payoffs(overlaid.inputs()));
    }

    private Sides sides(
            PlanInputs real,
            ScenarioOverlay.Result overlaid,
            PlanPayoffs realPayoffs,
            PlanPayoffs scenarioPayoffs) {
        return new Sides(
                real,
                overlaid,
                realPayoffs,
                scenarioPayoffs,
                summaries.summarise(real, realPayoffs),
                summaries.summarise(overlaid.inputs(), scenarioPayoffs));
    }

    private static ComparisonRun.Month runMonth(YearMonth month, Sides sides) {
        Figures real = figures(sides.realSummary());
        Figures scenario = figures(sides.scenarioSummary());
        return new ComparisonRun.Month(month, real, scenario, scenario.minus(real));
    }

    private static Figures figures(PeriodSummary summary) {
        return new Figures(
                summary.income(),
                summary.billsExcludingDebts(),
                summary.envelopesAllocated(),
                summary.debtPayments(),
                summary.goalsSetAside(),
                summary.committed(),
                summary.left(),
                summary.overPlan(),
                summary.notInPlan());
    }

    /**
     * A debt paid off before the month is left out of it, with its bill (ADR-0081). Said once, when
     * it happens on either side, so a bill that reads zero says why.
     */
    private static Note note(YearMonth month, PlanPayoffs real, PlanPayoffs scenario) {
        if (!real.anyClearedBefore(month) && !scenario.anyClearedBefore(month)) {
            return null;
        }
        return new Note(
                "paid-off-debts-left-out",
                "A debt your plan pays off before this month is left out of it, with its bill.");
    }

    // -------------------------------------------------------------------------------- the lines

    private record Item(String name, Money amount) {}

    private List<Line> billLines(
            BillsForPeriod real, BillsForPeriod scenario, List<ScenarioOverlay.Resolved> resolved) {
        return lines(TargetType.BILL, billItems(real), billItems(scenario), resolved);
    }

    private static Map<UUID, Item> billItems(BillsForPeriod due) {
        Map<UUID, Item> items = new LinkedHashMap<>();
        for (BillView bill : due.bills()) {
            items.put(bill.id(), new Item(bill.name(), BillsForPeriod.monthAmount(bill)));
        }
        return items;
    }

    private List<Line> incomeLines(
            PlanInputs real, PlanInputs scenario, List<ScenarioOverlay.Resolved> resolved) {
        return lines(TargetType.INCOME, incomeItems(real), incomeItems(scenario), resolved);
    }

    private static Map<UUID, Item> incomeItems(PlanInputs inputs) {
        Map<UUID, Item> items = new LinkedHashMap<>();
        for (IncomeView source : IncomePlan.forPeriod(inputs.income(), false).sources()) {
            items.put(source.id(), new Item(source.name(), source.expectedForPeriod()));
        }
        return items;
    }

    private List<Line> envelopeLines(
            PlanInputs real, PlanInputs scenario, List<ScenarioOverlay.Resolved> resolved) {
        return lines(TargetType.ENVELOPE, envelopeItems(real), envelopeItems(scenario), resolved);
    }

    private static Map<UUID, Item> envelopeItems(PlanInputs inputs) {
        Map<UUID, Item> items = new LinkedHashMap<>();
        for (MonthTerm.Item item : EnvelopePlan.term(inputs.envelopes()).items()) {
            items.put(item.id(), new Item(item.name(), item.amount()));
        }
        return items;
    }

    /**
     * Real's items in real's order, then the ones only the scenario has, each with the mark of the
     * change that made it so; then a stale line for every change whose target or payload is gone.
     */
    private static List<Line> lines(
            TargetType type,
            Map<UUID, Item> real,
            Map<UUID, Item> scenario,
            List<ScenarioOverlay.Resolved> resolved) {
        Map<UUID, Mark> marks = new LinkedHashMap<>();
        Set<UUID> moved = new HashSet<>();
        Map<UUID, ChangeView.DebtRemoved> debts = new LinkedHashMap<>();
        List<Line> stale = new ArrayList<>();
        for (ScenarioOverlay.Resolved each : resolved) {
            if (each.change().targetType() != type) {
                continue;
            }
            if (each.applied()) {
                marks.put(each.change().targetId(), mark(each.mark()));
                if (each.status() != ChangeStatus.APPLIES) {
                    moved.add(each.change().targetId());
                }
                if (each.debtRemoved() != null) {
                    debts.put(
                            each.change().targetId(),
                            new ChangeView.DebtRemoved(
                                    each.debtRemoved().id(), each.debtRemoved().name()));
                }
            } else {
                stale.add(
                        new Line(
                                each.change().targetId(),
                                each.change().targetName(),
                                null,
                                null,
                                Mark.STALE,
                                null,
                                null,
                                true));
            }
        }
        Map<UUID, String> ids = new LinkedHashMap<>();
        real.forEach((id, item) -> ids.put(id, item.name()));
        scenario.forEach((id, item) -> ids.putIfAbsent(id, item.name()));
        List<Line> lines = new ArrayList<>(ids.size() + stale.size());
        for (UUID id : ids.keySet()) {
            Item before = real.get(id);
            Item after = scenario.get(id);
            lines.add(
                    new Line(
                            id,
                            after != null ? after.name() : before.name(),
                            before == null ? null : before.amount(),
                            after == null ? null : after.amount(),
                            marks.get(id),
                            debts.get(id),
                            null,
                            moved.contains(id)));
        }
        lines.addAll(stale);
        return lines;
    }

    /**
     * Each goal's set-aside for the month on each side, the goal domain's own {@code
     * monthContribution} (so a goal that began the month reached shows zero on both). A goal whose
     * scenario plan is zero from a month on, at or before this one, says it is paused from then.
     */
    private List<Line> goalLines(
            PlanInputs real,
            PlanInputs scenario,
            List<ScenarioOverlay.Resolved> resolved,
            YearMonth month) {
        List<Line> lines = lines(TargetType.GOAL, goalItems(real), goalItems(scenario), resolved);
        Map<UUID, YearMonth> paused = new LinkedHashMap<>();
        for (ScenarioOverlay.Resolved each : resolved) {
            if (each.change().targetType() == TargetType.GOAL
                    && each.applied()
                    && each.payload().orElse(null) instanceof ChangePayloads.GoalEdit edit
                    && new java.math.BigDecimal(edit.monthlyAmount()).signum() == 0
                    && !edit.fromPeriod().isAfter(month)) {
                paused.put(each.change().targetId(), edit.fromPeriod());
            }
        }
        if (paused.isEmpty()) {
            return lines;
        }
        List<Line> marked = new ArrayList<>(lines.size());
        for (Line line : lines) {
            YearMonth from = paused.get(line.id());
            marked.add(
                    from == null
                            ? line
                            : new Line(
                                    line.id(),
                                    line.name(),
                                    line.real(),
                                    line.scenario(),
                                    line.mark(),
                                    line.debtRemoved(),
                                    from,
                                    line.needsLook()));
        }
        return marked;
    }

    private static Map<UUID, Item> goalItems(PlanInputs inputs) {
        Map<UUID, Item> items = new LinkedHashMap<>();
        for (GoalPlan.Share share : GoalPlan.shares(inputs.goals(), inputs.period())) {
            items.put(share.id(), new Item(share.name(), share.amount()));
        }
        return items;
    }

    private static PlanLine planLine(
            PeriodSummary real, PeriodSummary scenario, List<ScenarioOverlay.Resolved> resolved) {
        Mark mark = null;
        boolean needsLook = false;
        for (ScenarioOverlay.Resolved each : resolved) {
            if (each.change().targetType() == TargetType.DEBT_PLAN) {
                mark = each.applied() ? mark(each.mark()) : Mark.STALE;
                needsLook = each.status() != ChangeStatus.APPLIES;
            }
        }
        return new PlanLine(extraOf(real), extraOf(scenario), mark, needsLook);
    }

    private static Money extraOf(PeriodSummary summary) {
        return summary.debtPlanExtra() == null
                ? Money.zero(summary.left().currency())
                : summary.debtPlanExtra();
    }

    private static Mark mark(ScenarioOverlay.Mark mark) {
        return Mark.valueOf(mark.name());
    }
}
