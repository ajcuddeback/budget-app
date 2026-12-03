package com.budgetowl.debt.service;

import com.budgetowl.common.CurrencyMismatchException;
import com.budgetowl.common.Money;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Currency;
import java.util.List;
import java.util.Objects;

/**
 * The payoff ladder: an order, an allocation, and a roll-down (docs/features/debt-plan.md).
 *
 * <p><b>Allocation is the ladder.</b> Every active debt gets its minimum. The surplus ({@code
 * monthlyAmount − Σ minimums}) goes <em>entirely</em> to rung 1. When rung 1 clears, its minimum
 * <b>and</b> the surplus roll down to rung 2, and so on — <em>"Pay the top one hard. Everything
 * below gets its minimum until the rung above clears."</em> Both named strategies use the same
 * roll-down; <b>the only difference between them is the order</b>, which is why {@link #rank} is
 * the only place either name appears.
 *
 * <p>Every month of every rung is the same recurrence a single debt's projection uses, run by
 * {@link DebtTermsSolver#interestFor}: one rounding per debt per month, {@code HALF_EVEN} to the
 * currency's minor unit, and the principal takes the remainder. That rounding is also why avalanche
 * never costing more than snowball holds to within pennies rather than exactly (ADR-0036, {@code
 * PayoffLadderTest}).
 *
 * <p><b>A plan never overpays a debt.</b> No rung is paid more than it owes; what a rung does not
 * need flows down to the next one <em>in the same month</em>, so the monthly amount is spent
 * exactly until the month the last debt clears. See {@link #run} for why this differs from a single
 * debt's projection, where the last payment does overshoot and is not clamped.
 *
 * <p><b>The cap is a control.</b> {@link #MAX_MONTHS} months, shared with the solver, because a
 * plan computes both strategies over every debt from one cheap request. A debt that has not cleared
 * by then has no payoff month and the plan has no debt-free month — the plan still renders, and
 * still produces dates for the debts that do clear.
 *
 * <p>Stateless and thread-safe. No clock: the first month arrives as an argument.
 */
public final class PayoffLadder {

    /** Shared with {@link DebtTermsSolver#MAX_MONTHS}: one bound, one reason, one number. */
    public static final int MAX_MONTHS = DebtTermsSolver.MAX_MONTHS;

    private final DebtTermsSolver solver;

    public PayoffLadder(DebtTermsSolver solver) {
        this.solver = Objects.requireNonNull(solver, "solver");
    }

    /**
     * Ranks the debts and runs the plan month by month.
     *
     * @param strategy the order to attack in. A caller that renders the comparison card runs this
     *     twice, once per named strategy, which is the only supported way to get both
     * @param monthlyAmount what the household puts towards debt every month, minimums included: at
     *     least their sum. Zero, from debts with no minimum and no extra, is {@link
     *     PayoffProjection.None}
     * @throws IllegalArgumentException as well when {@code monthlyAmount} is below the minimums. A
     *     plan's total is its minimums plus an extra that is never negative
     * @param debts the active debts, in any order, all in one currency
     * @param firstMonth the month the plan's first payment falls in. One month for the whole
     *     ladder, necessarily: the rungs share a monthly amount, so they share a timeline
     * @throws IllegalArgumentException if {@code debts} is empty — a household with no debt is an
     *     empty state on the screen, not a plan of nothing, and must not be told it is debt-free
     *     this month
     * @throws CurrencyMismatchException if the debts or the monthly amount disagree on currency.
     *     The plan's totals are per currency and a converted figure is never the input to stored
     *     arithmetic (ADR-0022), so grouping is the caller's job and mixing is a fault
     */
    public PayoffProjection project(
            PayoffStrategy strategy,
            Money monthlyAmount,
            List<LadderDebt> debts,
            YearMonth firstMonth) {
        return project(
                strategy, monthlyAmount, debts, firstMonth, Money.zero(monthlyAmount.currency()));
    }

