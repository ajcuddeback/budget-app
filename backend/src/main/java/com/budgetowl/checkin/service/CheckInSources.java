package com.budgetowl.checkin.service;

import com.budgetowl.bill.service.BillService;
import com.budgetowl.bill.service.BillTermsHistoryService;
import com.budgetowl.bill.service.BillTermsTimeline;
import com.budgetowl.bill.service.BillsForPeriod;
import com.budgetowl.card.service.CardService;
import com.budgetowl.common.Money;
import com.budgetowl.debt.service.DebtPaymentService;
import com.budgetowl.debt.service.DebtService;
import com.budgetowl.debt.service.DebtView;
import com.budgetowl.debt.service.PaymentPreview;
import com.budgetowl.debt.service.PayoffPlanService;
import com.budgetowl.debt.service.PayoffPlanService.OneOffPayoff;
import com.budgetowl.debt.service.PlanView;
import com.budgetowl.goal.service.GoalService;
import com.budgetowl.goal.service.GoalViews.GoalView;
import com.budgetowl.household.domain.HouseholdMemberSummary;
import com.budgetowl.household.service.HouseholdService;
import com.budgetowl.income.service.IncomeForPeriod;
import com.budgetowl.income.service.IncomeService;
import com.budgetowl.period.persistence.SpendingGroup;
import com.budgetowl.period.service.PeriodSummary;
import com.budgetowl.period.service.PeriodSummaryService;
import com.budgetowl.period.service.UnplannedSpending;
import com.budgetowl.period.service.UnplannedSpendingService;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Everything the check-in reads from the features that own it, <b>through their services</b>, so
 * each figure has one definition (the slice-10 lesson in docs/memory/gotchas.md). Above all, {@code
 * left} is read through {@link PeriodSummaryService} and nothing else (decision 1).
 *
 * <p>Every call passes the caller's id, so each owning service resolves the household from the
 * caller's membership itself, and a {@code VIEWER} may read through every one of them. Nothing here
 * writes.
 */
@Service
public class CheckInSources {

    private final BillService bills;
    private final IncomeService income;
    private final PeriodSummaryService summaries;
    private final GoalService goals;
    private final DebtService debts;
    private final DebtPaymentService payments;
    private final PayoffPlanService plans;
    private final HouseholdService households;
    private final BillTermsHistoryService billTerms;
    private final CardService cards;
    private final UnplannedSpendingService unplanned;
    private final com.budgetowl.debt.service.DebtBox debtBox;

    public CheckInSources(
            BillService bills,
            IncomeService income,
            PeriodSummaryService summaries,
            GoalService goals,
            DebtService debts,
            DebtPaymentService payments,
            PayoffPlanService plans,
            HouseholdService households,
            BillTermsHistoryService billTerms,
            CardService cards,
            UnplannedSpendingService unplanned,
            com.budgetowl.debt.service.DebtBox debtBox) {
        this.bills = bills;
        this.income = income;
        this.summaries = summaries;
        this.goals = goals;
        this.debts = debts;
        this.payments = payments;
        this.plans = plans;
        this.households = households;
        this.billTerms = billTerms;
        this.cards = cards;
        this.unplanned = unplanned;
        this.debtBox = debtBox;
    }

    /**
     * Whether the check-in offers "Also record this against {debt}" for a bill that pays this debt
     * ({@code DebtBox}, #176 L6): never a debt held at a card, which Pay a card pays. {@code
     * householdId} is the caller's verified membership's.
     */
    @Transactional(readOnly = true)
    public boolean debtBoxApplies(UUID householdId, DebtView debt, java.util.Currency base) {
        return debtBox.applies(householdId, debt, base);
    }

    /**
     * The cards the Bills step asks <em>Did you pay it?</em> about, through the card's own rule
     * ({@code CardService.cardsDue}) so there is one definition of "due and not yet paid".
     */
    @Transactional(readOnly = true)
    public List<CheckInViews.CardDue> cardsDue(UUID actorId, LocalDate today) {
        return cards.cardsDue(actorId, today).stream()
                .map(
                        card ->
                                new CheckInViews.CardDue(
                                        card.accountId(),
                                        card.name(),
                                        card.dueDate(),
                                        card.owed(),
                                        card.minimumPayment(),
                                        card.owed().currency().getCurrencyCode()))
                .toList();
    }

    /**
     * Every bill's amount terms by date (ADR-0056), so a charge is judged against what its bill was
     * expected to cost on the day it was due, not what it is expected to cost today. {@code
     * householdId} is the caller's verified membership's, which the check-in already holds.
     */
    @Transactional(readOnly = true)
    public BillTermsTimeline billTerms(UUID householdId, Collection<UUID> billIds) {
        return billTerms.timeline(householdId, billIds);
    }

    /**
     * The month's active bills, through the same {@code BillsForPeriod} Bills &amp; Income reads.
     */
    @Transactional(readOnly = true)
    public BillsForPeriod bills(UUID actorId, YearMonth month) {
        return bills.list(actorId, month, false);
    }

    @Transactional(readOnly = true)
    public IncomeForPeriod income(UUID actorId, YearMonth month) {
        return income.list(actorId, month, false);
    }

