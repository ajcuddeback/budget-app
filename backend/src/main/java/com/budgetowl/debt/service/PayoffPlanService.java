package com.budgetowl.debt.service;

import com.budgetowl.common.AmountText;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.domain.DebtType;
import com.budgetowl.debt.domain.PayoffPlan;
import com.budgetowl.debt.domain.PayoffPlanSnapshot;
import com.budgetowl.debt.persistence.DebtRepository;
import com.budgetowl.debt.persistence.PayoffPlanRepository;
import com.budgetowl.debt.persistence.PayoffPlanSnapshotRepository;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Currency;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The payoff plan: an order, an allocation, and when the household is free.
 *
 * <p>Scoping and roles work as everywhere else — membership resolved first, every repository call
 * given that household's id, a {@code VIEWER} never writes. There is exactly one plan per household
 * (ADR-0026), which is why the route is singular and why the household is the key.
 *
 * <p>Four rules are specific to this service:
 *
 * <ul>
 *   <li><b>Both named strategies are computed on every read</b>, whichever is selected. The
 *       comparison card is a product requirement rather than a view of the selection, and the
 *       designs refuse to pick: <em>"Avalanche costs $780 less. Snowball clears the Visa three
 *       months sooner. Either is a good answer."</em>
 *   <li><b>Nothing derived is stored.</b> The order, the allocation, the payoff months and the
 *       totals are projected from the plan's two figures and the debts, every time.
 *   <li><b>A snapshot is written when the plan changes</b>, and never otherwise. It cannot be
 *       backfilled, so without it <em>"4 months earlier than last month's plan"</em> has nothing to
 *       compare against.
 *   <li><b>The chart series is bounded independently of the solver's iteration cap</b>
 *       (docs/features/debt-plan.md, Security considerations). The projection may iterate 600
 *       months internally; the response carries at most {@link #MAXIMUM_SERIES_POINTS} points per
 *       strategy per currency.
 * </ul>
 *
 * <p><b>Nothing here logs an amount.</b> The plan is a statement of disposable income.
 */
@Service
public class PayoffPlanService {

    /**
     * Points in one chart line, however many months the plan runs.
     *
     * <p>A threat-model control, not a display preference: two strategies × every debt × up to 600
     * months is a response a single cheap {@code GET} can ask for. Beyond this the line is thinned
     * — every {@code n}th month, with the first and last always kept — so a fifty-year plan is a
     * readable line rather than six hundred points nobody plots.
     */
    public static final int MAXIMUM_SERIES_POINTS = 60;

    /** The largest total {@code payoff_plans.monthly_amount}, a {@code numeric(19,4)}, holds. */
    private static final BigDecimal LARGEST_TOTAL = new BigDecimal("999999999999999.9999");

    private static final Logger log = LoggerFactory.getLogger(PayoffPlanService.class);

    private final MembershipService memberships;
    private final PayoffPlanRepository plans;
    private final PayoffPlanSnapshotRepository snapshots;
    private final DebtRepository debts;
    private final DebtBalanceService balances;
    private final PayoffLadder ladder;
    private final DebtLocks locks;
    private final PlannedExtraLedger ledger;

    public PayoffPlanService(
            MembershipService memberships,
            PayoffPlanRepository plans,
            PayoffPlanSnapshotRepository snapshots,
            DebtRepository debts,
            DebtBalanceService balances,
            PayoffLadder ladder,
            DebtLocks locks,
            PlannedExtraLedger ledger) {
        this.memberships = memberships;
        this.plans = plans;
        this.snapshots = snapshots;
        this.debts = debts;
        this.balances = balances;
        this.ladder = ladder;
        this.locks = locks;
        this.ledger = ledger;
    }

    /** The plan as it stands. A {@code VIEWER} may read this, as it may read everything. */
    @Transactional(readOnly = true)
    public PlanView plan(UUID actorId) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        Household household = membership.household();
        PayoffPlan plan = plans.findByHouseholdId(household.id()).orElse(null);
        return view(
                household,
                plan,
                strategyOf(plan),
                extraOf(plan, household.baseCurrency()),
                balances.factsFor(household.id(), false),
                ledger.book(household.id(), firstMonth()));
    }

    /**
     * The what-if: <em>"what would £50 more a month buy me?"</em>
     *
     * <p><b>Computed, never stored.</b> It is a {@code GET} with query parameters and it writes
     * nothing — not the amount it was asked about, not a snapshot, not an audit row.
     *
     * @param strategy null to keep the selected one
     * @param monthlyAmount a total, minimums included, as a client that predates the extra sends
     *     it; read as {@link #requestedExtra} says. Null to keep the plan's
     * @param extraAmount the extra on top of the minimums, or null to keep the plan's. At most one
     *     of the two
     */
    @Transactional(readOnly = true)
    public PlanView projection(
            UUID actorId, String strategy, String monthlyAmount, String extraAmount) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        Household household = membership.household();
        PayoffPlan plan = plans.findByHouseholdId(household.id()).orElse(null);
        Currency currency = household.baseCurrency();
        List<DebtFacts> facts = balances.factsFor(household.id(), false);
        Money extra =
                requestedExtra(
                                currency,
                                monthlyAmount,
                                extraAmount,
                                baseMinimums(facts, currency).plus(freedIn(plan, facts, currency)))
                        .orElseGet(() -> extraOf(plan, currency));
        return view(
                household,
                plan,
                strategy == null ? strategyOf(plan) : strategyNamed(strategy),
                extra,
                facts,
                ledger.book(household.id(), firstMonth()));
    }

    /**
     * Sets the strategy, the extra and the custom order.
     *
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}. <b>Setting a strategy
     *     is a write</b>, even though it stores two values
     * @throws ConflictException {@code stale-version}
     * @throws NotFoundException if the custom order names a debt that is not this household's
     */
    @Transactional
    public PlanView update(UUID actorId, PlanChanges changes) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        Currency currency = household.baseCurrency();
        List<DebtFacts> current = balances.factsFor(household.id(), false);
        PayoffPlan existing = plans.findByHouseholdId(household.id()).orElse(null);
        Money committed =
                baseMinimums(current, currency).plus(freedIn(existing, current, currency));

        PayoffPlan plan =
                existing != null
                        ? existing
                        : PayoffPlan.of(
                                household,
                                PayoffStrategy.AVALANCHE.name(),
                                committed,
                                balances.now());
        requireCurrentVersion(plan.version(), changes.version());

        PayoffStrategy before = strategyNamed(plan.strategy());
        Money extraBefore = plan.extraAmount(currency);
        if (changes.strategy() != null) {
            plan.attackIn(strategyNamed(changes.strategy()).name());
        }
        Money extra =
                requestedExtra(currency, changes.monthlyAmount(), changes.extraAmount(), committed)
                        // Minimums can have grown since the extra was stored, so a PUT that only
                        // changes the strategy or the order still has to fit the total it writes.
                        .orElseGet(() -> requireStorable(extraBefore, committed, "extraAmount"));
        plan.commit(extra, committed);
        boolean orderChanged = applyCustomOrder(household.id(), changes.customOrder());
        // Read again so the view projects the order just written.
        List<DebtFacts> facts = balances.factsFor(household.id(), false);
        boolean changed =
                orderChanged
                        || before != strategyNamed(plan.strategy())
                        || !extraBefore.equals(plan.extraAmount(currency));

        // saveAndFlush, not save: @Version is bumped at flush, and flush would otherwise happen at
        // commit — AFTER the view is built. The response would carry the version the caller already
        // had, and its next PUT would be refused as stale (AdminService documents the same trap).
        PayoffPlan saved = plans.saveAndFlush(plan);
        PlanView view =
                view(
                        household,
                        saved,
                        strategyNamed(saved.strategy()),
                        saved.extraAmount(currency),
                        facts,
                        ledger.book(household.id(), firstMonth()));

        if (changed) {
            // Only on a real change. A snapshot per no-op PUT would fill the table with rows that
            // compare a plan to itself — and ux_payoff_plan_snapshots_household_taken_at_currency
            // exists to stop a retry writing two answers to "what did the plan say last time".
            takeSnapshot(household, saved.strategy(), view, PayoffPlanSnapshot.Cause.PLAN);
        }
        log.info(
                "debt plan updated householdId={} byUserId={} strategy={} changed={}",
                household.id(),
                actorId,
                saved.strategy(),
                changed);
        return view;
    }

    /**
     * What the plan allocates to each debt, under the selected strategy.
     *
     * <p>The source of the third label in the terms panel — <em>from your plan</em> — and of the
     * rung and the "paying" column in the debt list. {@code DebtService} calls this with the
     * household it has already resolved from the caller's membership and the facts it has already
     * derived, so one request does not resolve the household twice or derive the same balances
     * twice.
     */
    @Transactional(readOnly = true)
    public Map<UUID, PlanAllocation> allocationsFor(Household household, List<DebtFacts> facts) {
        return allocationsFor(household, facts, ledger.book(household.id(), firstMonth()));
    }

    /**
     * What the plan can still pay each debt, and the base currency's ladder as a whole, in {@code
     * month} without overpaying it (opening + interest − what the plan already pays), with every
     * planned extra except {@code excludedRowId} (#128). Past the debt's payoff month it is zero.
     *
     * @param facts the household's non-archived debts, as the caller derived them
     * @param excludedRowId the planned extra being written, or null
     * @return with the pool's target in {@code month} (#134): null when no rung owes then
     */
    @Transactional(readOnly = true)
    public OwedAtStart owedAtStart(
            Household household, List<DebtFacts> facts, YearMonth month, UUID excludedRowId) {
        PlannedExtraBook book = ledger.book(household.id(), firstMonth()).without(excludedRowId);
        Projected projected = projected(household, facts, book);
        Map<UUID, PlanAllocation> allocations = projected.allocations();
        Currency base = household.baseCurrency();
        Map<UUID, Money> byDebt = new LinkedHashMap<>();
        Map<UUID, MonthFigures> figures = new LinkedHashMap<>();
        Money baseTotal = Money.zero(base);
        for (DebtFacts debt : facts) {
            if (debt.debt().isArchived()) {
                continue;
            }
            Currency currency = debt.debt().currency();
            Money owed = Money.zero(currency);
            PlanAllocation allocation = allocations.get(debt.id());
            if (allocation != null) {
                owed = owedAt(allocation.months(), month, currency);
                MonthFigures row = figuresAt(allocation.months(), month);
                if (row != null) {
                    figures.put(debt.id(), row);
                }
            } else if (debt.isInThePlan()) {
                // Ranked but not projected: nothing says it clears, so it still owes today's.
                owed = debt.balance();
            }
            byDebt.put(debt.id(), owed);
            if (currency.equals(base)) {
                baseTotal = baseTotal.plus(owed);
            }
        }
        // The target a new extra would pay: the first rung still owing after the plan's payments,
        // not the first owing at the start, which in its payoff month would cap the extra at 0.
        return new OwedAtStart(
                Map.copyOf(byDebt),
                baseTotal,
                projected.pool().firstStillOwing(byDebt),
                Map.copyOf(figures));
    }

    /** What the plan can still pay the debts in a month before overpaying them. */
    public record OwedAtStart(
            Map<UUID, Money> byDebt,
            Money baseTotal,
            PlannedExtraView.Target poolTarget,
            Map<UUID, MonthFigures> figures) {

        /** Redacted: no amounts in logs. */
        @Override
        public String toString() {
            return "OwedAtStart[debts=" + byDebt.size() + "]";
        }
    }

    /**
     * How the plan reaches a debt's figure in a month (owner, 0.6.11): what it owes at the start,
     * that month's interest, what the plan pays it (minimum or regular payment, its share of the
     * regular extra and rolled-over money) and the other planned extras. Owed at the start plus
     * interest, less both payments, is what is still owed: the most an extra can be.
     */
    public record MonthFigures(
            Money opening, Money interest, Money planPayment, Money otherExtras) {

        /** Redacted: no amounts in logs. */
        @Override
        public String toString() {
            return "MonthFigures[]";
        }
    }

    /** The month's row as {@link MonthFigures}, or null when the plan has no row that month. */
    private static MonthFigures figuresAt(List<ProjectionMonth> rows, YearMonth month) {
        for (ProjectionMonth row : rows) {
            if (row.month().equals(month)) {
                return new MonthFigures(
                        row.balance(),
                        row.interest(),
                        row.amount().minus(row.plannedExtra()),
                        row.plannedExtra());
            }
        }
        return null;
    }

    /**
     * What more the plan could pay the debt in {@code month} before it is overpaid: the opening
     * balance plus that month's interest, less everything the plan already pays it then. That is
     * the closing balance of the month's row, floored at zero. A month with no row is one the debt
     * has cleared before.
     */
    private static Money owedAt(List<ProjectionMonth> rows, YearMonth month, Currency currency) {
        ProjectionMonth last = null;
        for (ProjectionMonth row : rows) {
            if (row.month().equals(month)) {
                return row.balance().plus(row.interest()).minus(row.amount()).isPositive()
                        ? row.balance().plus(row.interest()).minus(row.amount())
                        : Money.zero(currency);
            }
            last = row;
        }
        // Beyond the rows: cleared (zero), or the plan stopped at its cap still owing.
        return last != null && last.balanceAfter().isPositive()
                ? last.balanceAfter()
                : Money.zero(currency);
    }

    private Map<UUID, PlanAllocation> allocationsFor(
            Household household, List<DebtFacts> facts, PlannedExtraBook book) {
        return projected(household, facts, book).allocations();
    }

    /** What the plan allocates to each debt, and where its pool rows pay in each month (#134). */
    private record Projected(Map<UUID, PlanAllocation> allocations, PoolTargets pool) {}

    private Projected projected(Household household, List<DebtFacts> facts, PlannedExtraBook book) {
        PlanRow plan = plans.findByHouseholdId(household.id()).map(PlanRow::of).orElse(null);
        return projected(plan, household.baseCurrency(), facts, book);
    }

    private Projected projected(
            PlanRow plan, Currency base, List<DebtFacts> facts, PlannedExtraBook book) {
        PayoffStrategy strategy = strategyOf(plan);
        Map<UUID, PlanAllocation> allocations = new HashMap<>();
        PoolTargets pool = PoolTargets.NONE;
        for (Map.Entry<Currency, List<DebtFacts>> group : groupByCurrency(facts).entrySet()) {
            PayoffProjection projection =
                    projectGroup(
                            strategy, plan, base, group.getKey(), group.getValue(), facts, book);
            if (projection instanceof PayoffProjection.Ranked ranked) {
                if (group.getKey().equals(base)) {
                    pool = PoolTargets.of(ranked);
                }
                for (PayoffProjection.Rung rung : ranked.rungs()) {
                    allocations.put(
                            rung.debt().id(),
                            new PlanAllocation(
                                    rung.rung(),
                                    rung.minimum(),
                                    rung.extra(),
                                    rung.planExtra(),
                                    rung.payoffMonth(),
                                    rung.totalInterest(),
                                    rung.months(),
                                    rung.rollOver()));
                }
            }
        }
        return new Projected(Map.copyOf(allocations), pool);
    }

    /** One currency's ladder, from the book's month: the projection every plan figure reads. */
    private PayoffProjection projectGroup(
            PayoffStrategy strategy,
            PlanRow plan,
            Currency base,
            Currency currency,
            List<DebtFacts> inCurrency,
            List<DebtFacts> facts,
            PlannedExtraBook book) {
        return ladder.project(
                strategy,
                groupAmount(plan, base, currency, inCurrency, facts),
                ladderDebts(inCurrency, book),
                book.current(),
                paidOutsideTheLadder(facts, currency, book),
                plannedFor(book, base, currency, facts, inCurrency));
    }

    /**
     * When the plan clears each base-currency debt it ranks, from the same projection {@code
     * /debt-plan} draws, over inputs already loaded (ADR-0081). It reads no repository.
     *
     * @param plan the plan row, or null for a household with none (planned at its minimums)
     */
    public PlanPayoffs payoffsFor(
            PlanRow plan, Currency base, List<DebtFacts> facts, PlannedExtraBook book) {
        List<DebtFacts> inBase = groupByCurrency(facts).get(base);
        if (inBase == null) {
            return PlanPayoffs.NONE;
        }
        PayoffProjection projection =
                projectGroup(strategyOf(plan), plan, base, base, inBase, facts, book);
        if (!(projection instanceof PayoffProjection.Ranked ranked)) {
            return PlanPayoffs.NONE;
        }
        Map<UUID, YearMonth> months = new HashMap<>();
        for (PayoffProjection.Rung rung : ranked.rungs()) {
            if (rung.payoffMonth() != null) {
                months.put(rung.debt().id(), rung.payoffMonth());
            }
        }
        return new PlanPayoffs(months, ranked.debtFreeMonth());
    }

    /**
     * Where <b>Let the plan decide</b> pays in each month (#134), from the plan's own projection
     * with the household's planned extras: the first rung that takes roll-over and still owes after
     * the plan's own payments that month, where a saved row's money lands (#146). Derived on every
     * read and never stored.
     *
     * @param plan the plan row, or null for a household with none
     * @param facts the household's debts, as the caller derived them
     * @return a function from a month to its target, null when no rung owes then
     */
    public java.util.function.Function<YearMonth, PlannedExtraView.Target> poolTargets(
            PlanRow plan, Currency base, List<DebtFacts> facts, PlannedExtraBook book) {
        PoolTargets pool = projected(plan, base, facts, book).pool();
        return pool::landsIn;
    }

    /** The same over the household's own plan row. */
    @Transactional(readOnly = true)
    public java.util.function.Function<YearMonth, PlannedExtraView.Target> poolTargets(
            Household household, List<DebtFacts> facts, PlannedExtraBook book) {
        return projected(household, facts, book).pool()::landsIn;
    }

    /**
     * What the plan puts towards debt beyond the minimums in {@code month}, in the base currency:
     * the household's extra, the minimums its paid-off debts freed, and each debt's own regular
     * extra. Over a plan row already loaded, the compute half the planner shares (ADR-0061); it
     * reads no repository.
     *
     * <p>For the Bills &amp; Income summary, which takes it off {@code left} (ADR-0052). A freed
     * minimum is in it because the summary no longer counts that debt's minimum, and only while a
     * base-currency debt is still ranked to receive it, as the plan itself counts it.
     *
     * <p><b>A debt the plan clears before {@code month}</b> ({@code payoffs}, ADR-0081) has no
     * minimum in that month, and what it paid of its own rolls on to the next rung, as the ladder
     * rolls it: its own payment in the month, its bill's payments toward the loan and its own
     * extra. So the month's debt money is the plan's until no ranked debt that takes roll-over
     * still owes; then the plan spends neither its extra nor what was freed, and that money is back
     * in What's left.
     *
     * @param facts the household's debts, as the caller already derived them
     * @return empty with no plan row and nothing the plan rolls on
     */
    public Optional<Money> extraFor(
            PlanRow plan,
            Currency base,
            List<DebtFacts> facts,
            YearMonth month,
            PlanPayoffs payoffs) {
        Money own = Money.zero(base);
        Money rolledOn = Money.zero(base);
        boolean anyRanked = false;
        boolean anyTakesIt = false;
        boolean anyCleared = false;
        for (DebtFacts debt : facts) {
            if (!debt.isInThePlan() || !debt.debt().currency().equals(base)) {
                continue;
            }
            OwnPayments payments = debt.monthly().ownIn(month);
            if (payoffs.clearedBefore(debt.id(), month)) {
                anyCleared = true;
                rolledOn = rolledOn.plus(payments.paymentIn(month));
                continue;
            }
            own = own.plus(payments.extraPerMonth());
            anyRanked = true;
            anyTakesIt |= !debt.debt().noRollOver();
        }
        // A household with no ranked debt at all keeps its plan's extra committed, as it always
        // did; one whose debts the plan has cleared by this month has nothing left to pay.
        boolean spends = anyTakesIt || !(anyRanked || anyCleared);
        Optional<Money> planned = Optional.empty();
        if (spends && plan != null) {
            planned =
                    Optional.of(
                            plan.extraAmount(base)
                                    .plus(freedSince(plan.freedSince(), facts, base, month))
                                    .plus(rolledOn));
        } else if (spends && rolledOn.isPositive()) {
            planned = Optional.of(rolledOn);
        }
        // A debt's own regular extra is paid outside any bill whether or not there is a plan row
        // (ADR-0047), so it is reported beside `left` as the plan's extra is.
        if (planned.isEmpty()) {
            return own.isPositive() ? Optional.of(own) : Optional.empty();
        }
        return Optional.of(planned.get().plus(own));
    }

    /**
     * The selected strategy's name, with no projection computed.
     *
     * <p>The debt list needs the label — <em>"Avalanche order"</em> — and nothing else from the
     * plan, and computing both strategies to read one string would make the cheapest read on the
     * page the most expensive query behind it.
     */
    @Transactional(readOnly = true)
    public String selectedStrategyFor(UUID householdId) {
        return strategyOf(plans.findByHouseholdId(householdId).orElse(null)).name();
    }

    /** The household's plan row, for the load half of the debt term (ADR-0061). */
    @Transactional(readOnly = true)
    public Optional<PayoffPlan> planOf(UUID householdId) {
        return plans.findByHouseholdId(householdId);
    }

    /** Whether the household has set a plan at all. A {@code VIEWER} may read this. */
    @Transactional(readOnly = true)
    public boolean hasPlan(UUID actorId) {
        Household household = memberships.requireMembership(actorId).household();
        return plans.findByHouseholdId(household.id()).isPresent();
    }

    /**
     * What a one-off payment against one base-currency debt would do to its payoff month and to the
     * debt-free month, under the selected strategy — <b>computed, never stored</b>.
     *
     * <p>For the weekly check-in's debt choice (<em>"Moves Visa •8823 from Apr 2027 to Mar
     * 2027"</em>). The caller passes the balance the payment would leave, which it takes from
     * {@link DebtPaymentService#preview} — the real write path's split, discarded — so this cannot
     * disagree with what recording the payment then reports. The ladder is the one every other
     * projection uses.
     *
     * @param balanceAfter what the debt would owe after the payment, in its currency
     * @param booksTheMonth the payment would carry this month's interest — it is the first in the
     *     month (ADR-0043) — so the projection after it must not charge this month's interest
     *     again. Without this, a surplus that is the month's first payment is charged a month of
     *     interest by the split and a second by the plan, and paying more moves the payoff later
     * @return the months, each null where a ladder does not clear or the debt is not in it
     */
    @Transactional(readOnly = true)
    public OneOffPayoff oneOffPayment(
            UUID actorId, UUID debtId, Money balanceAfter, boolean booksTheMonth) {
        Household household = memberships.requireMembership(actorId).household();
        Currency base = household.baseCurrency();
        PayoffPlan plan = plans.findByHouseholdId(household.id()).orElse(null);
        PayoffStrategy strategy = strategyOf(plan);
        List<DebtFacts> all = balances.factsFor(household.id(), false);
        List<DebtFacts> now = new ArrayList<>();
        for (DebtFacts facts : all) {
            if (facts.isInThePlan() && facts.debt().currency().equals(base)) {
                now.add(facts);
            }
        }
        if (now.isEmpty()) {
            return new OneOffPayoff(null, null, null, null);
        }
        PlannedExtraBook book = ledger.book(household.id(), firstMonth());
        Money outside = paidOutsideTheLadder(all, base, book);
        Money outsideWith = outside;
        List<DebtFacts> with = new ArrayList<>(now.size());
        for (DebtFacts facts : now) {
            if (!facts.id().equals(debtId)) {
                with.add(facts);
            } else if (balanceAfter.isPositive()) {
                with.add(facts.afterCheckInPayment(balanceAfter, booksTheMonth));
            } else {
                // Cleared by the payment, so it leaves the ladder — but what was already paid
                // towards it this month was still spent this month.
                outsideWith = outsideWith.plus(firstMonthOf(facts, book).alreadyPaid());
            }
        }
        Money amount = groupAmount(plan, base, base, now, all);
        PayoffProjection before =
                ladder.project(
                        strategy,
                        amount,
                        ladderDebts(now, book),
                        firstMonth(),
                        outside,
                        plannedFor(book, base, base, all, now));
        PayoffProjection after =
                with.isEmpty()
                        ? null
                        : ladder.project(
                                strategy,
                                amount,
                                ladderDebts(with, book),
                                firstMonth(),
                                outsideWith,
                                plannedFor(book, base, base, all, with));
        boolean clearedByIt = with.size() < now.size();
        return new OneOffPayoff(
                payoffMonthOf(before, debtId),
                clearedByIt ? firstMonth() : payoffMonthOf(after, debtId),
                debtFreeMonthOf(before),
                after == null ? firstMonth() : debtFreeMonthOf(after));
    }

    /** The months a one-off payment moves. Months, never days: payoff dates are months. */
    public record OneOffPayoff(
            YearMonth payoffMonthNow,
            YearMonth payoffMonthWith,
            YearMonth debtFreeMonthNow,
            YearMonth debtFreeMonthWith) {}

    private static YearMonth payoffMonthOf(PayoffProjection projection, UUID debtId) {
        if (projection instanceof PayoffProjection.Ranked ranked) {
            for (PayoffProjection.Rung rung : ranked.rungs()) {
                if (rung.debt().id().equals(debtId)) {
                    return rung.payoffMonth();
                }
            }
        }
        return null;
    }

    private static YearMonth debtFreeMonthOf(PayoffProjection projection) {
        return projection instanceof PayoffProjection.Ranked ranked ? ranked.debtFreeMonth() : null;
    }

    // ------------------------------------------------------------------------------- internals

    /**
     * @param plan the row, or null for a household that has none
     * @param extra on top of the minimums, in the base currency. The plan's monthly total is the
     *     base currency's minimums, plus what its paid-off debts freed, plus this, worked out here
     *     and never stored as truth
     */
    private PlanView view(
            Household household,
            PayoffPlan plan,
            PayoffStrategy strategy,
            Money extra,
            List<DebtFacts> facts,
            PlannedExtraBook book) {
        Currency base = household.baseCurrency();
        Map<Currency, List<DebtFacts>> grouped = groupByCurrency(facts);
        Map<Currency, Map<YearMonth, Money>> plannedSpent = new HashMap<>();
        PoolTargets[] pool = {PoolTargets.NONE};

        List<PlanView.CurrencyGroup> groups = new ArrayList<>(grouped.size());
        Money minimumsInBase = Money.zero(base);
        Money freedInBase = Money.zero(base);
        List<PlanView.FreedMinimum> freedFrom = new ArrayList<>();
        List<PlanView.TypeGroup> typeGroups = new ArrayList<>();
        int ranked = 0;
        for (Map.Entry<Currency, List<DebtFacts>> entry : grouped.entrySet()) {
            Currency currency = entry.getKey();
            List<DebtFacts> inCurrency = entry.getValue();
            ranked += inCurrency.size();
            Money minimums = totalMinimums(inCurrency);
            List<DebtFacts> freedBy = freedBy(plan, facts, currency);
            Money freed = minimumsOf(freedBy, currency);
            boolean planCurrency = currency.equals(base);
            if (planCurrency) {
                minimumsInBase = minimums;
                freedInBase = freed;
                for (DebtFacts debt : freedBy) {
                    freedFrom.add(
                            new PlanView.FreedMinimum(
                                    debt.id(), debt.debt().name(), freedBy(debt)));
                }
            }
            groups.add(
                    group(
                            strategy,
                            base,
                            currency,
                            planCurrency,
                            freed.plus(planCurrency ? extra : Money.zero(currency)),
                            minimums,
                            inCurrency,
                            facts,
                            book,
                            paidOutsideTheLadder(facts, currency, book),
                            typeGroups,
                            plannedSpent,
                            pool));
        }
        Set<String> rankedTypes = new HashSet<>();
        for (PlanView.TypeGroup group : typeGroups) {
            rankedTypes.add(group.type() + " " + group.currency());
        }
        typeGroups.addAll(clearedTypeGroups(facts, rankedTypes));
        return new PlanView(
                strategy.name(),
                minimumsInBase.plus(freedInBase).plus(extra),
                extra,
                minimumsInBase,
                freedInBase,
                freedFrom,
                ranked,
                List.copyOf(groups),
                plan == null ? 0L : plan.version(),
                sorted(typeGroups),
                upcomingPlannedExtras(household, facts, book, plannedSpent, pool[0]));
    }

    /**
     * @param surplus what the group pays beyond its minimums: the minimums its paid-off debts
     *     freed, and the plan's extra in the plan's own currency
     */
    private PlanView.CurrencyGroup group(
            PayoffStrategy strategy,
            Currency base,
            Currency currency,
            boolean planCurrency,
            Money surplus,
            Money minimums,
            List<DebtFacts> inCurrency,
            List<DebtFacts> allDebts,
            PlannedExtraBook book,
            Money paidOutside,
            List<PlanView.TypeGroup> typeGroupsOut,
            Map<Currency, Map<YearMonth, Money>> plannedSpentOut,
            PoolTargets[] poolOut) {
        Money amount = minimums.plus(surplus);
        List<LadderDebt> ladderDebts = ladderDebts(inCurrency, book);
        PlannedExtras planned = plannedFor(book, base, currency, allDebts, inCurrency);
        Map<UUID, DebtFacts> byId = new HashMap<>();
        for (DebtFacts facts : inCurrency) {
            byId.put(facts.id(), facts);
        }

        Map<PayoffStrategy, PayoffProjection> runs = new EnumMap<>(PayoffStrategy.class);
        for (PayoffStrategy candidate :
                List.of(PayoffStrategy.AVALANCHE, PayoffStrategy.SNOWBALL, strategy)) {
            runs.computeIfAbsent(
                    candidate,
                    named ->
                            ladder.project(
                                    named,
                                    amount,
                                    ladderDebts,
                                    firstMonth(),
                                    paidOutside,
                                    planned));
        }

        Money owed = Money.zero(currency);
        for (DebtFacts facts : inCurrency) {
            owed = owed.plus(facts.balance());
        }

        // "Each debt at its own minimum": every debt paid its minimum monthly, on its own, from its
        // next payment month, as its own projection and Gone by are. What interest saved compares
        // the plan against. A debt with no rate has none: at the 0% it is ranked at, both sides
        // would charge nothing and the saving would read as a confident $0.
        YearMonth first = firstMonth();
        Map<UUID, Projection> baselines = new HashMap<>();
        for (DebtFacts facts : inCurrency) {
            if (facts.aprDerivable()) {
                baselines.put(facts.id(), this.baseline(facts));
            }
        }
        Map<UUID, InterestSaved> saved = new HashMap<>();
        List<List<ProjectionMonth>> planRows = new ArrayList<>();
        if (runs.get(strategy) instanceof PayoffProjection.Ranked chosen) {
            for (PayoffProjection.Rung rung : chosen.rungs()) {
                UUID id = rung.debt().id();
                if (!baselines.containsKey(id)) {
                    saved.put(id, InterestSaved.rateUnknown());
                    continue;
                }
                saved.put(
                        id,
                        InterestSaved.of(
                                baselines.get(id), rung.totalInterest(), rung.payoffMonth()));
                planRows.add(rung.months());
            }
        }
        List<InterestSaved> everyDebt = new ArrayList<>();
        List<List<ProjectionMonth>> baselineRows = new ArrayList<>();
        for (DebtFacts facts : inCurrency) {
            // A debt the plan did not rank — it pays nothing at all — has no plan side.
            saved.computeIfAbsent(
                    facts.id(),
                    id ->
                            baselines.containsKey(id)
                                    ? InterestSaved.of(
                                            baselines.get(id), Money.zero(currency), null)
                                    : InterestSaved.rateUnknown());
            everyDebt.add(saved.get(facts.id()));
            if (baselines.get(facts.id()) instanceof Projection.Cleared cleared) {
                baselineRows.add(cleared.months());
            }
        }
        InterestSaved planSaved = InterestSaved.total(everyDebt, currency);
        // The debts with a rate, each side; one with no rate is left out of both, as of the total.
        PlanView.BeforeAfter beforeAfter =
                !baselines.isEmpty()
                                && baselineRows.size() == baselines.size()
                                && !planRows.isEmpty()
                        ? beforeAfter(first, baselineRows, planRows, currency)
                        : null;
        typeGroupsOut.addAll(typeGroups(runs.get(strategy), inCurrency, currency, saved));
        if (!planned.isEmpty() && runs.get(strategy) instanceof PayoffProjection.Ranked chosen) {
            plannedSpentOut.put(currency, plannedSpent(chosen));
            if (planCurrency) {
                poolOut[0] = PoolTargets.of(chosen);
            }
        }

        // The chart's comparison line, "No extra": the same order at the minimums alone, with no
        // plan extra and nothing a debt pays of its own; freed minimums still roll down. Only where
        // the plan pays more than that, since otherwise it is the plan itself.
        List<LadderDebt> atMinimums = new ArrayList<>(ladderDebts.size());
        boolean ownPayments = false;
        for (LadderDebt debt : ladderDebts) {
            ownPayments |= !debt.own().isMinimumOnly();
            atMinimums.add(
                    new LadderDebt(
                            debt.id(),
                            debt.name(),
                            debt.balance(),
                            debt.apr(),
                            debt.minimumPayment(),
                            debt.customOrder(),
                            debt.firstMonth(),
                            OwnPayments.minimumOnly(debt.minimumPayment()),
                            debt.takesRollOver()));
        }
        PlanView.StrategyProjection selected =
                projection(strategy, runs.get(strategy), byId, currency, saved);
        PlanView.StrategyProjection minimumsOnly =
                surplus.isPositive() || ownPayments || !planned.isEmpty()
                        ? projection(
                                strategy,
                                ladder.project(
                                        strategy, minimums, atMinimums, firstMonth(), paidOutside),
                                byId,
                                currency,
                                null)
                        : null;
        boolean bothClear =
                minimumsOnly != null
                        && selected.debtFreeMonth() != null
                        && minimumsOnly.debtFreeMonth() != null;

        return new PlanView.CurrencyGroup(
                currency.getCurrencyCode(),
                planCurrency,
                amount,
                minimums,
                surplus,
                owed,
                false,
                selected,
                projection(
                        PayoffStrategy.AVALANCHE,
                        runs.get(PayoffStrategy.AVALANCHE),
                        byId,
                        currency,
                        null),
                projection(
                        PayoffStrategy.SNOWBALL,
                        runs.get(PayoffStrategy.SNOWBALL),
                        byId,
                        currency,
                        null),
                minimumsOnly,
                bothClear
                        ? Math.toIntExact(
                                ChronoUnit.MONTHS.between(
                                        selected.debtFreeMonth(), minimumsOnly.debtFreeMonth()))
                        : null,
                bothClear ? minimumsOnly.totalInterest().minus(selected.totalInterest()) : null,
                planSaved,
                beforeAfter);
    }

    /**
     * The before-and-after lines: what is owed and the interest paid so far, each debt at its own
     * minimum against the plan, from the plan's month 1. Each line is bounded and thinned on its
     * own, as every chart line is.
     */
    private static PlanView.BeforeAfter beforeAfter(
            YearMonth first,
            List<List<ProjectionMonth>> baselineRows,
            List<List<ProjectionMonth>> planRows,
            Currency currency) {
        BalanceSeries.Series baselineBalance =
                BalanceSeries.of(
                        first,
                        InterestSaved.openings(first, baselineRows, currency),
                        MAXIMUM_SERIES_POINTS);
        BalanceSeries.Series planBalance =
                BalanceSeries.of(
                        first,
                        InterestSaved.openings(first, planRows, currency),
                        MAXIMUM_SERIES_POINTS);
        BalanceSeries.Series baselineInterest =
                BalanceSeries.of(
                        first,
                        InterestSaved.cumulativeInterest(first, baselineRows, currency),
                        MAXIMUM_SERIES_POINTS);
        BalanceSeries.Series planInterest =
                BalanceSeries.of(
                        first,
                        InterestSaved.cumulativeInterest(first, planRows, currency),
                        MAXIMUM_SERIES_POINTS);
        return new PlanView.BeforeAfter(
                baselineBalance.points(),
                planBalance.points(),
                baselineInterest.points(),
                planInterest.points(),
                Math.max(baselineBalance.stride(), planBalance.stride()));
    }

    /**
     * One strategy's answer, with the rungs only where a screen draws them.
     *
     * @param saved each rung's interest saved, for the selected strategy; null for the comparison
     *     projections, which carry their five figures and their line and no rungs: the table is
     *     drawn once
     */
    private PlanView.StrategyProjection projection(
            PayoffStrategy strategy,
            PayoffProjection projected,
            Map<UUID, DebtFacts> byId,
            Currency currency,
            Map<UUID, InterestSaved> saved) {
        boolean withRungs = saved != null;
        if (projected instanceof PayoffProjection.None none) {
            return new PlanView.StrategyProjection(
                    strategy.name(),
                    null,
                    null,
                    null,
                    none.reason().code(),
                    List.of(),
                    List.of(),
                    1,
                    null);
        }
        PayoffProjection.Ranked ranked = (PayoffProjection.Ranked) projected;
        List<PlanView.Rung> rungs = new ArrayList<>(ranked.rungs().size());
        if (withRungs) {
            for (PayoffProjection.Rung rung : ranked.rungs()) {
                DebtFacts facts = byId.get(rung.debt().id());
                Debt debt = facts.debt();
                rungs.add(
                        new PlanView.Rung(
                                rung.rung(),
                                debt.id(),
                                debt.name(),
                                debt.kind().name(),
                                debt.servicer().orElse(null),
                                facts.balance(),
                                facts.aprDerivable() ? facts.apr() : null,
                                facts.aprDerivable(),
                                rung.minimum(),
                                rung.extra(),
                                rung.monthlyAmount(),
                                rung.payoffMonth(),
                                rung.totalInterest(),
                                debt.type().name(),
                                saved.get(debt.id()),
                                debt.noRollOver(),
                                rung.rollOver()));
            }
        }
        BalanceSeries.Series series = series(ranked, currency);
        return new PlanView.StrategyProjection(
                strategy.name(),
                ranked.debtFreeMonth(),
                ranked.firstWinMonth(),
                ranked.totalInterest(),
                ranked.clearsEveryDebt() ? null : Projection.Reason.NEVER_CLEARS.code(),
                List.copyOf(rungs),
                series.points(),
                series.stride(),
                ranked.returned());
    }

    /**
     * The balance-to-zero line: what the household still owes at the start of each month, across
     * every debt in the currency.
     *
     * <p>Summed over the rungs, because the chart's headline is the plan's own total — <em>"$26,480
     * → $0 · 31 months on the current plan"</em> — and a rung that has already cleared contributes
     * nothing to a month rather than dropping out of the line. Bounded by {@link BalanceSeries},
     * independently of the solver's iteration cap.
     */
    private BalanceSeries.Series series(PayoffProjection.Ranked ranked, Currency currency) {
        return series(ranked.rungs(), currency);
    }

    /** The same line over some of the rungs: a type group's. */
    private static BalanceSeries.Series series(
            List<PayoffProjection.Rung> rungs, Currency currency) {
        int months = 0;
        for (PayoffProjection.Rung rung : rungs) {
            months = Math.max(months, rung.months().size());
        }
        if (months == 0) {
            return BalanceSeries.Series.empty();
        }
        List<Money> opening = new ArrayList<>(months + 1);
        for (int month = 1; month <= months; month++) {
            Money owed = Money.zero(currency);
            for (PayoffProjection.Rung rung : rungs) {
                List<ProjectionMonth> rows = rung.months();
                if (month <= rows.size()) {
                    owed = owed.plus(rows.get(month - 1).balance());
                }
            }
            opening.add(owed);
        }
        // Where the line lands: what is left after the last month any rung pays in, clamped. A
        // plan whose final payment overshoots has not left the household owing a negative amount.
        Money last = Money.zero(currency);
        YearMonth firstMonth = null;
        for (PayoffProjection.Rung rung : rungs) {
            List<ProjectionMonth> rows = rung.months();
            if (rows.isEmpty()) {
                continue;
            }
            firstMonth = firstMonth == null ? rows.get(0).month() : firstMonth;
            Money after = rows.get(rows.size() - 1).balanceAfter();
            if (after.isPositive()) {
                last = last.plus(after);
            }
        }
        opening.add(last);

        return BalanceSeries.of(firstMonth, opening, MAXIMUM_SERIES_POINTS);
    }

    /**
     * One group per debt type with a debt the plan ranks in this currency, read off the selected
     * strategy's ladder. Grouping changes no order and no payment: each group is the latest of its
     * own rungs' payoff months, and its line is the sum of its own rungs.
     */
    private static List<PlanView.TypeGroup> typeGroups(
            PayoffProjection projected,
            List<DebtFacts> inCurrency,
            Currency currency,
            Map<UUID, InterestSaved> saved) {
        Map<DebtType, List<DebtFacts>> byType = new EnumMap<>(DebtType.class);
        for (DebtFacts facts : inCurrency) {
            byType.computeIfAbsent(facts.debt().type(), type -> new ArrayList<>()).add(facts);
        }
        List<PlanView.TypeGroup> groups = new ArrayList<>(byType.size());
        for (Map.Entry<DebtType, List<DebtFacts>> entry : byType.entrySet()) {
            Set<UUID> ids = new HashSet<>();
            Money owed = Money.zero(currency);
            for (DebtFacts facts : entry.getValue()) {
                ids.add(facts.id());
                owed = owed.plus(facts.balance());
            }
            List<PayoffProjection.Rung> rungs = new ArrayList<>();
            if (projected instanceof PayoffProjection.Ranked ranked) {
                for (PayoffProjection.Rung rung : ranked.rungs()) {
                    if (ids.contains(rung.debt().id())) {
                        rungs.add(rung);
                    }
                }
            }
            YearMonth debtFree = null;
            boolean everyOneClears = !rungs.isEmpty();
            for (PayoffProjection.Rung rung : rungs) {
                if (rung.payoffMonth() == null) {
                    everyOneClears = false;
                } else if (debtFree == null || rung.payoffMonth().isAfter(debtFree)) {
                    debtFree = rung.payoffMonth();
                }
            }
            BalanceSeries.Series line = series(rungs, currency);
            List<InterestSaved> parts = new ArrayList<>(ids.size());
            for (UUID id : ids) {
                InterestSaved part = saved.get(id);
                parts.add(part != null ? part : InterestSaved.of(null, Money.zero(currency), null));
            }
            groups.add(
                    new PlanView.TypeGroup(
                            entry.getKey().name(),
                            currency.getCurrencyCode(),
                            entry.getValue().size(),
                            owed,
                            everyOneClears ? debtFree : null,
                            null,
                            everyOneClears ? null : Projection.Reason.NEVER_CLEARS.code(),
                            line.points(),
                            line.stride(),
                            InterestSaved.total(parts, currency)));
        }
        return groups;
    }

    /**
     * The types with nothing left in the plan, in a currency, that the household still has: each
     * says when its last debt was paid off. Archived debts are not the household's to show.
     */
    private static List<PlanView.TypeGroup> clearedTypeGroups(
            List<DebtFacts> facts, Set<String> rankedTypes) {
        Map<String, List<DebtFacts>> cleared = new LinkedHashMap<>();
        for (DebtFacts debt : facts) {
            String key = debt.debt().type().name() + " " + debt.debt().currency().getCurrencyCode();
            if (!debt.isInThePlan()
                    && !debt.debt().isArchived()
                    && debt.clearedAt().isPresent()
                    && !rankedTypes.contains(key)) {
                cleared.computeIfAbsent(key, ignored -> new ArrayList<>()).add(debt);
            }
        }
        List<PlanView.TypeGroup> groups = new ArrayList<>(cleared.size());
        for (List<DebtFacts> debts : cleared.values()) {
            Debt first = debts.get(0).debt();
            YearMonth paidOff = null;
            for (DebtFacts debt : debts) {
                YearMonth month =
                        YearMonth.from(debt.clearedAt().orElseThrow().atZone(ZoneOffset.UTC));
                if (paidOff == null || month.isAfter(paidOff)) {
                    paidOff = month;
                }
            }
            groups.add(
                    new PlanView.TypeGroup(
                            first.type().name(),
                            first.currency().getCurrencyCode(),
                            debts.size(),
                            Money.zero(first.currency()),
                            null,
                            paidOff,
                            null,
                            List.of(),
                            1,
                            null));
        }
        return groups;
    }

    /** Soonest cleared first, a group that never clears last, then by type for a tie. */
    private static List<PlanView.TypeGroup> sorted(List<PlanView.TypeGroup> groups) {
        List<PlanView.TypeGroup> sorted = new ArrayList<>(groups);
        sorted.sort(
                Comparator.comparing(
                                PlanView.TypeGroup::clearedMonth,
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(group -> DebtType.valueOf(group.type()))
                        .thenComparing(PlanView.TypeGroup::currency));
        return List.copyOf(sorted);
    }

    /**
     * Writes each currency's projection as it stands now.
     *
     * <p>One instant for every row, which is what {@code
     * ux_payoff_plan_snapshots_household_taken_at_currency} reads as "one plan change": two
     * currencies correctly get two rows, and a double-call cannot get two rows for the same
     * currency at the same instant.
     */
    private void takeSnapshot(
            Household household, String strategy, PlanView view, PayoffPlanSnapshot.Cause cause) {
        Instant takenAt = balances.now();
        for (PlanView.CurrencyGroup group : view.groups()) {
            PlanView.StrategyProjection selected = group.selected();
            if (cause == PayoffPlanSnapshot.Cause.PLANNED_EXTRA
                    && snapshots.existsByHouseholdIdAndTakenAtAndCurrency(
                            household.id(), takenAt, group.currency())) {
                // One snapshot per currency per instant: what is there already says what the plan
                // became, and a second would break the unique index.
                continue;
            }
            snapshots.save(
                    PayoffPlanSnapshot.of(
                            household,
                            takenAt,
                            strategy,
                            group.monthlyAmount(),
                            selected.debtFreeMonth(),
                            selected.debtFreeMonth() == null ? null : selected.totalInterest(),
                            cause));
        }
    }

    /**
     * Applies the household's own order: rung 1 first, and <b>every debt it leaves out is
     * cleared</b>.
     *
     * @return whether anything actually moved, which is what decides if a snapshot is taken
     */
    private boolean applyCustomOrder(UUID householdId, List<UUID> order) {
        if (order == null) {
            return false;
        }
        Map<UUID, Integer> positions = new HashMap<>();
        for (int index = 0; index < order.size(); index++) {
            UUID debtId = order.get(index);
            if (positions.putIfAbsent(debtId, index) != null) {
                throw new InvalidRequestException(
                        ErrorCode.VALIDATION_FAILED,
                        "a debt appears twice in the custom order",
                        Map.of("field", "customOrder"));
            }
        }
        // Every id is checked against this household's debts BEFORE the first write. It used to
        // 404 after the loop, which was correct only because NotFoundException rolls the
        // transaction back — the comment claimed an ordering the code did not have, and a
        // refactor that caught the exception, or a writer outside a transaction, would have left
        // a half-applied order. The whole order is one instruction; now it is one by
        // construction.
        List<Debt> ours = debts.findAllForHousehold(householdId, true);
        Set<UUID> known = new HashSet<>();
        for (Debt debt : ours) {
            known.add(debt.id());
        }
        if (!known.containsAll(positions.keySet())) {
            // An id that is not this household's. A 404, as everywhere — never a 403, which would
            // confirm the row exists somewhere.
            throw new NotFoundException("no such debt");
        }

        // Written in the global lock order (DebtLocks.lockOrder), not name order: each UPDATE
        // takes the debt's row lock, and a writer taking several debts in another order could
        // deadlock with a check-in completion taking the same ones (ADR-0043).
        Map<UUID, Debt> byId = new HashMap<>();
        for (Debt debt : ours) {
            byId.put(debt.id(), debt);
        }
        // And bounded, as every debt write is: a debt held by a hung transaction is a 409.
        locks.boundWaits();
        boolean moved = false;
        for (UUID id : DebtLocks.lockOrder(byId.keySet())) {
            Debt debt = byId.get(id);
            Integer position = positions.get(debt.id());
            if (!java.util.Objects.equals(debt.customOrder().orElse(null), position)) {
                debt.placeAt(position);
                debts.saveAndFlush(debt);
                moved = true;
            }
        }
        return moved;
    }

    /**
     * The debts the ladder ranks: active, positive, grouped by currency.
     *
     * <p>A rate is never null here — a solved one is solved before the plan runs — and a rate that
     * could be neither entered nor derived arrives as zero, which is recorded as a known gap in the
     * feature doc rather than hidden: the debt keeps its minimum and its place rather than
     * disappearing from the plan.
     */
    private List<LadderDebt> ladderDebts(List<DebtFacts> facts, PlannedExtraBook book) {
        List<LadderDebt> ladderDebts = new ArrayList<>(facts.size());
        for (DebtFacts debt : facts) {
            ladderDebts.add(
                    new LadderDebt(
                            debt.id(),
                            debt.debt().name(),
                            debt.balance(),
                            debt.apr(),
                            debt.terms().minimumPayment(),
                            debt.debt().customOrder().orElse(null),
                            // The plan's month 1 is this month. A payment already recorded in it
                            // carried its interest, so the plan does not charge it twice
                            // (ADR-0043).
                            firstMonthOf(debt, book),
                            debt.own(),
                            !debt.debt().noRollOver(),
                            // Each month of the plan reads the row in force in it (ADR-0056).
                            debt.monthly()));
        }
        return List.copyOf(ladderDebts);
    }

    /**
     * <b>Each debt at its own minimum</b>, the baseline interest saved is measured against: the
     * debt's minimum every month, on its own, from its next payment month, the month its own
     * projection and <em>Gone by</em> start in (debt-plan.md, How a projection is computed). So a
     * debt that pays only its minimum has the same baseline month as its <em>Gone by</em>. One
     * definition, for the plan and the debt's page alike.
     */
    Projection baseline(DebtFacts facts) {
        MonthlyTerms monthly = facts.monthly();
        if (monthly.changesAfter(facts.currentMonth())) {
            // Each month at its own rate and minimum (ADR-0056).
            return balances.solver()
                    .project(
                            facts.balance(),
                            monthly::aprIn,
                            monthly::minimumIn,
                            facts.firstPaymentMonth(),
                            facts.firstMonth());
        }
        return balances.solver()
                .project(
                        facts.balance(),
                        facts.apr(),
                        facts.terms().minimumPayment(),
                        facts.firstPaymentMonth(),
                        facts.firstMonth());
    }

    /** The household's base currency first, then the rest alphabetically — a stable order. */
    private Map<Currency, List<DebtFacts>> groupByCurrency(List<DebtFacts> facts) {
        Map<Currency, List<DebtFacts>> grouped = new LinkedHashMap<>();
        List<DebtFacts> ranked = new ArrayList<>();
        for (DebtFacts debt : facts) {
            if (debt.isInThePlan()) {
                ranked.add(debt);
            }
        }
        ranked.sort(Comparator.comparing(debt -> debt.debt().currency().getCurrencyCode()));
        for (DebtFacts debt : ranked) {
            grouped.computeIfAbsent(debt.debt().currency(), currency -> new ArrayList<>())
                    .add(debt);
        }
        return grouped;
    }

    /**
     * What was paid this month in {@code currency} towards debts that are not in the ladder — in
     * practice, a debt this month's payments cleared. It was spent this month all the same, so
     * month 1 counts it as paid (debt-plan.md decision 10). Archived debts are left out: the
     * household took them out of the plan.
     */
    private Money paidOutsideTheLadder(
            List<DebtFacts> facts, Currency currency, PlannedExtraBook book) {
        Money paid = Money.zero(currency);
        for (DebtFacts debt : facts) {
            if (!debt.isInThePlan()
                    && !debt.debt().isArchived()
                    && debt.debt().currency().equals(currency)) {
                paid = paid.plus(firstMonthOf(debt, book).alreadyPaid());
            }
        }
        return paid;
    }

    /**
     * What is already true of the plan's month 1 for one debt, <b>less what a planned extra
     * accounts for</b> (ADR-0057). A payment that fulfils a planned extra is that row's money,
     * which the book counts as what is left of it; counting it as spent from the regular month as
     * well would take it twice.
     */
    private FirstMonth firstMonthOf(DebtFacts debt, PlannedExtraBook book) {
        FirstMonth first = debt.firstMonthAt(firstMonth());
        Money linked = book.linkedThisMonth(debt.id(), first.alreadyPaid().currency());
        if (!linked.isPositive()) {
            return first;
        }
        Money rest = first.alreadyPaid().minus(linked);
        return new FirstMonth(
                first.interestBooked(), rest.isPositive() ? rest : Money.zero(rest.currency()));
    }

    /** The planned extras one currency's ladder reads. */
    private PlannedExtras plannedFor(
            PlannedExtraBook book,
            Currency base,
            Currency currency,
            List<DebtFacts> every,
            List<DebtFacts> ranked) {
        if (book.isEmpty()) {
            return PlannedExtras.NONE;
        }
        Map<UUID, DebtFacts> byId = new HashMap<>();
        for (DebtFacts debt : every) {
            byId.put(debt.id(), debt);
        }
        Set<UUID> ids = new HashSet<>();
        for (DebtFacts debt : ranked) {
            ids.add(debt.id());
        }
        return book.forLadder(currency, currency.equals(base), byId, ids);
    }

    /** What the projection spent of planned extras in each month: the rungs' added payments. */
    private static Map<YearMonth, Money> plannedSpent(PayoffProjection.Ranked ranked) {
        Map<YearMonth, Money> spent = new HashMap<>();
        for (PayoffProjection.Rung rung : ranked.rungs()) {
            for (ProjectionMonth row : rung.months()) {
                if (row.plannedExtra().isPositive()) {
                    spent.merge(row.month(), row.plannedExtra(), Money::plus);
                }
            }
        }
        return spent;
    }

    /**
     * The planned extras for this month and later, as the plan page's upcoming list reads them.
     * Rows whose debt is archived are not in {@code facts} and are not listed.
     */
    private List<PlannedExtraView> upcomingPlannedExtras(
            Household household,
            List<DebtFacts> facts,
            PlannedExtraBook book,
            Map<Currency, Map<YearMonth, Money>> plannedSpent,
            PoolTargets pool) {
        if (book.isEmpty()) {
            return List.of();
        }
        Map<UUID, DebtFacts> byId = new HashMap<>();
        for (DebtFacts debt : facts) {
            byId.put(debt.id(), debt);
        }
        return PlannedExtraViews.of(
                book, household.baseCurrency(), byId, pool::landsIn, plannedSpent, true);
    }

    /**
     * Writes the plan snapshot a change to the planned extras owes (ADR-0057): the plan as it now
     * reads, so the next comparison has something to start from. Marked {@code PLANNED_EXTRA}, so
     * it is neither the plan's start nor a change of strategy or total on the history's timeline,
     * and it moves nothing a rebuilt history reads.
     *
     * <p>One snapshot per currency per instant, as a plan change writes. A second change in the
     * same instant writes none: the one already there already says what the plan became.
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void snapshotAfterPlannedExtraChange(Household household) {
        PayoffPlan plan = plans.findByHouseholdId(household.id()).orElse(null);
        List<DebtFacts> facts = balances.factsFor(household.id(), false);
        PayoffStrategy strategy = strategyOf(plan);
        PlanView view =
                view(
                        household,
                        plan,
                        strategy,
                        extraOf(plan, household.baseCurrency()),
                        facts,
                        ledger.book(household.id(), firstMonth()));
        takeSnapshot(household, strategy.name(), view, PayoffPlanSnapshot.Cause.PLANNED_EXTRA);
    }

    private static Money totalMinimums(List<DebtFacts> facts) {
        Money minimums = Money.zero(facts.get(0).debt().currency());
        for (DebtFacts debt : facts) {
            minimums = minimums.plus(debt.terms().minimumPayment());
        }
        return minimums;
    }

    /**
     * What a currency group's projection is driven by.
     *
     * <p>The group's own minimums and the minimums its paid-off debts freed, plus the plan's extra
     * for the household's own currency. The extra exists in one currency and cannot be allocated in
     * another without a rate the instance may not have (ADR-0022), so a second currency is
     * projected without it and the group reports the amount it assumed.
     *
     * @param inCurrency the group's ranked debts
     * @param all every debt the household has, for the ones it has paid off
     */
    private static Money groupAmount(
            PlanRow plan,
            Currency base,
            Currency currency,
            List<DebtFacts> inCurrency,
            List<DebtFacts> all) {
        Money committed =
                totalMinimums(inCurrency)
                        .plus(
                                freedSince(
                                        plan == null ? null : plan.freedSince(),
                                        all,
                                        currency,
                                        null));
        return currency.equals(base)
                ? committed.plus(plan == null ? Money.zero(currency) : plan.extraAmount(currency))
                : committed;
    }

    private static Money groupAmount(
            PayoffPlan plan,
            Currency base,
            Currency currency,
            List<DebtFacts> inCurrency,
            List<DebtFacts> all) {
        Money committed = totalMinimums(inCurrency).plus(freedIn(plan, all, currency));
        return currency.equals(base) ? committed.plus(extraOf(plan, currency)) : committed;
    }

    /**
     * The paid-off debts whose minimums stay in the plan, rolling down to the next rung (ADR-0046):
     * out of the ladder because they reached zero ({@link DebtFacts#clearedAt}, settled or cleared
     * by the estimate), in {@code currency}, and not archived. An archived or deleted debt was
     * taken out of the plan and frees nothing; nor does one cleared before {@link
     * PayoffPlan#freedSince}, which the extra was set without, nor any with no plan row, which
     * plans its minimums alone. Reopening a debt puts its minimum back in the ladder, and takes it
     * out of this.
     */
    private static List<DebtFacts> freedBy(
            PayoffPlan plan, List<DebtFacts> facts, Currency currency) {
        return freedBy(plan == null ? null : plan.freedSince(), facts, currency);
    }

    /** {@code freedSince} is null for a household with no plan row, which frees nothing. */
    private static List<DebtFacts> freedBy(
            Instant freedSince, List<DebtFacts> facts, Currency currency) {
        if (freedSince == null) {
            return List.of();
        }
        List<DebtFacts> freed = new ArrayList<>();
        for (DebtFacts debt : facts) {
            Optional<Instant> clearedAt = debt.clearedAt();
            if (!debt.isInThePlan()
                    && !debt.debt().isArchived()
                    && debt.debt().currency().equals(currency)
                    && clearedAt.isPresent()
                    && !clearedAt.get().isBefore(freedSince)) {
                freed.add(debt);
            }
        }
        return freed;
    }

    /**
     * What {@code currency}'s paid-off debts freed, while it still has a debt ranked to roll it
     * down to. With none, the plan view has no group for that currency and counts nothing freed in
     * it.
     */
    private static Money freedIn(PayoffPlan plan, List<DebtFacts> facts, Currency currency) {
        return freedIn(plan, facts, currency, null);
    }

    /**
     * The same, in {@code month}: each freed debt frees the minimum and extra of its row in force
     * then (ADR-0056). Null is each debt's own current month.
     */
    private static Money freedIn(
            PayoffPlan plan, List<DebtFacts> facts, Currency currency, YearMonth month) {
        return freedSince(plan == null ? null : plan.freedSince(), facts, currency, month);
    }

    private static Money freedSince(
            Instant freedSince, List<DebtFacts> facts, Currency currency, YearMonth month) {
        for (DebtFacts debt : facts) {
            if (debt.isInThePlan() && debt.debt().currency().equals(currency)) {
                return minimumsOf(freedBy(freedSince, facts, currency), currency, month);
            }
        }
        return Money.zero(currency);
    }

    private static Money minimumsOf(List<DebtFacts> facts, Currency currency) {
        return minimumsOf(facts, currency, null);
    }

    private static Money minimumsOf(List<DebtFacts> facts, Currency currency, YearMonth month) {
        Money minimums = Money.zero(currency);
        for (DebtFacts debt : facts) {
            minimums = minimums.plus(freedBy(debt, month == null ? debt.currentMonth() : month));
        }
        return minimums;
    }

    /**
     * What a paid-off debt frees into the plan: its minimum and its own regular extra (ADR-0046,
     * ADR-0047). What its bill paid above the minimum is not freed: the bill stops.
     */
    private static Money freedBy(DebtFacts debt) {
        return freedBy(debt, debt.currentMonth());
    }

    /** The same, from the row in force in {@code month} (ADR-0056). */
    private static Money freedBy(DebtFacts debt, YearMonth month) {
        OwnPayments own = debt.monthly().ownIn(month);
        return debt.monthly().minimumIn(month).plus(own.extraPerMonth());
    }

    /** The minimums of the base-currency debts the plan ranks. */
    private static Money baseMinimums(List<DebtFacts> facts, Currency base) {
        Money minimums = Money.zero(base);
        for (DebtFacts debt : facts) {
            if (debt.isInThePlan() && debt.debt().currency().equals(base)) {
                minimums = minimums.plus(debt.terms().minimumPayment());
            }
        }
        return minimums;
    }

    /**
     * The extra a request names, if it names one.
     *
     * <p>{@code extraAmount} is the figure itself. {@code monthlyAmount} is a total from a client
     * that predates the extra, and the extra is what it puts on top of the minimums and the freed
     * minimums, or nothing. A client that sends a total means one, so this is not {@code V23}'s
     * reading of a stored total below the minimums. Naming both is refused rather than one silently
     * chosen.
     *
     * <p>The total an extra makes has to fit {@code payoff_plans.monthly_amount}, so one that would
     * not is a {@code 400} naming the field rather than a failed write.
     */
    private static Optional<Money> requestedExtra(
            Currency currency, String monthlyAmount, String extraAmount, Money committed) {
        if (monthlyAmount != null && extraAmount != null) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "send the extra or the monthly amount, not both",
                    Map.of("field", "extraAmount"));
        }
        if (extraAmount != null) {
            Money extra =
                    AmountText.parse(
                            extraAmount, currency, AmountText.Sign.NOT_NEGATIVE, "extraAmount");
            return Optional.of(requireStorable(extra, committed, "extraAmount"));
        }
        if (monthlyAmount != null) {
            Money total =
                    AmountText.parse(
                            monthlyAmount, currency, AmountText.Sign.NOT_NEGATIVE, "monthlyAmount");
            Money above = total.minus(committed);
            Money extra = above.isNegative() ? Money.zero(currency) : above;
            return Optional.of(requireStorable(extra, committed, "monthlyAmount"));
        }
        return Optional.empty();
    }

    private static Money requireStorable(Money extra, Money committed, String field) {
        if (extra.plus(committed).amount().compareTo(LARGEST_TOTAL) > 0) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "the extra and the minimums together are more than a plan can hold",
                    Map.of("field", field));
        }
        return extra;
    }

    private YearMonth firstMonth() {
        return YearMonth.from(balances.today());
    }

    private static PayoffStrategy strategyOf(PayoffPlan plan) {
        return plan == null ? PayoffStrategy.AVALANCHE : strategyNamed(plan.strategy());
    }

    private static PayoffStrategy strategyOf(PlanRow plan) {
        return plan == null ? PayoffStrategy.AVALANCHE : strategyNamed(plan.strategy());
    }

    /** No plan row plans the minimums alone. */
    private static Money extraOf(PayoffPlan plan, Currency currency) {
        return plan == null ? Money.zero(currency) : plan.extraAmount(currency);
    }

    private static PayoffStrategy strategyNamed(String name) {
        try {
            return PayoffStrategy.valueOf(name.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED, "unknown strategy", Map.of("field", "strategy"));
        }
    }

    /** See {@code AccountService.requireCurrentVersion} — the clear message, not the control. */
    private static void requireCurrentVersion(long actual, long expected) {
        if (actual != expected) {
            throw new ConflictException(
                    ErrorCode.STALE_VERSION, "the plan changed since it was read");
        }
    }
}