    /**
     * The same, counting {@code paidOutsideTheRungs} as already spent this month too: what was paid
     * this month towards debts that are no longer in the ladder — one this month's payments cleared
     * (ADR-0043, debt-plan.md decision 10). Without it, paying a debt off to the cent would hand
     * the whole month's amount back to the plan, and paying it to within a cent would not.
     */
    public PayoffProjection project(
            PayoffStrategy strategy,
            Money monthlyAmount,
            List<LadderDebt> debts,
            YearMonth firstMonth,
            Money paidOutsideTheRungs) {
        return project(
                strategy,
                monthlyAmount,
                debts,
                firstMonth,
                paidOutsideTheRungs,
                PlannedExtras.NONE);
    }

    /**
     * The same, with what the household has planned to pay on top (ADR-0057). Each month's {@link
     * PlannedExtras} adds to what the ladder may spend that month: a debt's row to that debt, its
     * excess rolling down like freed money, and the pool to the top rung that takes roll-over, with
     * the plan's own extra. Money no rung can take stays unspent, which is how a planned extra the
     * plan does not need shows. {@link PlannedExtras#NONE} computes exactly what this class did
     * before planned extras existed.
     *
     * <p>The month-1 row of {@code plannedExtras} is the current month's: it carries what is left
     * of each row after the payments linked to it, and the debts' {@code
     * firstMonth().alreadyPaid()} no longer carries the linked parts, so a payment and the row it
     * fulfils are not counted twice.
     */
    public PayoffProjection project(
            PayoffStrategy strategy,
            Money monthlyAmount,
            List<LadderDebt> debts,
            YearMonth firstMonth,
            Money paidOutsideTheRungs,
            PlannedExtras plannedExtras) {
        Objects.requireNonNull(paidOutsideTheRungs, "paidOutsideTheRungs");
        Objects.requireNonNull(plannedExtras, "plannedExtras");
        Objects.requireNonNull(strategy, "strategy");
        Objects.requireNonNull(monthlyAmount, "monthlyAmount");
        Objects.requireNonNull(firstMonth, "firstMonth");
        if (debts.isEmpty()) {
            throw new IllegalArgumentException("A plan needs at least one debt");
        }
        for (LadderDebt debt : debts) {
            if (!debt.balance().currency().equals(monthlyAmount.currency())) {
                throw new CurrencyMismatchException(
                        monthlyAmount.currency(), debt.balance().currency());
            }
        }

        List<LadderDebt> order = rank(strategy, debts);
        Money minimums = Money.zero(monthlyAmount.currency());
        for (LadderDebt debt : order) {
            minimums = minimums.plus(debt.minimumPayment());
        }
        if (monthlyAmount.compareTo(minimums) < 0) {
            throw new IllegalArgumentException("a plan always pays its minimums");
        }
        if (clearsNothingEver(order, monthlyAmount, firstMonth, plannedExtras)) {
            // Every rung is paid nothing, or less than a minor unit that every balance's interest
            // outgrows: no balance ever falls, nothing ever clears, and all 600 months would be
            // iterated and RETAINED for every rung. Fifty debts at the cap, four projections per
            // plan read, from an unmetered GET: a plan that allocates nothing has no dates to give.
            return new PayoffProjection.None(Projection.Reason.NEVER_CLEARS);
        }

        return run(order, monthlyAmount, firstMonth, paidOutsideTheRungs, plannedExtras);
    }

