package com.budgetowl.bill.service;

import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.bill.domain.OccurrenceStatus;
import com.budgetowl.common.Money;
import com.budgetowl.common.schedule.ScheduleKind;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * What a saving-up bill counts in a month (ADR-0093, {@code docs/features/save-up-bills.md}, "How
 * it counts"). Pure: no repository, no clock. The summary, the Bills list, the Planner and the
 * writes all compute it here, so they cannot disagree.
 *
 * <pre>
 * held(P)      = startingAmount + Σ set-asides labelled before P − Σ covered(o), o due before P
 * setAside(P)  = Σ set-asides labelled P
 * covered(D)   = fund_covered, stored at payment                        once paid
 *              = max(0, min(A, held(D) + setAside(D)))                  while due
 * uncovered(D) = max(0, A − covered(D))
 * need(P)      = max(0, A − held(P))
 * planned(P)   = min(step(P), need(P))
 * saveUp(b, P) = max(planned(P), setAside(P))                     for P before D
 * saveUp(b, D) = max(planned(D), setAside(D) + uncovered(D))      while due
 *              = setAside(D) + uncovered(D)                       once paid
 * </pre>
 */
public final class SaveUpPlan {

    /** How far ahead a cycle's due month is looked for: a dated one-time bill up to 5 years. */
    static final int HORIZON_MONTHS = 60;

    private SaveUpPlan() {}

    /**
     * One fund, as the plan reads it.
     *
     * @param startingAmount <i>Already saved</i> at switch-on: in no month
     * @param steps the fund's plan, effective-dated
     * @param setAsides what was set aside, by label month
     * @param recorded the bill's recorded occurrences from the fund's first month on
     */
    public record Fund(
            java.util.UUID fundId,
            java.util.UUID accountId,
            Money startingAmount,
            YearMonth savingFrom,
            YearMonth savingUntil,
            List<Step> steps,
            Map<YearMonth, Money> setAsides,
            List<BillOccurrence> recorded) {

        public Fund {
            Objects.requireNonNull(savingFrom, "savingFrom");
            steps = List.copyOf(steps);
            setAsides = Map.copyOf(setAsides);
            recorded = List.copyOf(recorded);
        }

        /** Whether the fund counts in this month (N2). */
        public boolean activeIn(YearMonth month) {
            return !month.isBefore(savingFrom)
                    && (savingUntil == null || month.isBefore(savingUntil));
        }

        Money setAside(YearMonth month) {
            return setAsides.getOrDefault(month, Money.zero(startingAmount.currency()));
        }

        Money step(YearMonth month) {
            Money found = Money.zero(startingAmount.currency());
            for (Step step : steps) {
                if (!step.from().isAfter(month)) {
                    found = step.amount();
                }
            }
            return found;
        }

        @Override
        public String toString() {
            return "SaveUpPlan.Fund[fundId=" + fundId + "]";
        }
    }

    /** From this month on, this much a month. */
    public record Step(YearMonth from, Money amount) {

        @Override
        public String toString() {
            return "SaveUpPlan.Step[from=" + from + "]";
        }
    }

    /**
     * The month's figures for one saving-up bill.
     *
     * @param counts what {@code bills} counts for it this month: {@code saveUp(b, P)}
     * @param monthly the plan's monthly figure in force, "$100/mo"
     * @param planned {@code min(step, need)}
     * @param setAside what was set aside labelled this month
     * @param toSetAside what is still to set aside this month: the check-in's and Home's amount
     * @param saved what the fund holds now: {@code held(P) + setAside(P)}
     * @param target {@code A}, the cycle's amount
     * @param dueOn the cycle's due date, or null when the bill has no date ahead
     * @param behind the cycle's planned months not set aside, before this one
     * @param paidThisCycle whether the cycle's due occurrence is paid
     * @param dueThisMonth whether the cycle's due month is this one
     * @param covered what the fund pays of the due payment: stored once paid, projected before
     * @param uncovered {@code A − covered}, counted in the due month
     */
    public record Figures(
            Money counts,
            Money monthly,
            Money planned,
            Money setAside,
            Money toSetAside,
            Money saved,
            Money target,
            LocalDate dueOn,
            Money behind,
            boolean paidThisCycle,
            boolean dueThisMonth,
            Money covered,
            Money uncovered) {

        @Override
        public String toString() {
            return "SaveUpPlan.Figures[dueOn=" + dueOn + "]";
        }
    }

    /** One occurrence as the plan reads it. */
    private record Due(
            LocalDate date, BigDecimal amount, OccurrenceStatus status, BigDecimal stored) {}

    /**
     * The month's figures.
     *
     * @param terms the bill's amount terms, for a projected occurrence's amount
     */
    public static Figures figures(
            BillRow bill,
            BillTermRow.History terms,
            Currency currency,
            Fund fund,
            YearMonth period) {
        YearMonth dueMonth = null;
        for (int ahead = 0; ahead <= HORIZON_MONTHS && dueMonth == null; ahead++) {
            YearMonth month = period.plusMonths(ahead);
            if (!occurrencesIn(bill, terms, fund, month).isEmpty()) {
                dueMonth = month;
            }
        }
        YearMonth cycleStart = fund.savingFrom();
        for (YearMonth month = period.minusMonths(1);
                !month.isBefore(fund.savingFrom());
                month = month.minusMonths(1)) {
            if (!occurrencesIn(bill, terms, fund, month).isEmpty()) {
                cycleStart = month.plusMonths(1);
                break;
            }
        }
        BigDecimal target = BigDecimal.ZERO;
        List<Due> dueInD =
                dueMonth == null ? List.of() : occurrencesIn(bill, terms, fund, dueMonth);
        for (Due due : dueInD) {
            target = target.add(due.amount());
        }

        // held(P): walk the fund's months before P.
        BigDecimal held = fund.startingAmount().amount();
        BigDecimal plannedSum = BigDecimal.ZERO;
        BigDecimal setAsideSum = BigDecimal.ZERO;
        for (YearMonth month = fund.savingFrom();
                month.isBefore(period);
                month = month.plusMonths(1)) {
            BigDecimal setAside = fund.setAside(month).amount();
            if (!month.isBefore(cycleStart)) {
                BigDecimal need = target.subtract(held).max(BigDecimal.ZERO);
                plannedSum = plannedSum.add(fund.step(month).amount().min(need));
                setAsideSum = setAsideSum.add(setAside);
            }
            held = held.add(setAside);
            for (Due due : occurrencesIn(bill, terms, fund, month)) {
                held = held.subtract(covered(due, held));
            }
        }

        BigDecimal setAside = fund.setAside(period).amount();
        BigDecimal step = fund.step(period).amount();
        BigDecimal need = target.subtract(held).max(BigDecimal.ZERO);
        BigDecimal planned = step.min(need);
        boolean dueNow = period.equals(dueMonth);
        boolean paid =
                !dueInD.isEmpty()
                        && dueInD.stream().noneMatch(d -> d.status() == OccurrenceStatus.DUE);
        boolean anyPaid = dueInD.stream().anyMatch(d -> d.status() == OccurrenceStatus.PAID);
        BigDecimal counts;
        BigDecimal covered = BigDecimal.ZERO;
        BigDecimal uncovered = BigDecimal.ZERO;
        BigDecimal toSetAside;
        if (dueMonth == null) {
            // No cycle after the last occurrence: only what was set aside counts.
            counts = setAside;
            planned = BigDecimal.ZERO;
            toSetAside = BigDecimal.ZERO;
        } else {
            BigDecimal running = held.add(setAside);
            for (Due due : dueInD) {
                BigDecimal part = covered(due, running);
                covered = covered.add(part);
                running = running.subtract(part);
            }
            uncovered = target.subtract(covered).max(BigDecimal.ZERO);
            if (!dueNow) {
                counts = planned.max(setAside);
                toSetAside = planned.subtract(setAside).max(BigDecimal.ZERO);
            } else if (paid) {
                counts = setAside.add(uncovered);
                toSetAside = BigDecimal.ZERO;
            } else {
                counts = planned.max(setAside.add(uncovered));
                toSetAside = planned.subtract(setAside).max(BigDecimal.ZERO);
            }
        }
        return new Figures(
                Money.of(counts, currency),
                Money.of(step, currency),
                Money.of(planned, currency),
                Money.of(setAside, currency),
                Money.of(toSetAside, currency),
                Money.of(held.add(setAside), currency),
                Money.of(target, currency),
                dueInD.isEmpty() ? null : dueInD.getFirst().date(),
                Money.of(plannedSum.subtract(setAsideSum).max(BigDecimal.ZERO), currency),
                anyPaid && paid,
                dueNow,
                Money.of(covered, currency),
                Money.of(uncovered, currency));
    }

    /**
     * What the fund pays of a payment now (D7): {@code max(0, min(A, held + setAside))} at the
     * moment of payment, never more than it holds. The value Mark paid stores.
     */
    public static Money coveredAtPayment(
            BillRow bill,
            BillTermRow.History terms,
            Currency currency,
            Fund fund,
            LocalDate dueDate,
            Money paid) {
        YearMonth dueMonth = YearMonth.from(dueDate);
        BigDecimal held = fund.startingAmount().amount();
        for (YearMonth month = fund.savingFrom();
                month.isBefore(dueMonth);
                month = month.plusMonths(1)) {
            held = held.add(fund.setAside(month).amount());
            for (Due due : occurrencesIn(bill, terms, fund, month)) {
                held = held.subtract(covered(due, held));
            }
        }
        held = held.add(fund.setAside(dueMonth).amount());
        for (Due due : occurrencesIn(bill, terms, fund, dueMonth)) {
            if (due.date().isBefore(dueDate)) {
                held = held.subtract(covered(due, held));
            }
        }
        return Money.of(paid.amount().min(held).max(BigDecimal.ZERO), currency);
    }

    /**
     * The plan's two steps (When steps are written): from {@code now}, {@code ⌈max(0, A − held) ÷
     * months to D⌉}; from the month after {@code D}, {@code ⌈A ÷ cycle months⌉}, not for a one-time
     * bill. Rounded up at the currency's minor unit, as {@code requiredMonthly} is.
     */
    public static List<Step> steps(
            BillRow bill, BillTermRow.History terms, Currency currency, Fund fund, YearMonth now) {
        Fund fromNow =
                new Fund(
                        fund.fundId(),
                        fund.accountId(),
                        fund.startingAmount(),
                        fund.savingFrom(),
                        fund.savingUntil(),
                        List.of(),
                        fund.setAsides(),
                        fund.recorded());
        Figures today = figures(bill, terms, currency, fromNow, now);
        List<Step> steps = new ArrayList<>(2);
        if (today.dueOn() == null) {
            steps.add(new Step(now, Money.zero(currency)));
            return steps;
        }
        YearMonth due = YearMonth.from(today.dueOn());
        long months = now.until(due, java.time.temporal.ChronoUnit.MONTHS) + 1;
        BigDecimal held = today.saved().minus(today.setAside()).amount();
        BigDecimal need = today.target().amount().subtract(held).max(BigDecimal.ZERO);
        steps.add(new Step(now, Money.of(divideUp(need, months, currency), currency)));
        if (bill.recurrence().kind() != ScheduleKind.ONE_TIME) {
            int cycle =
                    bill.recurrence().kind() == ScheduleKind.EVERY_N_MONTHS
                            ? bill.recurrence().everyMonths()
                            : 12;
            YearMonth after = due.plusMonths(1);
            BigDecimal next = BigDecimal.ZERO;
            for (int ahead = 0; ahead < cycle + 1 && next.signum() == 0; ahead++) {
                for (Due d : occurrencesIn(bill, terms, fromNow, after.plusMonths(ahead))) {
                    next = next.add(d.amount());
                }
            }
            if (next.signum() == 0) {
                next = today.target().amount();
            }
            steps.add(new Step(after, Money.of(divideUp(next, cycle, currency), currency)));
        } else {
            steps.add(new Step(due.plusMonths(1), Money.zero(currency)));
        }
        return steps;
    }

    private static BigDecimal divideUp(BigDecimal amount, long months, Currency currency) {
        int scale = Math.max(0, currency.getDefaultFractionDigits());
        return amount.divide(BigDecimal.valueOf(Math.max(1, months)), scale, RoundingMode.CEILING);
    }

    /** {@code covered(o)} for an occurrence before or in its cycle's due month. */
    private static BigDecimal covered(Due due, BigDecimal held) {
        if (due.status() == OccurrenceStatus.SKIPPED) {
            return BigDecimal.ZERO;
        }
        if (due.status() == OccurrenceStatus.PAID && due.stored() != null) {
            return due.stored();
        }
        return due.amount().min(held).max(BigDecimal.ZERO);
    }

    /**
     * The bill's occurrences due in {@code month}, recorded or projected, each at its {@code A}.
     */
    private static List<Due> occurrencesIn(
            BillRow bill, BillTermRow.History terms, Fund fund, YearMonth month) {
        List<BillOccurrence> recorded = new ArrayList<>();
        for (BillOccurrence row : fund.recorded()) {
            if (YearMonth.from(row.dueDate()).equals(month)) {
                recorded.add(row);
            }
        }
        List<Due> found = new ArrayList<>();
        for (ProjectedOccurrence occurrence : BillPlan.occurrencesOf(bill, month, recorded)) {
            BillOccurrence row = occurrence.recorded();
            if (row == null) {
                found.add(
                        new Due(
                                occurrence.dueDate(),
                                terms.inForce(bill.id(), occurrence.dueDate()).expectedAmount(),
                                OccurrenceStatus.DUE,
                                null));
            } else {
                BigDecimal amount =
                        switch (row.status()) {
                            case PAID -> row.actualAmount().orElse(BigDecimal.ZERO);
                            case SKIPPED -> BigDecimal.ZERO;
                            case DUE -> row.expectedAmount();
                        };
                found.add(
                        new Due(
                                row.dueDate(),
                                amount,
                                row.status(),
                                row.fundCovered().orElse(null)));
            }
        }
        return found;
    }
}
