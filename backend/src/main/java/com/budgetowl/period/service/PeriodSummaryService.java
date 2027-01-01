package com.budgetowl.period.service;

import com.budgetowl.bill.domain.OccurrenceStatus;
import com.budgetowl.bill.service.BillInputs;
import com.budgetowl.bill.service.BillPlan;
import com.budgetowl.bill.service.BillService;
import com.budgetowl.bill.service.BillView;
import com.budgetowl.bill.service.BillsForPeriod;
import com.budgetowl.bill.service.OccurrenceView;
import com.budgetowl.common.Money;
import com.budgetowl.common.MonthTerm;
import com.budgetowl.debt.service.DebtFacts;
import com.budgetowl.debt.service.DebtFigures;
import com.budgetowl.debt.service.DebtService;
import com.budgetowl.debt.service.PlanPayoffs;
import com.budgetowl.debt.service.PlannedExtraView;
import com.budgetowl.envelope.service.EnvelopeInputs;
import com.budgetowl.envelope.service.EnvelopePlan;
import com.budgetowl.envelope.service.EnvelopeService;
import com.budgetowl.envelope.service.OverPlan;
import com.budgetowl.goal.service.GoalPlan;
import com.budgetowl.goal.service.GoalService;
import com.budgetowl.goal.service.GoalViews.SetAside;
import com.budgetowl.income.service.IncomeForPeriod;
import com.budgetowl.income.service.IncomePlan;
import com.budgetowl.income.service.IncomeService;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Currency;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The one figure the Bills &amp; Income page exists for.
 *
 * <p>Composed from the four services that own the terms rather than querying their tables, so there
 * is exactly one definition of "the month's bills", one of "this month's income" and one of "what
 * the household owes" — and the headline cannot drift from the blocks printed underneath it, which
 * is the defect this shape exists to prevent.
 *
 * <p><b>Slice 10 added the fourth term.</b> {@code left} now also loses the debt minimums that are
 * not already a bill row, so a minimum that is both is counted once (the owner's decision, in
 * {@code docs/features/debt-plan.md}). The term is shown beside the other three so the subtraction
 * is visible rather than mysterious.
 *
 * <p><b>Slice 11 added the fifth term</b>: what the month's goals set aside ({@code
 * docs/features/goals.md}, decision 2). It is one object, read once, and the same object is both
 * the figure reported and the figure subtracted — so the term on the page and the term taken off
 * {@code left} cannot be two readings of two definitions, which is the defect slice 10 shipped and
 * fixed ({@code docs/memory/gotchas.md}, "a figure composed from two services").
 *
 * <p><b>ADR-0064 added the sixth and seventh terms</b>: what envelopes were spent past ({@code
 * overPlan}) and the month's spending that nothing in the plan owns ({@code notInPlan}). The second
 * is {@link UnplannedSpending}, the one definition the weekly check-in shares. Its ledger rows are
 * loaded in {@link #load}, so {@link #summarise(PlanInputs)} stays a pure compute.
 *
 * <p>Read-only throughout, and scoping is each service's own: this one holds no household id and
 * runs no query.
 */
@Service
public class PeriodSummaryService {

    private final IncomeService income;
    private final BillService bills;
    private final EnvelopeService envelopes;
    private final DebtService debts;
    private final GoalService goals;
    private final UnplannedSpendingService unplanned;

    public PeriodSummaryService(
            IncomeService income,
            BillService bills,
            EnvelopeService envelopes,
            DebtService debts,
            GoalService goals,
            UnplannedSpendingService unplanned) {
        this.income = income;
        this.bills = bills;
        this.envelopes = envelopes;
        this.debts = debts;
        this.goals = goals;
        this.unplanned = unplanned;
    }

    /**
     * The bills whose amounts {@code due.total()} actually carries, this month.
     *
     * <p><b>Read off the same object the bills term is summed from</b>, which is the whole point:
     * the counted-once rule and the bills term then cannot disagree, because there is one list and
     * one reading of it. Deriving it separately — "the debt has a {@code bill_id}", or "the bill is
     * active" — is how a minimum comes to be counted in neither term:
     *
     * <ul>
     *   <li>a <b>retired</b> bill projects no occurrences, so it adds nothing to the total;
     *   <li>a <b>yearly</b> bill projects none in eleven months out of twelve;
     *   <li>a <b>skipped</b> occurrence is explicitly excluded from the total.
     * </ul>
     *
     * <p>In all three the debt's link survives, so the debt looks covered while the bills term does
     * not carry it, and {@code left} rises by a minimum the household still owes. A bill with
     * nothing but skipped occurrences is correctly absent: the household said it is not paying it
     * this month, so that money is free and the minimum counts.
     */
    private static Set<UUID> billsThisTermCarries(BillsForPeriod due) {
        Set<UUID> carried = new HashSet<>();
        for (BillView bill : due.bills()) {
            for (OccurrenceView occurrence : bill.occurrences()) {
                if (occurrence.status() != OccurrenceStatus.SKIPPED) {
                    carried.add(bill.id());
                    break;
                }
            }
        }
        return carried;
    }

    /**
     * @throws com.budgetowl.common.ForbiddenException if the caller is not a member. A {@code
     *     VIEWER} may read this, as it may read everything
     */
    @Transactional(readOnly = true)
    public PeriodSummary summarise(UUID actorId, YearMonth period) {
        return summarise(load(actorId, period));
    }

    /**
     * The load half: everything the month's figures read, once, for the caller's household
     * (ADR-0061). The live endpoints compute from it as it is; the planner computes from it twice,
     * once as it is and once with a scenario's changes laid over it.
     */
    @Transactional(readOnly = true)
    public PlanInputs load(UUID actorId, YearMonth period) {
        BillInputs billInputs = bills.inputsFor(actorId, period);
        EnvelopeInputs envelopeInputs = envelopes.inputsFor(actorId, period);
        return new PlanInputs(
                period,
                billInputs,
                income.inputsFor(actorId, period),
                envelopeInputs,
                debts.inputsFor(actorId),
                goals.inputsFor(actorId),
                unplanned.inputsFor(actorId, period));
    }

    /**
     * The compute half. It reads no repository and writes nothing, so it can be run on inputs a
     * scenario has changed and give the answer the real plan would give for them.
     */
    public PeriodSummary summarise(PlanInputs inputs) {
        // No debt clears before the plan's first month, so this month and earlier ones run no
        // projection.
        boolean ahead = inputs.period().isAfter(inputs.debts().book().current());
        return summarise(inputs, ahead ? payoffs(inputs) : PlanPayoffs.NONE);
    }

    /**
     * When the payoff plan clears each debt in these inputs (ADR-0081). Computed once and passed to
     * {@link #summarise(PlanInputs, PlanPayoffs)} and {@link #bills}, so a run of months projects
     * the plan once.
     */
    public PlanPayoffs payoffs(PlanInputs inputs) {
        return debts.payoffsFor(inputs.debts());
    }

    /**
     * The month's bills as the summary counts them: a bill that pays a debt the plan clears before
     * the month stops with it (ADR-0081), as a bill with that end date would (#85). Recorded rows
     * after it still count.
     */
    public BillsForPeriod bills(PlanInputs inputs, PlanPayoffs payoffs) {
        return bills(inputs, paidOffBills(inputs, payoffs));
    }

    private static BillsForPeriod bills(PlanInputs inputs, Map<UUID, LocalDate> paidOff) {
        return BillPlan.forPeriod(inputs.bills().endingOn(paidOff), false);
    }

    /** The same compute, with the plan's payoffs already projected. */
    public PeriodSummary summarise(PlanInputs inputs, PlanPayoffs payoffs) {
        YearMonth period = inputs.period();
        IncomeForPeriod expected = IncomePlan.forPeriod(inputs.income(), false);
        Map<UUID, LocalDate> paidOff = paidOffBills(inputs, payoffs);
        BillsForPeriod due = bills(inputs, paidOff);
        MonthTerm envelopesTerm = EnvelopePlan.term(inputs.envelopes());
        Money allocated = envelopesTerm.amount();
        Set<UUID> carried = billsThisTermCarries(due);
        DebtFigures owed = debts.figuresFor(inputs.debts(), period, carried, payoffs);
        SetAside goalsTerm = GoalPlan.setAside(inputs.goals(), period);
        // What was spent past the plan (ADR-0064), judged from the same inputs as every other term.
        OverPlan overPlan = EnvelopePlan.overPlan(inputs.envelopes());
        UnplannedInputs ledger = inputs.unplanned();
        // Money moved to investments (#161): not spending, but it left the accounts, so it comes
        // off what is left as its own term, the figure reported below.
        Money invested = Money.of(ledger.movedToInvestments(), ledger.currency());
        NotInPlan notInPlan =
                new UnplannedSpending(ledger.currency())
                        .notInPlan(
                                period, ledger.groups(), ledger.items(), ledger.goalWithdrawals());

        // The fourth term is the minimums NOT already carried by a bill row. Subtracting
        // `minimums` instead would count the car payment twice — once as its bill and once as its
        // debt — and understate what is left by a figure that looks reasonable. The fifth is
        // `goalsTerm.total()`, the same object reported below: there is no second reading of it.
        Money extra = owed.planExtra();
        // The plan's extra is money the household has committed to debt, so it is a part of the
        // debt payments and comes off what is left (ADR-0052). Positive only: a plan with no extra
        // adds no row, and a household without a plan is unchanged to the cent.
        Money planExtra = extra != null && extra.isPositive() ? extra : null;
        // The month's planned extras (ADR-0057): what the plan can spend of them, the same object
        // reported below as rows and subtracted here, so a row and the total cannot disagree. Only
        // the viewed month's, and only in the base currency, as the plan's extra is.
        Money plannedExtras = Money.zero(due.total().currency());
        for (PlannedExtraView planned : owed.plannedExtras()) {
            plannedExtras = plannedExtras.plus(planned.budgeted());
        }
        Money left =
                expected.total()
                        .minus(due.total())
                        .minus(allocated)
                        .minus(owed.minimumsNotInBills())
                        .minus(planExtra == null ? Money.zero(due.total().currency()) : planExtra)
                        .minus(plannedExtras)
                        .minus(goalsTerm.total())
                        .minus(overPlan.amount())
                        .minus(notInPlan.amount())
                        .minus(invested);

        Map<UUID, BillView> billsById = new HashMap<>();
        for (BillView bill : due.bills()) {
            billsById.put(bill.id(), bill);
        }
        Breakdown.DebtPayments debtLine =
                debtPayments(owed, billsById, due.total().currency(), planExtra, plannedExtras);
        Set<UUID> moved = new HashSet<>();
        Money movedAmount = Money.zero(due.total().currency());
        for (Breakdown.DebtPayment payment : debtLine.items()) {
            if (payment.billId() != null) {
                moved.add(payment.billId());
                movedAmount = movedAmount.plus(payment.amount());
            }
        }
        MonthTerm billsLine =
                billsLine(
                        due,
                        carried,
                        moved,
                        paidOff.keySet(),
                        due.total().minus(movedAmount),
                        BillPlan.retired(inputs.bills().bills()));
        // The same terms as `left`, regrouped: the moved bills leave one part for another.
        Money committed =
                billsLine
                        .amount()
                        .plus(allocated)
                        .plus(debtLine.amount())
                        .plus(goalsTerm.total())
                        .plus(overPlan.amount())
                        .plus(notInPlan.amount())
                        .plus(invested);

        return new PeriodSummary(
                period,
                expected.total(),
                due.total(),
                due.outstanding(),
                due.overdue(),
                allocated,
                owed.owed(),
                owed.count(),
                owed.minimums(),
                owed.minimumsNotInBills(),
                goalsTerm.total(),
                goalsTerm.goalsCounted(),
                extra,
                // Always false: the extra is already inside `left`, so a plan that cannot be paid
                // shows as a negative `left`. Kept so a phone that reads the field still decodes.
                false,
                left,
                committed,
                billsLine.amount(),
                debtLine.amount(),
                overPlan.amount(),
                notInPlan.amount(),
                new Breakdown(
                        billsLine, envelopesTerm, debtLine, goalsTerm.term(), overPlan, notInPlan),
                invested);
    }

    /**
     * Each debt in the plan at what this month pays it: the bill that carries its minimum, at what
     * the bills term counted for that bill, or else the minimum (ADR-0049).
     */
    private static Breakdown.DebtPayments debtPayments(
            DebtFigures owed,
            Map<UUID, BillView> billsById,
            Currency currency,
            Money planExtra,
            Money plannedExtras) {
        Money amount = (planExtra == null ? Money.zero(currency) : planExtra).plus(plannedExtras);
        List<Breakdown.DebtPayment> items = new ArrayList<>();
        List<MonthTerm.NotCounted> notCounted = new ArrayList<>(owed.notCounted());
        for (DebtFigures.Share share : owed.shares()) {
            BillView bill = share.carriedBy() == null ? null : billsById.get(share.carriedBy());
            if (bill != null) {
                Money paid = BillsForPeriod.monthAmount(bill);
                amount = amount.plus(paid);
                items.add(
                        new Breakdown.DebtPayment(
                                share.debtId(), share.name(), paid, bill.id(), bill.name()));
            } else if (share.minimum().isZero()) {
                notCounted.add(
                        new MonthTerm.NotCounted(
                                share.debtId(), share.name(), MonthTerm.Reason.NOTHING_THIS_MONTH));
            } else {
                amount = amount.plus(share.minimum());
                items.add(
                        new Breakdown.DebtPayment(
                                share.debtId(), share.name(), share.minimum(), null, null));
            }
        }
        List<Breakdown.PlannedExtra> rows = new ArrayList<>(owed.plannedExtras().size());
        for (PlannedExtraView planned : owed.plannedExtras()) {
            rows.add(
                    new Breakdown.PlannedExtra(
                            planned.id(),
                            planned.debtId(),
                            planned.debtName(),
                            planned.target(),
                            planned.amount(),
                            planned.budgeted()));
        }
        return new Breakdown.DebtPayments(amount, items, notCounted, planExtra, rows);
    }

    /**
     * The bills that pay a debt the plan clears before the month, each with the last day of its
     * debt's payoff month.
     */
    private static Map<UUID, LocalDate> paidOffBills(PlanInputs inputs, PlanPayoffs payoffs) {
        Map<UUID, LocalDate> ends = new HashMap<>();
        for (DebtFacts debt : inputs.debts().facts()) {
            if (payoffs.clearedBefore(debt.id(), inputs.period())) {
                YearMonth paidOff = payoffs.payoffMonth(debt.id());
                debt.debt().billId().ifPresent(bill -> ends.put(bill, paidOff.atEndOfMonth()));
            }
        }
        return ends;
    }

    /** The bills no debt claims, and the listed and retired ones that add nothing this month. */
    private MonthTerm billsLine(
            BillsForPeriod due,
            Set<UUID> carried,
            Set<UUID> moved,
            Set<UUID> paidOff,
            Money amount,
            List<MonthTerm.NotCounted> retired) {
        List<MonthTerm.Item> items = new ArrayList<>();
        List<MonthTerm.NotCounted> notCounted = new ArrayList<>();
        for (BillView bill : due.bills()) {
            if (moved.contains(bill.id())) {
                continue;
            }
            if (carried.contains(bill.id()) || bill.saveUp() != null) {
                // A bill saving up counts its share every month, due or not (ADR-0093).
                items.add(
                        new MonthTerm.Item(
                                bill.id(), bill.name(), BillsForPeriod.monthAmount(bill)));
            } else {
                notCounted.add(
                        new MonthTerm.NotCounted(
                                bill.id(),
                                bill.name(),
                                paidOff.contains(bill.id())
                                        ? MonthTerm.Reason.PAID_OFF_BY_PLAN
                                        : MonthTerm.Reason.NOTHING_THIS_MONTH));
            }
        }
        notCounted.addAll(retired);
        return new MonthTerm(amount, items, notCounted);
    }
}