    /**
     * Whether no month of the plan can reduce any balance, decided before iterating: the cheap
     * early exit.
     *
     * <p>No month spends more than {@code monthlyAmount} plus what each rung's own payment can be
     * above its minimum in its fullest month ({@link OwnPayments#mostInAMonth}). When that bound is
     * nothing at all, nothing is ever paid. When it is <b>under one minor unit</b> and every debt's
     * interest, even on its balance less one whole month of it, is at least the bound, no balance
     * ever falls: a payment no larger than the month's interest leaves the balance where it was or
     * higher, and interest only grows with the balance. Either way the iteration would end at the
     * cap with no dates, and this answers the same thing without the 600 months.
     *
     * <p>Only that narrowly. A plan whose payments merely fail to cover the interest — the
     * underwater card at its real minimum — still renders its ladder (debt-plan.md, When the
     * numbers do not work).
     */
    private boolean clearsNothingEver(
            List<LadderDebt> order,
            Money monthlyAmount,
            YearMonth firstMonth,
            PlannedExtras plannedExtras) {
        for (LadderDebt debt : order) {
            if (debt.monthly().changesWithin(firstMonth, MAX_MONTHS)
                    || debt.own().laterBillChange() != null) {
                // A later month's terms inside the months this projects may pay more or charge
                // less than this one's: the bound below is about this month's, so it decides
                // nothing. A row beyond them changes nothing the projection computes, so it does
                // not switch the guard off, and a plan cannot be made unbounded by scheduling one.
                return false;
            }
        }
        Currency currency = monthlyAmount.currency();
        // A planned extra can add to a month, so the bound counts the fullest one inside the months
        // this projects. It stays a bound rather than being switched off: a household cannot make
        // the projection unbounded by planning, and a row past the window adds nothing.
        Money most =
                monthlyAmount.plus(plannedExtras.mostInAMonth(firstMonth, MAX_MONTHS, currency));
        for (LadderDebt debt : order) {
            Money above = debt.own().mostInAMonth().minus(debt.minimumPayment());
            if (above.isPositive()) {
                most = most.plus(above);
            }
        }
        if (!most.isPositive()) {
            return true;
        }
        int digits = currency.getDefaultFractionDigits();
        int scale = digits < 0 ? Money.SCALE : Math.min(digits, Money.SCALE);
        if (most.amount().compareTo(BigDecimal.ONE.movePointLeft(scale)) >= 0) {
            return false;
        }
        for (LadderDebt debt : order) {
            Money reduced = debt.balance().minus(most);
            if (!reduced.isPositive()
                    || solver.interestFor(reduced, debt.apr()).compareTo(most) < 0) {
                return false;
            }
        }
        return true;
    }

    /**
     * The order each strategy puts the debts in, written out so the tie-breaks are visible.
     *
     * <ul>
     *   <li>{@link PayoffStrategy#AVALANCHE}: APR descending, then balance ascending, then name,
     *       then id.
     *   <li>{@link PayoffStrategy#SNOWBALL}: balance ascending, then APR descending, then name,
     *       then id.
     *   <li>{@link PayoffStrategy#CUSTOM}: {@code customOrder} ascending, then the avalanche
     *       ordering for anything unordered.
     * </ul>
     *
     * <p>Each chain ends at the id, so the order is <b>total</b>: two debts can tie on rate,
     * balance and name, and they still rank the same way on every read. A plan that reshuffles
     * between two reads of the same data is a plan the household cannot act on.
     */
    public static List<LadderDebt> rank(PayoffStrategy strategy, List<LadderDebt> debts) {
        Objects.requireNonNull(strategy, "strategy");
        Comparator<LadderDebt> byApr = Comparator.comparing(LadderDebt::apr).reversed();
        Comparator<LadderDebt> byBalance = Comparator.comparing(LadderDebt::balance);
        Comparator<LadderDebt> byIdentity =
                Comparator.comparing(LadderDebt::name).thenComparing(LadderDebt::id);
        Comparator<LadderDebt> avalanche = byApr.thenComparing(byBalance).thenComparing(byIdentity);

        Comparator<LadderDebt> comparator =
                switch (strategy) {
                    case AVALANCHE -> avalanche;
                    case SNOWBALL -> byBalance.thenComparing(byApr).thenComparing(byIdentity);
                    // Nulls last, so a household that has placed two of its five debts gets those
                    // two at the top and the rest in the cheapest order rather than at random.
                    case CUSTOM ->
                            Comparator.<LadderDebt, Integer>comparing(
                                            LadderDebt::customOrder,
                                            Comparator.nullsLast(Comparator.naturalOrder()))
                                    .thenComparing(avalanche);
                };
        return debts.stream().sorted(comparator).toList();
    }

