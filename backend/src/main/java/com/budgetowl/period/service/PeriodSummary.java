package com.budgetowl.period.service;

import com.budgetowl.common.Money;
import java.time.YearMonth;

/**
 * What a household has left to spend in one month.
 *
 * <p><b>One subtraction, and the page leads with it:</b> {@code left = income − bills − envelopes −
 * debtMinimumsNotInBills − debtPlanExtra − goalsSetAside − overPlan − notInPlan}. The terms are
 * reported alongside so the figure can be explained without a second request, and so a household
 * that disagrees with it can see which term it disagrees with.
 *
 * <p><b>The fourth term arrived with slice 10</b>, and it changed a figure that had already shipped
 * (the repository owner's decision, recorded in {@code docs/features/debt-plan.md}). It is the
 * minimums that are <b>not</b> already carried by a bill row, so a card's minimum is counted once:
 * the designs' own figures are minimums of 185, 342 and 118, of which only 185 + 118 = 303 is new,
 * because the car loan's 342 is already one of the seven bill rows.
 *
 * <p><b>The fifth term arrived with slice 11</b>, changing the figure again
 * (docs/features/goals.md, decision 2): what the month's goals set aside, each goal counting the
 * greater of its plan and what was recorded against the month. A household with no goals has a
 * fifth term of zero, so every figure from before slice 11 is unchanged for it.
 *
 * @param income what the active sources imply for the month. An expectation, not money that
 *     arrived: only a real transaction is ever income (ADR-0025)
 * @param bills the month's bills in all, <b>paid ones included</b>, at what was really paid where
 *     that is known. Rent that has already gone is not money still available
 * @param billsOutstanding the part of {@code bills} not yet settled. The secondary line
 * @param billsOverdue the part of {@code billsOutstanding} whose due date has passed
 * @param envelopesAllocated what the month's envelopes set aside — <b>allocated, not spent</b>.
 *     Deciding that £400 is for groceries takes it out of what is free to spend elsewhere whether
 *     or not any of it has gone yet
 * @param owed the total debt balance — the <b>Owed</b> card. Not part of the subtraction: it is a
 *     balance, not a monthly commitment, and subtracting it would say a household owing £26,000 has
 *     nothing to spend this month
 * @param debtCount how many debts are active, for the card's own line
 * @param debtMinimums every active debt's minimum, added up. Reported so the counted-once rule is
 *     visible: this figure minus {@code debtMinimumsNotInBills} is what the bills block already
 *     carries
 * @param debtMinimumsNotInBills the only debt figure this subtraction uses
 * @param goalsSetAside the fifth term: {@code Σ max(planned, recorded)} over unarchived goals in
 *     the base currency. A goal's starting amount is in no month
 * @param goalsCounted how many goals that figure was summed over, for the card's own line
 * @param debtPlanExtra what the payoff plan puts towards debt beyond its minimums, or null with no
 *     plan or one below its minimums. <b>Subtracted from {@code left}</b> and counted in {@code
 *     debtPayments} (ADR-0052)
 * @param debtPlanExtraExceedsLeft always false now that the extra is inside {@code left}; kept so a
 *     client that reads it still decodes
 * @param left the headline. It <b>goes negative</b>, and a client must render that rather than
 *     clamping it: "you are £180 short this month" is the information. <b>It now also loses {@code
 *     overPlan} and {@code notInPlan}</b> (ADR-0064): {@code income − committed}
 * @param committed bills, envelopes, debt payments and goals as planned, <b>plus {@code overPlan}
 *     and {@code notInPlan}</b>, so {@code income − committed = left} (ADR-0049, ADR-0064). A
 *     client from before ADR-0064 shows the figure it is sent, which is now the larger one
 * @param billsExcludingDebts {@code bills} less the bills that carry a debt's minimum
 * @param debtPayments {@code debtMinimumsNotInBills} plus those bills
 * @param overPlan what envelopes were spent past their allocations, or archived ones spent from
 *     (ADR-0064). Zero for a household that spent within every envelope; part of {@code committed}
 * @param notInPlan spending that no bill, envelope, debt payment or goal owns, net of refunds and
 *     of what was withdrawn from goals, never below zero (ADR-0064). Part of {@code committed}
 * @param breakdown each part of {@code committed}, item by item
 * @param movedToInvestments money the month moved into investments, less what came back out, never
 *     below zero (#161). Neither spending nor income, so not in {@code notInPlan}; but it left the
 *     accounts, so it is part of {@code committed} and comes off {@code left}, as a goal's
 *     set-aside does
 */
public record PeriodSummary(
        YearMonth period,
        Money income,
        Money bills,
        Money billsOutstanding,
        Money billsOverdue,
        Money envelopesAllocated,
        Money owed,
        int debtCount,
        Money debtMinimums,
        Money debtMinimumsNotInBills,
        Money goalsSetAside,
        int goalsCounted,
        Money debtPlanExtra,
        boolean debtPlanExtraExceedsLeft,
        Money left,
        Money committed,
        Money billsExcludingDebts,
        Money debtPayments,
        Money overPlan,
        Money notInPlan,
        Breakdown breakdown,
        Money movedToInvestments) {

    /** Redacted: a generated one is a household's whole month, in one line. */
    @Override
    public String toString() {
        return "PeriodSummary[period=" + period + "]";
    }
}
