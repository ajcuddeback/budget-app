package com.budgetowl.debt.service;

import com.budgetowl.common.Money;
import com.budgetowl.common.MonthTerm;
import java.util.List;
import java.util.UUID;

/**
 * The four debt figures the Bills &amp; Income period summary carries, and the one it subtracts.
 *
 * <p>{@code left} loses <b>{@link #minimumsNotInBills()} only</b> — the minimums that the bills
 * block does not already carry — so a card's minimum is counted once. The designs' own figures show
 * the rule working: three minimums of 185, 342 and 118 total 645, and only 303 of them is new,
 * because the car loan's 342 is already one of the seven bill rows.
 *
 * <p><b>"Already a bill" means the month's bills term actually carries it</b>, not merely that the
 * debt names a bill. The caller passes in the bill ids that contributed to that term, so the two
 * halves of one subtraction read one object and the rule is true by construction rather than by two
 * services happening to agree. Three ways they did not: a <b>retired</b> bill produces no
 * occurrences; a <b>yearly</b> one produces none in eleven months out of twelve; a <b>skipped</b>
 * occurrence contributes nothing to the total. In every case the link survives, so asking the debt
 * "do you have a bill_id?" left the minimum counted in neither term and the headline rose by it
 * silently.
 *
 * <p>The link itself is explicit and never inferred: {@code debts.bill_id} names the bill, set by
 * the household. Matching a debt to a bill by name, amount or category would be guessing, which is
 * precisely why bills refuse to match themselves to envelopes that way.
 *
 * @param owed the total balance, in the household's base currency only (ADR-0022)
 * @param count how many debts are active, across every currency
 * @param planExtra what the payoff plan puts towards debt beyond the minimums, in the base
 *     currency, or null with no plan or one below its minimums. <b>Reported, never subtracted</b>:
 *     slice 11's decision 3 keeps goals and the plan uncoupled, and the summary only says so in
 *     words when this exceeds what is left (docs/features/goals.md)
 * @param shares each base-currency debt in the plan, by name, summed into {@code minimums}
 * @param notCounted the debts that add nothing this month, and why (ADR-0049)
 * @param plannedExtras the planned extras for the month asked about, in the base currency, each
 *     with what the plan counts of it (ADR-0057). Empty for a household with none
 */
public record DebtFigures(
        Money owed,
        int count,
        Money minimums,
        Money minimumsNotInBills,
        Money planExtra,
        List<Share> shares,
        List<MonthTerm.NotCounted> notCounted,
        List<PlannedExtraView> plannedExtras) {

    public DebtFigures {
        shares = List.copyOf(shares);
        notCounted = List.copyOf(notCounted);
        plannedExtras = List.copyOf(plannedExtras);
    }

    /** The figures of a household with no planned extras. */
    public DebtFigures(
            Money owed,
            int count,
            Money minimums,
            Money minimumsNotInBills,
            Money planExtra,
            List<Share> shares,
            List<MonthTerm.NotCounted> notCounted) {
        this(owed, count, minimums, minimumsNotInBills, planExtra, shares, notCounted, List.of());
    }

    /** Redacted: four amounts, and one of them is everything the household owes. */
    @Override
    public String toString() {
        return "DebtFigures[count=" + count + "]";
    }

    /**
     * One debt's minimum, and the bill that carries it this month.
     *
     * @param carriedBy the bill this month's bills term carries it as, or null when the minimum is
     *     in {@code minimumsNotInBills}
     */
    public record Share(UUID debtId, String name, Money minimum, UUID carriedBy) {

        @Override
        public String toString() {
            return "Share[debtId=" + debtId + "]";
        }
    }
}