    /**
     * The simulation. One month at a time, every debt, because the whole point of the roll-down is
     * that what each debt is paying depends on what the others have already cleared.
     *
     * <p><b>No month of the plan overpays a debt.</b> Each active rung pays its minimum, capped at
     * what it actually owes, and everything left in the month's pot — the surplus, the minimums of
     * the rungs that have cleared, and any part of a minimum its own debt did not need — flows down
     * the ladder from the top active rung. So the monthly amount is spent exactly, every month, and
     * the roll-down happens in the month a rung clears rather than the month after.
     *
     * <p>This is the one place the ladder is not the literal recurrence a single debt's projection
     * runs. A single debt keeps paying its payment and the last row overshoots, because that is
     * what the household will actually do and the screen says so. A <em>plan</em> is an allocation
     * of one monthly figure across several debts, and projecting that a household would hand a
     * lender $175 more than the payoff figure while the next debt accrues interest is a fiction —
     * one that also costs the plan its headline property, that attacking the highest rate first is
     * never the more expensive order. Without this, it is: a snowball that clears a small debt in
     * one month stops that debt's interest a month earlier and can come out ahead.
     */
    private PayoffProjection run(
            List<LadderDebt> order,
            Money monthlyAmount,
            YearMonth firstMonth,
            Money paidOutsideTheRungs,
            PlannedExtras plannedExtras) {
        int count = order.size();
        Currency currency = monthlyAmount.currency();
        List<Money> owed = new ArrayList<>(count);
        List<Money> interestPaid = new ArrayList<>(count);
        List<YearMonth> payoffMonths = new ArrayList<>(count);
        List<List<ProjectionMonth>> rows = new ArrayList<>(count);
        Money paidThisMonth = paidOutsideTheRungs;
        List<Money> deductions = new ArrayList<>(count);
        for (LadderDebt debt : order) {
            owed.add(debt.balance());
            interestPaid.add(Money.zero(currency));
            payoffMonths.add(null);
            rows.add(new ArrayList<>());
            paidThisMonth = paidThisMonth.plus(debt.firstMonth().alreadyPaid());
            deductions.add(debt.firstMonth().alreadyPaid());
        }
        List<Money> standing = List.of();
        List<Money> standingFloors = List.of();
        PayoffProjection.Returned returned = null;
        YearMonth returnedFrom = null;

        for (int monthNumber = 1; monthNumber <= MAX_MONTHS; monthNumber++) {
            boolean anyActive = false;
            for (int rung = 0; rung < count; rung++) {
                anyActive |= owed.get(rung).isPositive();
            }
            if (!anyActive) {
                break;
            }

            // Interest first, on the opening balance, for every active debt. Then the minimums,
            // then whatever is left over, down the ladder.
            YearMonth month = firstMonth.plusMonths(monthNumber - 1L);
            List<Money> interest = new ArrayList<>(count);
            List<Money> due = new ArrayList<>(count);
            for (int rung = 0; rung < count; rung++) {
                Money balance = owed.get(rung);
                if (!balance.isPositive()) {
                    interest.add(Money.zero(currency));
                    due.add(Money.zero(currency));
                    continue;
                }
                // Once per debt per month (ADR-0043): a payment already recorded this month carried
                // month 1's interest, and the balance includes it.
                Money monthsInterest =
                        monthNumber == 1 && order.get(rung).firstMonth().interestBooked()
                                ? Money.zero(currency)
                                : solver.interestFor(balance, order.get(rung).aprIn(month));
                interest.add(monthsInterest);
                due.add(balance.plus(monthsInterest));
            }

            // Each rung's own payment this month (ADR-0047): its minimum, or its bill's payments
            // toward the loan on the bill's dates, plus its own extra. The month's total moves by
            // what every rung's own payment differs from its minimum, cleared rungs included,
            // because their money rolls down as a minimum does.
            List<Money> floors = new ArrayList<>(count);
            Money budget = monthlyAmount;
            for (LadderDebt debt : order) {
                Money own = debt.ownIn(month).paymentIn(month);
                floors.add(own);
                budget = budget.plus(own.minus(debt.minimumPayment()));
            }

            // What planned extras add to this month, found by month, once. Null in the ordinary
            // month, which then runs the one allocation it always did.
            PlannedExtras.Month planned = plannedExtras.in(month);
            List<Money> targeted = null;
            if (planned != null) {
                targeted = new ArrayList<>(count);
                for (LadderDebt debt : order) {
                    targeted.add(planned.byDebt().getOrDefault(debt.id(), Money.zero(currency)));
                }
            }

            List<Money> paid;
            List<Money> plannedPaid = null;
            // What the month's own money (the plan's, and not the household's planned extras)
            // could not spend, for `returned`.
            Money unspent;
            if (monthNumber == 1) {
                // The plan's standing allocation, as if nothing were paid yet: what the page says
                // each debt is paying every month. Planned extras are one month's, so not in it.
                standing = allocate(order, owed, due, floors, budget, null, null);
                standingFloors = floors;
                // Count it as paid (ADR-0043): month 1 is the current month, so only what is
                // still to come of it is planned. The month's amount loses everything already
                // paid towards the debts in it, and each debt's minimum what was paid towards
                // that debt. The SAME cash goes into month 1 whichever order the ladder takes, so
                // the strategies still compare like for like. Overpaying the month plans nothing
                // more and is never carried forward: the balance already reflects it.
                Money stillToCome = budget.minus(paidThisMonth);
                Money regular = stillToCome.isPositive() ? stillToCome : Money.zero(currency);
                paid = allocate(order, owed, due, floors, regular, deductions, null);
                if (planned != null) {
                    plannedPaid =
                            allocate(
                                    order,
                                    owed,
                                    due,
                                    floors,
                                    regular.plus(planned.total()),
                                    deductions,
                                    targeted);
                }
                unspent = regular;
            } else {
                paid = allocate(order, owed, due, floors, budget, null, null);
                if (planned != null) {
                    plannedPaid =
                            allocate(
                                    order,
                                    owed,
                                    due,
                                    floors,
                                    budget.plus(planned.total()),
                                    null,
                                    targeted);
                }
                unspent = budget;
            }

            // What the plan did not spend, while a rung is still left after this month: only
            // possible when every rung left refuses roll-over. Measured on the month's own money,
            // so a planned extra nobody can take is "not needed", not money handed back.
            for (Money given : paid) {
                unspent = unspent.minus(given);
            }

            for (int rung = 0; rung < count; rung++) {
                if (!owed.get(rung).isPositive()) {
                    continue;
                }
                Money pays = plannedPaid == null ? paid.get(rung) : plannedPaid.get(rung);
                Money added = pays.minus(paid.get(rung));
                ProjectionMonth row =
                        ProjectionMonth.of(
                                monthNumber,
                                month,
                                owed.get(rung),
                                pays,
                                interest.get(rung),
                                added.isPositive() ? added : Money.zero(currency));
                rows.get(rung).add(row);
                interestPaid.set(rung, interestPaid.get(rung).plus(interest.get(rung)));
                owed.set(rung, row.balanceAfter());
                if (row.clearsTheDebt()) {
                    payoffMonths.set(rung, month);
                }
            }
            // From the first month money goes unspent while a rung is left; the amount is the next
            // month's, the first whole month of it.
            if (returned == null && monthNumber > 1 && unspent.isPositive()) {
                boolean anyLeft = false;
                for (Money balance : owed) {
                    anyLeft |= balance.isPositive();
                }
                if (returnedFrom != null) {
                    returned = new PayoffProjection.Returned(returnedFrom, unspent);
                } else if (anyLeft) {
                    returnedFrom = month;
                }
            }
        }

        return assemble(
                order,
                interestPaid,
                payoffMonths,
                rows,
                standing,
                standingFloors,
                returned,
                currency);
    }