    /**
     * The shipped "What's left" figure, with the one term of it the weekly figure takes back out
     * and counts week by week instead (ADR-0064).
     */
    @Transactional(readOnly = true)
    public MonthLeft left(UUID actorId, YearMonth month) {
        PeriodSummary summary = summaries.summarise(actorId, month);
        return new MonthLeft(summary.left(), summary.notInPlan());
    }

    /**
     * @param left the month's What's left, as the summary reports it
     * @param notInPlan the part of {@code left}'s subtraction that is the month's unplanned
     *     spending, which the weekly figure replaces with the week's own
     */
    public record MonthLeft(Money left, Money notInPlan) {

        @Override
        public String toString() {
            return "MonthLeft[]";
        }
    }

    /**
     * The one definition of unplanned spending. The weekly {@code unbudgeted} is this rule over a
     * week (ADR-0064).
     */
    @Transactional(readOnly = true)
    public UnplannedSpending unplannedRule(UUID actorId) {
        return unplanned.rule(actorId);
    }

    /** Which of these rows the rule's groups include, by the same predicates as the groups. */
    @Transactional(readOnly = true)
    public java.util.Set<UUID> unplannedCounted(UUID actorId, Collection<UUID> transactionIds) {
        return unplanned.counted(actorId, transactionIds);
    }

    /** The rows that rule judges, in {@code [from, to]}. */
    @Transactional(readOnly = true)
    public List<SpendingGroup> unplannedGroups(UUID actorId, LocalDate from, LocalDate to) {
        return unplanned.groups(actorId, from, to);
    }

    @Transactional(readOnly = true)
    public Money checkInDebtPayments(UUID actorId, YearMonth month) {
        return payments.checkInPaymentsIn(actorId, month);
    }

    /**
     * Unarchived goals, in {@code /goals} order. Capped at 50 per household by the goal service.
     */
    @Transactional(readOnly = true)
    public List<GoalView> goals(UUID actorId) {
        return goals.list(actorId, false, 0, GoalService.MAXIMUM_PER_HOUSEHOLD).content();
    }

    /** Unarchived debts, each with its rung under the selected strategy. */
    @Transactional(readOnly = true)
    public List<DebtView> debts(UUID actorId) {
        // A card in the plan is paid from the card's page, never by a check-in's payment row.
        return debts.list(actorId, false).debts().stream()
                .filter(debt -> !debt.balanceFromAccount())
                .toList();
    }

    /**
     * A payment logged by hand that claims this bill date, for the prompt to say so (#113; keyed on
     * the date it pays, BillClaims, not its calendar month).
     */
    @Transactional(readOnly = true)
    public Optional<CheckInViews.LoggedPayment> loggedOnDebt(
            UUID actorId, DebtView debt, LocalDate dueDate) {
        return payments.handPaymentFor(actorId, debt.id(), dueDate)
                .map(logged -> new CheckInViews.LoggedPayment(logged.amount(), logged.date()));
    }

    @Transactional(readOnly = true)
    public boolean hasPlan(UUID actorId) {
        return plans.hasPlan(actorId);
    }

    /** The plan's debt-free month in the base currency, or empty. */
    @Transactional(readOnly = true)
    public Optional<YearMonth> debtFreeMonth(UUID actorId) {
        PlanView plan = plans.plan(actorId);
        for (PlanView.CurrencyGroup group : plan.groups()) {
            if (group.planCurrency()) {
                return Optional.ofNullable(group.selected().debtFreeMonth());
            }
        }
        return Optional.empty();
    }

    /**
     * What a one-off payment of {@code amount} would do, by the real payment path's split
     * (discarded) and the plan's own ladder.
     *
     * <p>Interest is charged once per debt per month (ADR-0043). When the surplus would be the
     * month's first payment it carries the month's interest, and the ladder is told so: the
     * projection after it then charges this month none, or the month would be charged twice and
     * paying more could move the payoff later.
     */
    @Transactional(readOnly = true)
    public DebtChoiceFigures oneOffPayment(UUID actorId, UUID debtId, Money amount) {
        PaymentPreview preview = payments.previewCheckInPayment(actorId, debtId, amount);
        OneOffPayoff moved =
                plans.oneOffPayment(
                        actorId, debtId, preview.balanceAfter(), preview.booksTheMonth());
        return new DebtChoiceFigures(
                moved.payoffMonthNow(),
                moved.payoffMonthWith(),
                preview.booksTheMonth() ? preview.interest() : null);
    }

    /**
     * The debt choice's figures.
     *
     * @param monthInterest the month's interest the payment would carry, when it is the month's
     *     first; null when the month's interest is already booked or there is none
     */
    public record DebtChoiceFigures(
            YearMonth payoffMonthNow, YearMonth payoffMonthWith, Money monthInterest) {

        @Override
        public String toString() {
            return "DebtChoiceFigures[]";
        }
    }

    /** Members' display names by user id, for "answered by". */
    @Transactional(readOnly = true)
    public Map<UUID, String> memberNames(UUID actorId) {
        Map<UUID, String> names = new HashMap<>();
        for (HouseholdMemberSummary member : households.members(actorId)) {
            names.put(member.userId(), member.displayName());
        }
        return names;
    }
}
