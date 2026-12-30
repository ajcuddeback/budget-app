package com.budgetowl.networth.service;

import com.budgetowl.common.Money;
import com.budgetowl.networth.service.NetWorthSweep.AccountSeries;
import java.time.LocalDate;
import java.util.Currency;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * What the payoff plan's headline total would have shown on a day, from series that are already in
 * memory (docs/features/debt-plan.md, "Actual progress and the Today line", #73): the same sweep
 * and the same debt readers as {@link NetWorthSweep}, with no database and no clock.
 *
 * <p><b>The rule is the plan's own.</b> The headline is the sum of {@code DebtFacts.balance} over
 * the debts {@code DebtFacts.isInThePlan} ranks, per currency: not archived, not paid off, and with
 * something owed. So on a day, in each currency, a debt known by then contributes what it owed if
 * that is positive, and 0 once it is paid off or at or below zero. A debt read from a card's ledger
 * is the card's balance, as on the plan. An archived debt is not in the list at all (no archive
 * date is stored, the known gap in docs/features/net-worth-history.md).
 *
 * <p>Where the history starts is the later of the plan's own start and the first known day of the
 * debts the plan holds today.
 */
public final class DebtPlanSweep {

    private DebtPlanSweep() {}

    /**
     * One debt of the household in the plan, or removed from it on a day V101 recorded.
     *
     * @param card the account a card-ledger debt reads its balance from, or null
     * @param firstKnown its first known day (a card's: the card's), or null when nothing is known
     * @param settledOn the day it was paid off, or null
     * @param held unpaid today: the plan holds it, so before its first known day the total would be
     *     missing a part
     * @param balanceOn what it owed on a day, from its anchors and payments; unused for a card
     * @param counted the days it is counted on: before it was removed from the plan, and not while
     *     a card-backed debt that took it over was counted instead (ADR-0092)
     */
    public record PlanDebt(
            UUID id,
            String name,
            Currency currency,
            AccountSeries card,
            LocalDate firstKnown,
            LocalDate settledOn,
            boolean held,
            Function<LocalDate, Money> balanceOn,
            CountedDays counted) {

        public PlanDebt {
            counted = counted == null ? CountedDays.EVERY_DAY : counted;
        }

        /** A debt in the plan, counted on every day it is known. */
        public PlanDebt(
                UUID id,
                String name,
                Currency currency,
                AccountSeries card,
                LocalDate firstKnown,
                LocalDate settledOn,
                boolean held,
                Function<LocalDate, Money> balanceOn) {
            this(
                    id,
                    name,
                    currency,
                    card,
                    firstKnown,
                    settledOn,
                    held,
                    balanceOn,
                    CountedDays.EVERY_DAY);
        }
    }

    /** The debts in the plan, and those removed on a known day, in a stable order. */
    public record Inputs(List<PlanDebt> debts) {

        public Inputs {
            debts = List.copyOf(debts);
        }
    }

    /**
     * Where the history starts: a day, and the debt that sets it, or null for the plan itself.
     *
     * @param day null when no day can be rebuilt
     * @param debtId null when the plan's own start sets it, or when there is no start
     * @param name that debt's name, or null. Never logged
     */
    public record Start(LocalDate day, UUID debtId, String name) {

        public static Start none() {
            return new Start(null, null, null);
        }
    }

    /**
     * The later of {@code planStart} and the latest first known day among the held debts.
     *
     * @param planStart the day of the household's first plan snapshot, or null when it has none:
     *     there is no plan, so there is no history
     * @return no start without a plan, or when a held debt has no known day at all. On a tie the
     *     plan's own start is the one named
     */
    public static Start start(Inputs inputs, LocalDate planStart) {
        if (planStart == null) {
            return Start.none();
        }
        LocalDate latest = planStart;
        UUID debtId = null;
        String name = null;
        for (PlanDebt debt : inputs.debts()) {
            if (!debt.held()) {
                continue;
            }
            if (debt.firstKnown() == null) {
                return Start.none();
            }
            if (debt.firstKnown().isAfter(latest)) {
                latest = debt.firstKnown();
                debtId = debt.id();
                name = debt.name();
            }
        }
        if (latest.isBefore(NetWorthSweep.EARLIEST)) {
            return new Start(NetWorthSweep.EARLIEST, debtId, name);
        }
        return new Start(latest, debtId, name);
    }

    /**
     * The total owed on {@code day}, in each currency that has a debt known by then, in the order
     * the debts are listed. Not before the start: the caller decides which days to read.
     */
    public static Map<Currency, Money> on(Inputs inputs, LocalDate day) {
        Map<Currency, Money> totals = new LinkedHashMap<>();
        for (PlanDebt debt : inputs.debts()) {
            if (debt.firstKnown() == null || debt.firstKnown().isAfter(day)) {
                continue;
            }
            if (!debt.counted().countsOn(day)) {
                continue;
            }
            Money zero = Money.zero(debt.currency());
            Money owed;
            if (debt.settledOn() != null && !day.isBefore(debt.settledOn())) {
                owed = zero;
            } else if (debt.card() != null) {
                owed = debt.card().balanceOn(day).negated();
            } else {
                owed = debt.balanceOn().apply(day);
            }
            // Ranked only while something is owed.
            Money counted = owed.isPositive() ? owed : zero;
            totals.merge(debt.currency(), counted, Money::plus);
        }
        return totals;
    }
}