    /**
     * One month's allocation of {@code budget}: every active rung its minimum first, capped at what
     * it owes; then whatever is left down the ladder from the top.
     *
     * <p>With the whole monthly amount as the budget this is exactly the roll-down: the amount is
     * at least the sum of the minimums, so every floor is met, and a cleared rung's minimum is
     * still in the budget to flow down. In month 1 the budget can be smaller, because part of the
     * month is already paid. <b>A minimum is still met</b> — it is owed whatever was paid to
     * another debt — and only the extra goes: overpaying one debt this month never plans another's
     * minimum away, and never plans a negative payment.
     *
     * @param floors each rung's own payment this month: its minimum, or what its bill pays, plus
     *     its own extra
     * @param deductions what each rung has already had this month, off its floor; null for none
     * @param targeted what each rung's own planned extras add to it, or null for none (ADR-0057)
     *     <p>A rung that takes no roll-over is paid its floor and nothing more: what is left skips
     *     it to the next rung, and is left unspent when no rung takes it.
     */
    private static List<Money> allocate(
            List<LadderDebt> order,
            List<Money> owed,
            List<Money> due,
            List<Money> floors,
            Money budget,
            List<Money> deductions,
            List<Money> targeted) {
        int count = owed.size();
        Currency currency = budget.currency();
        List<Money> paid = new ArrayList<>(count);
        Money left = budget;
        for (int rung = 0; rung < count; rung++) {
            if (!owed.get(rung).isPositive()) {
                paid.add(Money.zero(currency));
                continue;
            }
            Money minimum = floors.get(rung);
            if (deductions != null) {
                minimum = minimum.minus(deductions.get(rung));
            }
            Money floor = smaller(atLeastZero(minimum), due.get(rung));
            paid.add(floor);
            left = left.minus(floor);
        }
        if (targeted != null) {
            // A debt's planned extra is added to that debt's own payment, up to what it still
            // owes. What it cannot take, and the whole of a row whose debt has cleared, stays in
            // `left` and rolls down below like freed money. Such a debt may refuse roll-over: the
            // household named it.
            for (int rung = 0; rung < count && left.isPositive(); rung++) {
                if (!owed.get(rung).isPositive() || !targeted.get(rung).isPositive()) {
                    continue;
                }
                Money room = due.get(rung).minus(paid.get(rung));
                if (!room.isPositive()) {
                    continue;
                }
                Money given = smaller(smaller(room, targeted.get(rung)), left);
                paid.set(rung, paid.get(rung).plus(given));
                left = left.minus(given);
            }
        }
        for (int rung = 0; rung < count && left.isPositive(); rung++) {
            if (!owed.get(rung).isPositive() || !order.get(rung).takesRollOver()) {
                continue;
            }
            Money room = due.get(rung).minus(paid.get(rung));
            if (!room.isPositive()) {
                continue;
            }
            Money given = smaller(room, left);
            paid.set(rung, paid.get(rung).plus(given));
            left = left.minus(given);
        }
        return paid;
    }

    private static Money smaller(Money a, Money b) {
        return a.compareTo(b) <= 0 ? a : b;
    }

    private static Money atLeastZero(Money money) {
        return money.isNegative() ? Money.zero(money.currency()) : money;
    }

    private PayoffProjection assemble(
            List<LadderDebt> order,
            List<Money> interestPaid,
            List<YearMonth> payoffMonths,
            List<List<ProjectionMonth>> rows,
            List<Money> standing,
            List<Money> standingFloors,
            PayoffProjection.Returned returned,
            Currency currency) {
        List<PayoffProjection.Rung> rungs = new ArrayList<>(order.size());
        Money totalInterest = Money.zero(currency);
        YearMonth debtFree = null;
        boolean everyDebtClears = true;
        for (int rung = 0; rung < order.size(); rung++) {
            LadderDebt debt = order.get(rung);
            List<ProjectionMonth> months = rows.get(rung);
            Money minimum = debt.minimumPayment();
            // The standing allocation, read off month 1 before anything already paid this month
            // is counted: what the debt is paying every month. Rung 1's extra is the surplus;
            // every other rung's is zero, apart from what the debt pays of its own (ADR-0047).
            Money extra = standing.get(rung).minus(minimum);
            // The plan's share alone: what the standing allocation gives beyond the debt's own
            // payment, which a debt's own projection adds to its own payment every month.
            Money planExtra = standing.get(rung).minus(standingFloors.get(rung));
            YearMonth payoffMonth = payoffMonths.get(rung);
            rungs.add(
                    new PayoffProjection.Rung(
                            rung + 1,
                            debt,
                            minimum,
                            extra,
                            planExtra.isPositive() ? planExtra : Money.zero(currency),
                            payoffMonth,
                            interestPaid.get(rung),
                            months,
                            rollOver(order, payoffMonths, rows, rung)));
            totalInterest = totalInterest.plus(interestPaid.get(rung));
            if (payoffMonth == null) {
                everyDebtClears = false;
            } else if (debtFree == null || payoffMonth.isAfter(debtFree)) {
                debtFree = payoffMonth;
            }
        }
        YearMonth firstWin = payoffMonths.get(0);
        return new PayoffProjection.Ranked(
                rungs, everyDebtClears ? debtFree : null, firstWin, totalInterest, returned);
    }

    /**
     * When the plan's money starts rolling onto {@code rung}, or null: for the first rung that
     * takes roll-over, which has the extra from month 1; for a rung that takes none; where a rung
     * above it never clears; and where it clears before the money reaches it.
     *
     * <p>From the month the last rung above it that takes roll-over clears. The amount is the
     * rung's payment in the month after, or in that month if it clears then, read off its own rows.
     */
    private static PayoffProjection.RollOver rollOver(
            List<LadderDebt> order,
            List<YearMonth> payoffMonths,
            List<List<ProjectionMonth>> rows,
            int rung) {
        LadderDebt debt = order.get(rung);
        if (!debt.takesRollOver()) {
            return null;
        }
        int lastAbove = -1;
        for (int above = 0; above < rung; above++) {
            if (!order.get(above).takesRollOver()) {
                continue;
            }
            YearMonth clears = payoffMonths.get(above);
            if (clears == null) {
                return null;
            }
            if (lastAbove < 0 || !clears.isBefore(payoffMonths.get(lastAbove))) {
                lastAbove = above;
            }
        }
        if (lastAbove < 0) {
            return null;
        }
        YearMonth from = payoffMonths.get(lastAbove);
        List<ProjectionMonth> own = rows.get(rung);
        ProjectionMonth row = null;
        for (ProjectionMonth candidate : own) {
            if (candidate.month().equals(from.plusMonths(1))) {
                row = candidate;
            }
        }
        if (row == null) {
            for (ProjectionMonth candidate : own) {
                if (candidate.month().equals(from)) {
                    row = candidate;
                }
            }
        }
        if (row == null) {
            // It cleared before any of it reached it.
            return null;
        }
        Money ownPayment = debt.ownIn(row.month()).paymentIn(row.month());
        // A planned extra is one month's money, not the roll-over the sentence describes.
        Money regular = row.amount().minus(row.plannedExtra());
        Money rolledIn = regular.minus(ownPayment);
        return new PayoffProjection.RollOver(
                from,
                order.get(lastAbove).id(),
                order.get(lastAbove).name(),
                regular,
                ownPayment,
                rolledIn.isNegative() ? Money.zero(rolledIn.currency()) : rolledIn);
    }
}
