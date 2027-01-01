package com.budgetowl.goal.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bankmatch.service.BankRows;
import com.budgetowl.bankmatch.service.ClaimedRows;
import com.budgetowl.common.AmountText;
import com.budgetowl.common.CalendarRange;
import com.budgetowl.common.Change;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.web.PageResponse;
import com.budgetowl.goal.domain.ContributionProvenance;
import com.budgetowl.goal.domain.Goal;
import com.budgetowl.goal.domain.GoalContribution;
import com.budgetowl.goal.domain.GoalContributionStep;
import com.budgetowl.goal.persistence.GoalContributionRepository;
import com.budgetowl.goal.persistence.GoalContributionStepRepository;
import com.budgetowl.goal.persistence.GoalPeriodTotal;
import com.budgetowl.goal.persistence.GoalRepository;
import com.budgetowl.goal.service.GoalCommands.ContributionChanges;
import com.budgetowl.goal.service.GoalCommands.DraftGoal;
import com.budgetowl.goal.service.GoalCommands.GoalChanges;
import com.budgetowl.goal.service.GoalCommands.GoalPreview;
import com.budgetowl.goal.service.GoalCommands.NewContribution;
import com.budgetowl.goal.service.GoalCommands.NewGoal;
import com.budgetowl.goal.service.GoalViews.ContributionView;
import com.budgetowl.goal.service.GoalViews.DraftView;
import com.budgetowl.goal.service.GoalViews.GoalView;
import com.budgetowl.goal.service.GoalViews.Page;
import com.budgetowl.goal.service.GoalViews.SetAside;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.income.persistence.IncomeReceiptRepository;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionAccount;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transaction.service.LedgerRowChange;
import com.budgetowl.transaction.service.PlannedDeposit;
import com.budgetowl.transaction.service.RecordedTransactionGuard;
import com.budgetowl.transaction.service.SettledTransactionGuard;
import com.budgetowl.transaction.service.TransactionLocks;
import com.budgetowl.transaction.service.TransactionService;
import com.budgetowl.transfer.service.NewTransfer;
import com.budgetowl.transfer.service.TransferService;
import com.budgetowl.transfer.service.TransferView;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Goals: what a household is saving for, how far along it is, and when it gets there.
 *
 * <p>Scoping and roles work as everywhere else. Membership is resolved first and every repository
 * call is given that household's id; another household's row is a {@code 404}. <b>On every write
 * the role is checked before the goal is looked up</b>, so a {@code VIEWER} sending an unknown id
 * gets {@code 403} and learns nothing about which ids exist (threat model, attack 3). The database
 * carries the same scoping structurally: every foreign key is composite on {@code (id,
 * household_id)}.
 *
 * <p>Four rules are specific to this service:
 *
 * <ul>
 *   <li><b>Progress comes from recorded contributions</b> (decision 1). Recording one writes no
 *       transaction and moves no account balance (ADR-0035's reasoning). {@code saved}, {@code
 *       remaining} and {@code reached} are derived here and stored nowhere.
 *   <li><b>The plan is effective-dated</b> (decision 4) and changes from the current period
 *       forwards only, so a past month's left-over figure is never rewritten.
 *   <li><b>One rule for a month's contribution</b>, {@link GoalLedger#monthContribution}, read by
 *       the list, the detail page and the period summary alike.
 *   <li><b>Nothing is recorded on its own.</b> There is no job and no scheduler: every figure in
 *       {@code saved} traces to something a person typed.
 * </ul>
 *
 * <p><b>Nothing here logs a name, an amount or a note.</b> Audit lines carry ids.
 */
@Service
public class GoalService {

    /**
     * Goals per household, archived ones included. A cost control (threat model, attack 6): every
     * list read and every period summary projects every goal. Mirrors the debt cap.
     */
    public static final int MAXIMUM_PER_HOUSEHOLD = 50;

    /** Contributions per goal. Bounds the {@code SUM} behind every figure, as the debt cap does. */
    public static final int MAXIMUM_CONTRIBUTIONS_PER_GOAL = 2_000;

    /**
     * How far ahead a plan change may start. Refusing the past alone did not bound the plan: a
     * member could chain changes month by month to year 9999, and every list read and period
     * summary loads every step (slice-11 security audit, medium 1). The app offers this month or
     * next; two years leaves room for a client that plans ahead.
     */
    public static final int MAXIMUM_PLAN_LEAD_MONTHS = 24;

    /**
     * Plan steps per goal, kept history included. With the lead capped, a plan grows by at most one
     * step a month of real time; this is the backstop if that ever stops being true.
     */
    public static final int MAXIMUM_PLAN_STEPS_PER_GOAL = 240;

    private static final Logger log = LoggerFactory.getLogger(GoalService.class);

    private final MembershipService memberships;
    private final GoalRepository goals;
    private final GoalContributionStepRepository steps;
    private final GoalContributionRepository contributions;
    private final AccountRepository accounts;
    private final TransactionRepository transactions;
    private final IncomeReceiptRepository incomeReceipts;
    private final RecordedTransactionGuard recordedElsewhere;
    private final TransactionService ledger;
    private final TransferService transfers;
    private final SettledTransactionGuard settledGuard;
    private final Clock clock;

    private final BankRows bankRows;

    public GoalService(
            MembershipService memberships,
            GoalRepository goals,
            GoalContributionStepRepository steps,
            GoalContributionRepository contributions,
            AccountRepository accounts,
            TransactionRepository transactions,
            IncomeReceiptRepository incomeReceipts,
            RecordedTransactionGuard recordedElsewhere,
            TransactionService ledger,
            TransferService transfers,
            SettledTransactionGuard settledGuard,
            Clock clock,
            BankRows bankRows) {
        this.bankRows = bankRows;
        this.memberships = memberships;
        this.goals = goals;
        this.steps = steps;
        this.contributions = contributions;
        this.accounts = accounts;
        this.transactions = transactions;
        this.incomeReceipts = incomeReceipts;
        this.recordedElsewhere = recordedElsewhere;
        this.ledger = ledger;
        this.transfers = transfers;
        this.settledGuard = settledGuard;
        this.clock = clock;
    }

    // ------------------------------------------------------------------------------------ reads

    /** Every goal, each with its figures, in the list's fixed order. A {@code VIEWER} may read. */
    @Transactional(readOnly = true)
    public Page<GoalView> list(UUID actorId, boolean includeArchived, int page, int size) {
        Household household = memberships.requireMembership(actorId).household();
        org.springframework.data.domain.Page<Goal> found =
                goals.findForHousehold(household.id(), includeArchived, pageable(page, size));
        return new Page<>(
                views(household.id(), found.getContent()),
                found.getNumber(),
                found.getSize(),
                found.getTotalElements(),
                found.getTotalPages());
    }

    @Transactional(readOnly = true)
    public GoalView get(UUID actorId, UUID goalId) {
        Household household = memberships.requireMembership(actorId).household();
        return view(household.id(), require(goalId, household.id()));
    }

    /**
     * The fifth term of the left-over figure for {@code period}: {@code Σ monthContribution(g, P)}
     * over unarchived goals in the household's base currency.
     *
     * <p>Archived goals are excluded, as envelopes are: a retired goal is not part of the month's
     * plan. Goals in another currency are excluded for the reason {@code owed} is base-currency
     * only (ADR-0022): a combined figure would need a rate the instance may not have.
     *
     * <p>The starting amount is in no month: it was set aside before tracking began, and {@link
     * GoalLedger#monthContribution} never reads it.
     *
     * <p>Every goal left out, or counting zero, is listed with the reason (ADR-0049).
     *
     * @throws com.budgetowl.common.ForbiddenException if the caller is not a member. A {@code
     *     VIEWER} may read this, as it may read everything
     */
    @Transactional(readOnly = true)
    public SetAside setAsideFor(UUID actorId, YearMonth period) {
        return GoalPlan.setAside(inputsFor(actorId), period);
    }

    /**
     * The load half of the goals term: every goal with the ledger of each one that counts
     * (ADR-0061). The live term and the planner both compute from it.
     */
    @Transactional(readOnly = true)
    public GoalInputs inputsFor(UUID actorId) {
        Household household = memberships.requireMembership(actorId).household();
        Currency base = household.baseCurrency();
        List<Goal> all = goals.findAllForHousehold(household.id());
        List<Goal> counted = new ArrayList<>();
        for (Goal goal : all) {
            if (!goal.isArchived() && goal.currency().equals(base)) {
                counted.add(goal);
            }
        }
        Map<UUID, GoalLedger> ledgers = ledgers(household.id(), counted);
        List<GoalInputs.GoalRow> rows = new ArrayList<>(all.size());
        for (Goal goal : all) {
            rows.add(
                    new GoalInputs.GoalRow(
                            goal.id(),
                            goal.name(),
                            goal.currency(),
                            goal.isArchived(),
                            goal.version(),
                            ledgers.get(goal.id())));
        }
        return new GoalInputs(base, List.copyOf(rows));
    }

    /** The plan's steps, oldest first. A {@code VIEWER} may read. */
    @Transactional(readOnly = true)
    public Page<PlanStep> plan(UUID actorId, UUID goalId, int page, int size) {
        Household household = memberships.requireMembership(actorId).household();
        Goal goal = require(goalId, household.id());
        org.springframework.data.domain.Page<GoalContributionStep> found =
                steps.findPlan(household.id(), goal.id(), pageable(page, size));
        List<PlanStep> content = new ArrayList<>(found.getNumberOfElements());
        for (GoalContributionStep step : found.getContent()) {
            content.add(
                    new PlanStep(
                            step.fromPeriod(), Money.of(step.monthlyAmount(), goal.currency())));
        }
        return new Page<>(
                List.copyOf(content),
                found.getNumber(),
                found.getSize(),
                found.getTotalElements(),
                found.getTotalPages());
    }

    /** The history, newest first, in the server's order. A {@code VIEWER} may read. */
    @Transactional(readOnly = true)
    public Page<ContributionView> history(UUID actorId, UUID goalId, int page, int size) {
        Household household = memberships.requireMembership(actorId).household();
        // Resolved first so that a goal belonging to nobody the caller is a member of is a 404 for
        // the goal rather than an empty history, which would read as "nothing saved".
        Goal goal = require(goalId, household.id());
        org.springframework.data.domain.Page<GoalContribution> found =
                contributions.findHistory(household.id(), goal.id(), pageable(page, size));
        List<ContributionView> content = contributionViews(goal, found.getContent());
        return new Page<>(
                List.copyOf(content),
                found.getNumber(),
                found.getSize(),
                found.getTotalElements(),
                found.getTotalPages());
    }

    // ----------------------------------------------------------------------------------- writes

    /**
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws ConflictException {@code goal-limit-reached}, {@code goal-name-taken}
     * @throws NotFoundException if the account is not this household's
     * @throws InvalidRequestException {@code validation-failed} naming the field
     */
    @Transactional
    public GoalView create(UUID actorId, NewGoal requested) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();

        if (goals.countByHouseholdIdAndBillIdIsNull(household.id()) >= MAXIMUM_PER_HOUSEHOLD) {
            throw new ConflictException(
                    ErrorCode.GOAL_LIMIT_REACHED,
                    "a household is limited to " + MAXIMUM_PER_HOUSEHOLD + " goals");
        }

        Account account = null;
        Currency currency;
        if (requested.accountId() != null) {
            if (requested.currency() != null) {
                // The account owns that fact. Accepting both and ignoring one would leave a client
                // that believed it had set a currency reading every figure in the wrong unit.
                throw invalid(
                        "a goal kept in an account is in that account's currency", "currency");
            }
            account = requireAccount(requested.accountId(), household.id());
            currency = account.currency();
        } else {
            currency =
                    requested.currency() == null
                            ? household.baseCurrency()
                            : currencyNamed(requested.currency());
        }

        Goal goal =
                Goal.of(
                        household,
                        requested.name(),
                        amount(
                                requested.targetAmount(),
                                currency,
                                AmountText.Sign.POSITIVE,
                                "targetAmount"));
        goal.aimFor(CalendarRange.within(requested.targetMonth(), "targetMonth"));
        if (requested.startingAmount() != null) {
            goal.startFrom(
                    amount(
                            requested.startingAmount(),
                            currency,
                            AmountText.Sign.NOT_NEGATIVE,
                            "startingAmount"));
        }
        goal.keptIn(account == null ? null : account.id());

        Goal saved = saveDistinctly(goal);
        if (requested.monthlyContribution() != null) {
            steps.saveAndFlush(
                    GoalContributionStep.from(
                            saved,
                            currentPeriod(),
                            amount(
                                    requested.monthlyContribution(),
                                    currency,
                                    AmountText.Sign.NOT_NEGATIVE,
                                    "monthlyContribution")));
        }
        log.info(
                "goal created householdId={} goalId={} byUserId={}",
                household.id(),
                saved.id(),
                actorId);
        return view(household.id(), saved);
    }

    /**
     * A partial update. Three-way on {@code targetMonth} and {@code accountId}: absent is unchanged
     * and {@code null} clears. The currency never changes.
     *
     * <p>With a {@code monthlyContribution} (#211) the plan is set too, exactly as {@link #setPlan}
     * sets it, from {@code fromPeriod} or the current month, in this one transaction: a refusal of
     * either half saves neither. Without one the plan is untouched.
     *
     * @throws ConflictException {@code stale-version}, {@code goal-name-taken}, and with a plan
     *     {@code goal-archived}
     * @throws InvalidRequestException {@code goal-currency-mismatch} ({@code 422}) on linking an
     *     account in another currency; {@code goal-plan-period-past} ({@code 422}) for a plan from
     *     a past month
     */
    @Transactional
    public GoalView update(UUID actorId, UUID goalId, GoalChanges changes) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Goal goal = require(goalId, household.id());
        requireCurrentVersion(goal.version(), changes.version(), "goal");

        if (changes.monthlyContribution() != null) {
            requireNotArchived(goal);
            YearMonth fromPeriod =
                    changes.fromPeriod() == null ? currentPeriod() : changes.fromPeriod();
            requirePlanPeriod(fromPeriod);
            Money monthly =
                    amount(
                            changes.monthlyContribution(),
                            goal.currency(),
                            AmountText.Sign.NOT_NEGATIVE,
                            "monthlyContribution");
            // Before the fields change, so the plan's reads see the goal as it was stored.
            if (writePlan(household.id(), goal, fromPeriod, monthly)) {
                log.info(
                        "goal plan set householdId={} goalId={} byUserId={} fromPeriod={}",
                        household.id(),
                        goalId,
                        actorId,
                        fromPeriod);
            }
        } else if (changes.fromPeriod() != null) {
            throw invalid("a plan month needs a monthly contribution", "fromPeriod");
        }

        apply(goal, changes.name(), changes.targetAmount(), changes.startingAmount());
        switch (changes.targetMonth()) {
            case Change.Unchanged<YearMonth> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<YearMonth> ignored -> goal.aimFor(null);
            case Change.SetTo<YearMonth> month ->
                    goal.aimFor(CalendarRange.within(month.value(), "targetMonth"));
        }
        switch (changes.accountId()) {
            case Change.Unchanged<UUID> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<UUID> ignored -> goal.keptIn(null);
            case Change.SetTo<UUID> linked -> {
                Account account = requireAccount(linked.value(), household.id());
                if (!account.currency().equals(goal.currency())) {
                    throw new InvalidRequestException(
                            ErrorCode.GOAL_CURRENCY_MISMATCH,
                            "the account is in a different currency from the goal",
                            Map.of("field", "accountId"));
                }
                goal.keptIn(account.id());
            }
        }

        Goal saved = saveDistinctly(goal);
        log.info(
                "goal updated householdId={} goalId={} byUserId={}",
                household.id(),
                goalId,
                actorId);
        return view(household.id(), saved);
    }

    @Transactional
    public GoalView archive(UUID actorId, UUID goalId) {
        return setArchived(actorId, goalId, true);
    }

    /**
     * @throws ConflictException {@code goal-name-taken} if an unarchived goal now has the name
     */
    @Transactional
    public GoalView unarchive(UUID actorId, UUID goalId) {
        return setArchived(actorId, goalId, false);
    }

    /**
     * Deletes a goal, its plan and its contributions. <b>No transaction goes with it</b>: a
     * contribution only ever pointed at one, as evidence. Permitted with history, because archive
     * is the ordinary path and this is the deliberate one.
     */
    @Transactional
    public void delete(UUID actorId, UUID goalId) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Goal goal = require(goalId, household.id());
        goals.delete(goal);
        log.info(
                "goal deleted householdId={} goalId={} byUserId={}",
                household.id(),
                goalId,
                actorId);
    }

    /**
     * "From {@code fromPeriod} on, the plan is this amount" — every later step replaced. Sending
     * the same instruction twice leaves the same plan.
     *
     * @throws InvalidRequestException {@code goal-plan-period-past} ({@code 422}) for a month
     *     before the current one
     * @throws ConflictException {@code goal-archived}, {@code stale-version} on the goal's version
     */
    @Transactional
    public GoalView setPlan(
            UUID actorId, UUID goalId, YearMonth fromPeriod, String monthlyAmount, long version) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Goal goal = require(goalId, household.id());
        requireCurrentVersion(goal.version(), version, "goal");
        requireNotArchived(goal);
        requirePlanPeriod(fromPeriod);
        Money amount = planAmount(monthlyAmount, goal.currency());

        if (writePlan(household.id(), goal, fromPeriod, amount)) {
            goal = goals.saveAndFlush(goal);
        }
        log.info(
                "goal plan set householdId={} goalId={} byUserId={} fromPeriod={}",
                household.id(),
                goalId,
                actorId,
                fromPeriod);
        return view(household.id(), goal);
    }

    /**
     * A plan may change from the current month up to {@link #MAXIMUM_PLAN_LEAD_MONTHS} ahead.
     *
     * @throws InvalidRequestException {@code goal-plan-period-past} or {@code
     *     goal-plan-period-too-far} ({@code 422}), naming {@code fromPeriod}
     */
    private void requirePlanPeriod(YearMonth fromPeriod) {
        CalendarRange.within(fromPeriod, "fromPeriod");
        if (fromPeriod.isBefore(currentPeriod())) {
            throw new InvalidRequestException(
                    ErrorCode.GOAL_PLAN_PERIOD_PAST,
                    "the plan changes from the current month forwards; correct a past month with a"
                            + " contribution",
                    Map.of("field", "fromPeriod"));
        }
        if (fromPeriod.isAfter(currentPeriod().plusMonths(MAXIMUM_PLAN_LEAD_MONTHS))) {
            throw new InvalidRequestException(
                    ErrorCode.GOAL_PLAN_PERIOD_TOO_FAR,
                    "the plan can change at most "
                            + MAXIMUM_PLAN_LEAD_MONTHS
                            + " months ahead of the current month",
                    Map.of("field", "fromPeriod"));
        }
    }

    /**
     * Replaces every step at or after {@code fromPeriod} with this amount, and marks the goal so
     * its version moves when the caller saves it. The one plan writer {@link #setPlan} and {@link
     * #update} share.
     *
     * @return whether the plan changed; when it did not, nothing was written
     * @throws ConflictException {@code goal-limit-reached} past the step cap
     */
    private boolean writePlan(UUID householdId, Goal goal, YearMonth fromPeriod, Money amount) {
        GoalLedger ledger = ledgers(householdId, List.of(goal)).get(goal.id());
        List<PlanStep> planned = ledger.stepsWith(fromPeriod, amount);
        if (planned.equals(ledger.steps())) {
            return false;
        }
        if (planned.size() > MAXIMUM_PLAN_STEPS_PER_GOAL) {
            throw new ConflictException(
                    ErrorCode.GOAL_LIMIT_REACHED,
                    "a goal's plan is limited to " + MAXIMUM_PLAN_STEPS_PER_GOAL + " steps");
        }
        steps.deleteFrom(householdId, goal.id(), fromPeriod.atDay(1));
        for (PlanStep step : planned) {
            if (!step.fromPeriod().isBefore(fromPeriod)) {
                steps.saveAndFlush(
                        GoalContributionStep.from(goal, step.fromPeriod(), step.monthlyAmount()));
            }
        }
        goal.planChanged(Instant.now(clock));
        return true;
    }

    /**
     * Records money set aside, or — negative — taken out.
     *
     * <p>With {@code fromAccountId} (set aside) the transfer into the goal's account is recorded
     * with it; with {@code intoAccountId} (taken out, #89) the money arriving in that account is: a
     * transfer out of the goal's own account, or a money-in transaction for a goal kept in no
     * account, or nothing more when it is the account the goal is kept in. Either way the
     * contribution owns what it recorded and removing it removes that.
     *
     * @throws ConflictException {@code goal-archived}, {@code goal-limit-reached}, {@code conflict}
     *     for a transaction already attached to a contribution
     * @throws NotFoundException if the transaction is not this household's
     */
    @Transactional
    public ContributionView contribute(UUID actorId, UUID goalId, NewContribution requested) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Goal goal = require(goalId, household.id());
        requireNotArchived(goal);
        ContributionView repeat = alreadyContributed(household.id(), goal, requested);
        if (repeat != null) {
            return repeat;
        }
        requireRoomFor(goal, household.id());

        GoalContribution contribution =
                GoalContribution.to(
                        goal,
                        requireNoLaterThanTomorrow(requested.date()),
                        amount(
                                requested.amount(),
                                goal.currency(),
                                AmountText.Sign.NON_ZERO,
                                "amount"));
        contribution.annotate(requested.note());
        if (requested.fromAccountId() != null && requested.intoAccountId() != null) {
            throw refused(
                    "money is set aside from an account or taken out into one",
                    "one-or-the-other",
                    "intoAccountId");
        }
        if (requested.transactionId() != null) {
            if (requested.fromAccountId() != null) {
                throw invalid("a linked transaction is already in its account", "fromAccountId");
            }
            if (requested.intoAccountId() != null) {
                throw invalid("a linked transaction is already in its account", "intoAccountId");
            }
            UUID linked =
                    requireUnattachedTransaction(requested.transactionId(), household.id(), null);
            Transaction row = requireLinkRule(goal, linked, contribution.amount(), household.id());
            if (contribution.amount().signum() < 0) {
                // A withdrawal is never re-amounted: a larger one would offset more of notInPlan
                // than was taken out, and What's left and the check-in surplus would read high
                // (the security review of 93a31058, M1). It must match its row.
                if (contribution.amount().abs().compareTo(row.amount().abs()) != 0) {
                    throw new InvalidRequestException(
                            ErrorCode.VALIDATION_FAILED,
                            "a linked withdrawal is the amount of the row it links",
                            Map.of("field", "amount", "reason", "link-amount"));
                }
            } else {
                // Money set aside takes the row's amount on create (ADR-0093, D9): more set aside
                // only lowers What's left.
                contribution.correctAmount(Money.of(row.amount().abs(), goal.currency()), goal);
            }
            contribution.evidencedBy(linked);
        }
        List<String> offered = requested.bankMatchTokens();
        boolean usesBankRows = offered != null && !offered.isEmpty();
        if (usesBankRows && requested.transactionId() != null) {
            throw invalid("a transaction is linked or a bank row used, not both", "transactionId");
        }
        ClaimedRows rows = ClaimedRows.none();
        if (requested.fromAccountId() != null) {
            rows =
                    recordFrom(
                            actorId,
                            household.id(),
                            goal,
                            contribution,
                            requested.fromAccountId(),
                            offered);
        }
        if (requested.intoAccountId() != null) {
            rows =
                    recordInto(
                            actorId,
                            household,
                            goal,
                            contribution,
                            requested.intoAccountId(),
                            offered);
        }
        if (usesBankRows
                && requested.fromAccountId() == null
                && requested.intoAccountId() == null) {
            // No leg for a token to fit.
            rows = bankRows.claim(household.id(), offered, contribution.contributedOn());
        }
        rows.requireAllUsed();

        GoalContribution saved = saveContribution(contribution);
        log.info(
                "goal contribution recorded householdId={} goalId={} contributionId={}"
                        + " byUserId={} recordedTransfer={}",
                household.id(),
                goalId,
                saved.id(),
                actorId,
                saved.recordedTransaction());
        return contributionView(goal, saved);
    }

    /**
     * The contribution already recorded when this request is a repeat of one that succeeded with
     * bank rows: on this goal, for the same amount and note, its movement holding every row the
     * tokens name in the accounts sent. Null when not.
     */
    private ContributionView alreadyContributed(
            UUID householdId, Goal goal, NewContribution requested) {
        UUID named =
                requested.fromAccountId() != null
                        ? requested.fromAccountId()
                        : requested.intoAccountId();
        if (requested.bankMatchTokens() == null
                || requested.bankMatchTokens().isEmpty()
                || requested.transactionId() != null
                || requested.fromAccountId() != null && requested.intoAccountId() != null
                || named == null) {
            return null;
        }
        UUID keptIn = goal.accountId().orElse(null);
        // Accounts before rows, as recording takes them.
        lockedPair(householdId, named, keptIn);
        List<Transaction> rows = bankRows.lockNamed(householdId, requested.bankMatchTokens());
        Set<UUID> offered = rows.stream().map(Transaction::id).collect(Collectors.toSet());
        List<UUID> ids = new ArrayList<>();
        for (Transaction row : rows) {
            ids.add(row.id());
            row.transferGroupId()
                    .ifPresent(
                            group ->
                                    transactions
                                            .findTransferLegs(householdId, group)
                                            .forEach(leg -> ids.add(leg.id())));
        }
        java.math.BigDecimal amount =
                amount(requested.amount(), goal.currency(), AmountText.Sign.NON_ZERO, "amount")
                        .amount();
        for (GoalContribution existing : contributions.findByTransactions(householdId, ids)) {
            Transaction linked =
                    transactions
                            .findByIdAndHouseholdId(
                                    existing.transactionId().orElseThrow(), householdId)
                            .orElseThrow();
            List<Transaction> movement =
                    linked.transferGroupId()
                            .map(group -> transactions.findTransferLegs(householdId, group))
                            .orElseGet(() -> List.of(linked));
            boolean same =
                    existing.goalId().equals(goal.id())
                            && existing.amount().compareTo(amount) == 0
                            && BankRows.sameNote(existing.note().orElse(null), requested.note())
                            && rows.stream()
                                    .allMatch(
                                            row ->
                                                    movement.stream()
                                                            .anyMatch(
                                                                    leg ->
                                                                            leg.id()
                                                                                    .equals(
                                                                                            row
                                                                                                    .id())))
                            && movement.stream()
                                    .allMatch(
                                            leg ->
                                                    (leg.accountId().equals(named)
                                                                    || leg.accountId()
                                                                            .equals(keptIn))
                                                            && (offered.contains(leg.id())
                                                                    || !leg.isFromBank()
                                                                            && leg.date()
                                                                                    .equals(
                                                                                            requested
                                                                                                    .date())));
            if (same) {
                return contributionViews(goal, List.of(existing)).getFirst();
            }
        }
        return null;
    }

    /**
     * "Set money aside, From an account": a transfer from it into the account the goal is kept in,
     * recorded with the contribution, or nothing more when it is that account — the money is
     * already there (docs/features/money-flow.md, step 3).
     */
    private ClaimedRows recordFrom(
            UUID actorId,
            UUID householdId,
            Goal goal,
            GoalContribution contribution,
            UUID fromAccountId,
            List<String> offered) {
        if (contribution.amount().signum() < 0) {
            throw refused("money taken out is not set aside from an account", "withdrawal");
        }
        UUID keptIn =
                goal.accountId()
                        .orElseThrow(
                                () ->
                                        refused(
                                                "this goal is kept in no account",
                                                "goal-not-kept-in-an-account"));
        Account from = lockedPair(householdId, fromAccountId, keptIn);
        if (from.isArchived()) {
            throw new ConflictException(
                    ErrorCode.ACCOUNT_ARCHIVED,
                    "the account is archived; un-archive it to record against it");
        }
        if (!from.currency().equals(goal.currency())) {
            throw refused("this account is in a different currency", "currency-mismatch");
        }
        if (from.id().equals(keptIn)) {
            return bankRows.claim(householdId, offered, contribution.contributedOn());
        }
        ClaimedRows rows = bankRows.claim(householdId, offered, contribution.contributedOn());
        TransferView moved =
                transfers.create(
                        actorId,
                        new NewTransfer(
                                from.id(),
                                keptIn,
                                contribution.contributedOn(),
                                plain(contribution.amount()),
                                null,
                                null),
                        rows);
        Transaction arrived = transfers.arrivingLeg(householdId, moved.id());
        contribution.on(arrived.date());
        contribution.recordedWith(arrived.id());
        return rows;
    }

    /**
     * The account a goal is kept in, or empty, for a writer that must lock every account it will
     * touch in one id order (a check-in's Finish).
     *
     * @throws NotFoundException for a goal that is not this household's
     */
    @Transactional(readOnly = true)
    public java.util.Optional<UUID> keptInAccount(UUID actorId, UUID goalId) {
        Household household = memberships.requireMembership(actorId).household();
        return require(goalId, household.id()).accountId();
    }

    /**
     * Locks the accounts a check-in's surplus to this goal will touch, in the order every goal
     * writer takes them, <b>before</b> the check-in locks any debt (accounts, debts, bills).
     *
     * @throws NotFoundException for a goal or account that is not this household's
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockAccountsFirst(UUID actorId, UUID goalId, UUID accountId) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Goal goal = require(goalId, household.id());
        lockedPair(household.id(), accountId, goal.accountId().orElse(null));
    }

    /**
     * "Take money out, Into an account" (#89): the mirror of {@link #recordFrom}. A transfer out of
     * the account the goal is kept in into it, recorded with the withdrawal and linked to the
     * leaving leg; for a goal kept in no account, a money-in transaction in it; nothing more when
     * it is the account the goal is kept in — the money never left.
     *
     * <p>The account is re-read through the household <b>under its row lock</b> (and the goal's own
     * account with it, in id order), never trusted because a request named it.
     */
    private ClaimedRows recordInto(
            UUID actorId,
            Household household,
            Goal goal,
            GoalContribution contribution,
            UUID intoAccountId,
            List<String> offered) {
        UUID householdId = household.id();
        if (contribution.amount().signum() > 0) {
            throw refused(
                    "money set aside is not taken out into an account",
                    "not-a-withdrawal",
                    "intoAccountId");
        }
        UUID keptIn = goal.accountId().orElse(null);
        Account into = lockedPair(householdId, intoAccountId, keptIn);
        if (into.isArchived()) {
            throw new ConflictException(
                    ErrorCode.ACCOUNT_ARCHIVED,
                    "the account is archived; un-archive it to record against it");
        }
        if (!into.currency().equals(goal.currency())) {
            throw refused(
                    "this account is in a different currency",
                    "currency-mismatch",
                    "intoAccountId");
        }
        ClaimedRows rows = bankRows.claim(householdId, offered, contribution.contributedOn());
        if (into.id().equals(keptIn)) {
            return rows;
        }
        Money taken = Money.of(contribution.amount().negate(), goal.currency());
        if (keptIn != null) {
            TransferView moved =
                    transfers.create(
                            actorId,
                            new NewTransfer(
                                    keptIn,
                                    into.id(),
                                    contribution.contributedOn(),
                                    plain(taken.amount()),
                                    null,
                                    null),
                            rows);
            Transaction left = transfers.leavingLeg(householdId, moved.id());
            contribution.on(left.date());
            contribution.recordedWith(left.id());
            return rows;
        }
        Transaction deposit = rows.take(into.id(), taken.amount()).orElse(null);
        if (deposit != null) {
            // The bank's row: linked, not recorded, so removing the withdrawal leaves it.
            contribution.on(deposit.date());
            contribution.evidencedBy(deposit.id());
            return rows;
        }
        contribution.recordedWith(
                ledger.recordDepositLocked(
                                household,
                                new PlannedDeposit(
                                        into.id(), contribution.contributedOn(), taken, null),
                                "intoAccountId")
                        .id());
        return rows;
    }

    /**
     * Locks the named account and, when there is one, the goal's own, in id order, and returns the
     * named one fresh. Two writers taking the same pair take them in the same order.
     */
    private Account lockedPair(UUID householdId, UUID named, UUID keptIn) {
        if (keptIn == null || keptIn.equals(named)) {
            return requireAccountLocked(named, householdId);
        }
        if (named.compareTo(keptIn) < 0) {
            Account locked = requireAccountLocked(named, householdId);
            accounts.findByIdAndHouseholdIdForUpdate(keptIn, householdId);
            return locked;
        }
        accounts.findByIdAndHouseholdIdForUpdate(keptIn, householdId);
        return requireAccountLocked(named, householdId);
    }

    /**
     * A transfer marked "Counts toward a goal": the transfer and a contribution of what arrived,
     * dated the transfer's date and linked to its arriving leg, in one save.
     *
     * @throws NotFoundException for a goal, or either account, that is not this household's
     * @throws ConflictException {@code goal-archived}, {@code goal-limit-reached}
     * @throws InvalidRequestException {@code validation-failed} naming {@code goalId} for a goal in
     *     another currency than the account the money arrives in
     */
    @Transactional
    public TransferView recordTransferToward(UUID actorId, UUID goalId, NewTransfer requested) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Goal goal = require(goalId, household.id());
        requireNotArchived(goal);
        requireRoomFor(goal, household.id());
        requireNoLaterThanTomorrow(requested.date());
        if (requested.toAccountId() == null) {
            throw invalid("an account is required", "toAccountId");
        }
        Account to = requireAccount(requested.toAccountId(), household.id());
        if (!to.currency().equals(goal.currency())) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "the goal is in a different currency from the account the money arrives in",
                    Map.of("field", "goalId", "reason", "currency-mismatch"));
        }

        TransferView moved = transfers.create(actorId, requested);
        Transaction arrived = transfers.arrivingLeg(household.id(), moved.id());
        GoalContribution contribution =
                GoalContribution.to(
                        goal, arrived.date(), Money.of(arrived.amount(), goal.currency()));
        contribution.recordedWith(arrived.id());
        GoalContribution saved = saveContribution(contribution);
        log.info(
                "transfer counted toward a goal householdId={} goalId={} contributionId={}"
                        + " transferGroupId={} byUserId={}",
                household.id(),
                goalId,
                saved.id(),
                moved.id(),
                actorId);
        return moved;
    }

    /**
     * Records a completed weekly check-in's surplus against a goal, dated today, with provenance
     * {@code CHECK_IN} (docs/features/weekly-check-in.md, decision 5).
     *
     * <p><b>The same path as {@link #contribute}</b>: the role checked first, the goal resolved
     * through the household, the archived refusal and the per-goal cap. Positive only, with no note
     * and no transaction: a surplus is money the household decided to set aside, not a charge.
     *
     * @throws ConflictException {@code goal-archived}, {@code goal-limit-reached}
     */
    @Transactional
    public ContributionView contributeFromCheckIn(UUID actorId, UUID goalId, Money amount) {
        return contributeFromCheckIn(actorId, goalId, amount, null);
    }

    /**
     * The same, <b>from an account</b> (#89): with {@code fromAccountId} the surplus is also
     * recorded as a transfer into the goal's account, as a contribution's <i>From</i> records it,
     * in the same database transaction (or nothing more when it is the goal's own account). The
     * account is the one the person named when answering, re-read through the household and under
     * its row lock here.
     *
     * @param fromAccountId the account the surplus comes from, or null for the contribution alone
     * @throws InvalidRequestException {@code goal-not-kept-in-an-account} for a goal with nowhere
     *     to move the money to
     */
    @Transactional
    public ContributionView contributeFromCheckIn(
            UUID actorId, UUID goalId, Money amount, UUID fromAccountId) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Goal goal = require(goalId, household.id());
        requireNotArchived(goal);
        if (contributions.countByHouseholdIdAndGoalId(household.id(), goal.id())
                >= MAXIMUM_CONTRIBUTIONS_PER_GOAL) {
            throw new ConflictException(
                    ErrorCode.GOAL_LIMIT_REACHED,
                    "a goal is limited to " + MAXIMUM_CONTRIBUTIONS_PER_GOAL + " contributions");
        }
        GoalContribution drafted = GoalContribution.fromCheckIn(goal, LocalDate.now(clock), amount);
        if (fromAccountId != null) {
            recordFrom(actorId, household.id(), goal, drafted, fromAccountId, null);
        }
        GoalContribution saved = saveContribution(drafted);
        log.info(
                "goal contribution recorded from a check-in householdId={} goalId={}"
                        + " contributionId={} byUserId={} recordedTransfer={}",
                household.id(),
                goalId,
                saved.id(),
                actorId,
                saved.recordedTransaction());
        return contributionView(goal, saved);
    }

    /**
     * Corrects a contribution. Three-way on {@code note} and {@code transactionId}. A contribution
     * of the right household but another goal is a {@code 404} (threat model, attack 4).
     */
    @Transactional
    public ContributionView correct(
            UUID actorId, UUID goalId, UUID contributionId, ContributionChanges changes) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Goal goal = require(goalId, household.id());
        GoalContribution contribution = requireContribution(contributionId, goal, household.id());
        requireCurrentVersion(contribution.version(), changes.version(), "contribution");
        if (contribution.recordedTransaction()
                && (changes.date() != null
                        || changes.amount() != null
                        || !(changes.transactionId() instanceof Change.Unchanged<UUID>))) {
            throw new ConflictException(
                    ErrorCode.CONFLICT,
                    "this was recorded with its transfer; change the transfer instead");
        }

        java.math.BigDecimal amountBefore = contribution.amount();
        if (changes.date() != null) {
            contribution.on(requireNoLaterThanTomorrow(changes.date()));
        }
        if (changes.amount() != null) {
            contribution.correctAmount(
                    amount(changes.amount(), goal.currency(), AmountText.Sign.NON_ZERO, "amount"),
                    goal);
        }
        switch (changes.note()) {
            case Change.Unchanged<String> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<String> ignored -> contribution.annotate(null);
            case Change.SetTo<String> written -> contribution.annotate(written.value());
        }
        boolean ruleChecked = false;
        switch (changes.transactionId()) {
            case Change.Unchanged<UUID> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<UUID> ignored -> contribution.evidencedBy(null);
            case Change.SetTo<UUID> linked -> {
                UUID row =
                        requireUnattachedTransaction(
                                linked.value(), household.id(), contribution.id());
                if (!contribution.transactionId().map(row::equals).orElse(false)) {
                    // A new link follows the shared rule; one made before 0.12.0 is left alone.
                    requireLinkRule(goal, row, contribution.amount(), household.id());
                    ruleChecked = true;
                }
                contribution.evidencedBy(row);
            }
        }

        boolean reamounted = contribution.amount().compareTo(amountBefore) != 0;
        if (reamounted
                && !ruleChecked
                && !contribution.recordedTransaction()
                && contribution.transactionId().isPresent()) {
            // A linked contribution whose amount or sign changes is judged again by the shared
            // rule, with its new sign: a set-aside linked to money in cannot become a withdrawal
            // that offsets notInPlan (the review of f4cd4178, N1). Resending the id it already
            // links does not skip this: only a rule run above on a new link does (L1).
            requireLinkRule(
                    goal,
                    contribution.transactionId().get(),
                    contribution.amount(),
                    household.id());
        }
        boolean relinkedOrReamounted =
                reamounted || changes.transactionId() instanceof Change.SetTo<UUID>;
        if (relinkedOrReamounted
                && contribution.amount().signum() < 0
                && !contribution.recordedTransaction()
                && contribution.transactionId().isPresent()) {
            // The same rule as on create (M1): a linked withdrawal is its row's amount.
            Transaction row =
                    transactions
                            .findByIdAndHouseholdId(
                                    contribution.transactionId().get(), household.id())
                            .orElseThrow(() -> new NotFoundException("no such transaction"));
            if (contribution.amount().abs().compareTo(row.amount().abs()) != 0) {
                throw new InvalidRequestException(
                        ErrorCode.VALIDATION_FAILED,
                        "a linked withdrawal is the amount of the row it links",
                        Map.of("field", "amount", "reason", "link-amount"));
            }
        }
        GoalContribution saved = saveContribution(contribution);
        log.info(
                "goal contribution corrected householdId={} goalId={} contributionId={}"
                        + " byUserId={}",
                household.id(),
                goalId,
                contributionId,
                actorId);
        return contributionView(goal, saved);
    }

    /**
     * A withdrawal's deposit edited in Transactions (#176, G5): the money a withdrawal recorded
     * arriving in an account is the withdrawal, so its amount and date follow the row, as they
     * follow a transfer a contribution recorded (TransferService).
     *
     * @throws InvalidRequestException {@code validation-failed}, reason {@code plan-row-direction},
     *     for a deposit that would become money out
     */
    @EventListener
    @Order(40)
    @Transactional(propagation = Propagation.MANDATORY)
    public void on(LedgerRowChange.Amended amended) {
        Transaction row = amended.row();
        if (row.amount().compareTo(amended.previousAmount()) == 0
                && row.date().equals(amended.previousDate())) {
            return;
        }
        GoalContribution withdrawal =
                contributions
                        .findByTransaction(amended.householdId(), row.id())
                        .filter(GoalContribution::recordedTransaction)
                        .filter(found -> found.amount().signum() < 0)
                        .orElse(null);
        if (withdrawal == null) {
            return;
        }
        if (row.amount().signum() <= 0) {
            throw LedgerRowChange.directionKept();
        }
        withdrawal.followWithdrawal(row.date(), row.amount().negate());
        contributions.saveAndFlush(withdrawal);
        log.info(
                "goal withdrawal followed its row householdId={} goalId={} contributionId={}",
                amended.householdId(),
                withdrawal.goalId(),
                withdrawal.id());
    }

    /**
     * Removes one contribution. A transfer recorded with it goes too, because the two are one
     * movement; a transaction it was merely linked to is untouched.
     */
    @Transactional
    public void removeContribution(UUID actorId, UUID goalId, UUID contributionId) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Goal goal = require(goalId, household.id());
        removeContribution(actorId, household, goal, contributionId);
    }

    /**
     * The removal on an already-resolved goal: a goal's, or a bill fund's through {@code BillFunds}
     * (ADR-0093). Package-private, so nothing outside the engine names a fund here.
     */
    void removeContribution(UUID actorId, Household household, Goal goal, UUID contributionId) {
        UUID goalId = goal.id();
        // Accounts first, in id order, then the contribution: a transfer's edit takes the accounts
        // and then the contribution it follows, so taking them the other way round would deadlock.
        lockAccountsOfRecordedMovement(
                requireContribution(contributionId, goal, household.id()), household.id());
        GoalContribution contribution =
                requireContributionLocked(contributionId, goal, household.id());
        Transaction recorded =
                contribution.recordedTransaction()
                        ? transactions
                                .findByIdAndHouseholdId(
                                        contribution.transactionId().orElseThrow(), household.id())
                                .orElse(null)
                        : null;
        UUID recordedTransfer = recorded == null ? null : recorded.transferGroupId().orElse(null);
        if (recordedTransfer != null) {
            // Same rule, same lock-and-re-read, as deleteRecordedUnlessSettled: the legs loaded
            // while locking accounts may predate a reconcile or bank match that has committed.
            // A bank leg is detached, not deleted (rule 30), so only the others are checked.
            settledGuard.lockAndRequireNotSettled(
                    transactions.findTransferLegs(household.id(), recordedTransfer).stream()
                            .filter(leg -> !leg.isFromBank())
                            .toList(),
                    ErrorCode.GOAL_CONTRIBUTION_TRANSACTION_LINKED);
        }
        contributions.delete(contribution);
        if (recordedTransfer != null) {
            transfers.delete(actorId, recordedTransfer);
        } else if (recorded != null) {
            // A money-in transaction a withdrawal recorded (#89): the same movement, so it goes.
            ledger.deleteRecordedUnlessSettled(
                    household.id(), recorded.id(), ErrorCode.GOAL_CONTRIBUTION_TRANSACTION_LINKED);
        }
        log.info(
                "goal contribution removed householdId={} goalId={} contributionId={}"
                        + " byUserId={}",
                household.id(),
                goalId,
                contributionId,
                actorId);
    }

    // ------------------------------------------------------------------ a bill's fund (ADR-0093)

    /**
     * A set-aside into a bill's fund, on an already-resolved fund (package-private: only {@code
     * BillFunds} calls it). From another account it records a transfer into the savings account,
     * linked to its arriving leg and owned by the contribution; from the savings account itself it
     * is an earmark, the contribution alone. Labelled with the month of {@code date}, fixed from
     * here on (N1).
     *
     * @throws ConflictException {@code goal-limit-reached}, {@code account-archived}
     */
    GoalContribution setAsideIntoFund(
            UUID actorId,
            Household household,
            Goal fund,
            LocalDate date,
            Money amount,
            UUID fromAccountId) {
        requireFund(fund);
        requireRoomFor(fund, household.id());
        if (!amount.isPositive()) {
            throw invalid("a set-aside is more than zero", "amount");
        }
        GoalContribution contribution = GoalContribution.to(fund, date, amount);
        YearMonth label = YearMonth.from(date);
        recordFrom(actorId, household.id(), fund, contribution, fromAccountId, null);
        contribution.labelAs(label);
        return saveContribution(contribution);
    }

    /**
     * A set-aside that links the bank's money-in row in the savings account (D9): not owned, at the
     * row's amount, labelled {@code label}. The shared link rule and the one-owner checks apply as
     * for any goal.
     */
    GoalContribution linkIntoFund(
            Household household, Goal fund, UUID transactionId, YearMonth label) {
        requireFund(fund);
        requireRoomFor(fund, household.id());
        UUID linked = requireUnattachedTransaction(transactionId, household.id(), null);
        Transaction row = requireLinkRule(fund, linked, java.math.BigDecimal.ONE, household.id());
        GoalContribution contribution =
                GoalContribution.to(fund, row.date(), Money.of(row.amount(), fund.currency()));
        contribution.evidencedBy(linked);
        contribution.labelAs(label);
        return saveContribution(contribution);
    }

    /** Whether this set-aside is one of this fund's (another fund's is a {@code 404}). */
    boolean holdsContribution(UUID contributionId, Goal fund, UUID householdId) {
        requireFund(fund);
        return contributions.findInGoal(contributionId, fund.id(), householdId).isPresent();
    }

    /** Every set-aside of these funds (one bill's), newest first, paged in the query (L7). */
    org.springframework.data.domain.Page<GoalContribution> fundsHistory(
            UUID householdId, List<Goal> funds, int page, int size) {
        funds.forEach(GoalService::requireFund);
        return contributions.findHistoryOfGoals(
                householdId, funds.stream().map(Goal::id).toList(), pageable(page, size));
    }

    /** A fund's set-aside by id, or empty when it is not this fund's. */
    java.util.Optional<GoalContribution> fundContribution(
            UUID contributionId, Goal fund, UUID householdId) {
        requireFund(fund);
        return contributions.findInGoal(contributionId, fund.id(), householdId);
    }

    /** A fund's set-asides, newest first, for the bill's list. */
    org.springframework.data.domain.Page<GoalContribution> fundHistory(
            UUID householdId, Goal fund, int page, int size) {
        requireFund(fund);
        return contributions.findHistory(householdId, fund.id(), pageable(page, size));
    }

    /**
     * Replaces a fund's plan from {@code fromPeriod} on (D-steps): the same writer a goal's plan
     * uses, without the lead-month rule, which a cycle's end may pass.
     */
    void writeFundPlan(UUID householdId, Goal fund, YearMonth fromPeriod, Money amount) {
        requireFund(fund);
        GoalLedger ledger = ledgers(householdId, List.of(fund)).get(fund.id());
        List<PlanStep> planned = ledger.stepsWith(fromPeriod, amount);
        if (planned.equals(ledger.steps())) {
            return;
        }
        steps.deleteFrom(householdId, fund.id(), fromPeriod.atDay(1));
        for (PlanStep step : planned) {
            if (!step.fromPeriod().isBefore(fromPeriod)) {
                steps.saveAndFlush(
                        GoalContributionStep.from(fund, step.fromPeriod(), step.monthlyAmount()));
            }
        }
    }

    /**
     * What goals kept in this account have saved, unarchived ones, never below zero each: the part
     * of its balance a fund's earmark or <i>Already saved</i> cannot claim (M4, N6).
     */
    Money savedByGoalsKeptIn(UUID householdId, UUID accountId, Currency currency) {
        List<Goal> kept = new ArrayList<>();
        for (Goal goal : goals.findAllForHousehold(householdId)) {
            if (!goal.isArchived()
                    && goal.currency().equals(currency)
                    && goal.accountId().map(accountId::equals).orElse(false)) {
                kept.add(goal);
            }
        }
        Money total = Money.zero(currency);
        for (GoalLedger ledger : ledgers(householdId, kept).values()) {
            Money saved = ledger.saved();
            if (saved.isPositive()) {
                total = total.plus(saved);
            }
        }
        return total;
    }

    /** Whether any unarchived goal is kept in this account: the form says so. */
    boolean anyGoalKeptIn(UUID householdId, UUID accountId) {
        for (Goal goal : goals.findAllForHousehold(householdId)) {
            if (!goal.isArchived() && goal.accountId().map(accountId::equals).orElse(false)) {
                return true;
            }
        }
        return false;
    }

    private static void requireFund(Goal fund) {
        if (fund == null || !fund.isFund()) {
            throw new IllegalArgumentException("a bill's fund is required");
        }
    }

    // --------------------------------------------------------------------------------- previews

    /**
     * What this goal would report with the plan, target, month or starting amount substituted.
     * <b>Writes nothing.</b> Built from the same ledger and the same {@link GoalLedger#stepsWith}
     * the writes use, so a preview cannot disagree with what saving then reports.
     *
     * <p>A {@code POST}, so the amount travels in a body rather than a URL every layer logs; and
     * therefore a write as far as roles go, refused to a {@code VIEWER}, who never sees the dialogs
     * it serves.
     */
    @Transactional(readOnly = true)
    public GoalView preview(UUID actorId, UUID goalId, GoalPreview requested) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Goal goal = require(goalId, household.id());
        Currency currency = goal.currency();
        GoalLedger ledger = ledgers(household.id(), List.of(goal)).get(goal.id());

        Money target =
                requested.targetAmount() == null
                        ? ledger.target()
                        : amount(
                                requested.targetAmount(),
                                currency,
                                AmountText.Sign.POSITIVE,
                                "targetAmount");
        Money start =
                requested.startingAmount() == null
                        ? ledger.startingAmount()
                        : amount(
                                requested.startingAmount(),
                                currency,
                                AmountText.Sign.NOT_NEGATIVE,
                                "startingAmount");
        YearMonth month =
                switch (requested.targetMonth()) {
                    case Change.Unchanged<YearMonth> ignored -> ledger.targetMonth();
                    case Change.Cleared<YearMonth> ignored -> null;
                    case Change.SetTo<YearMonth> set ->
                            CalendarRange.within(set.value(), "targetMonth");
                };
        List<PlanStep> plan =
                requested.monthlyAmount() == null
                        ? ledger.steps()
                        : ledger.stepsWith(
                                currentPeriod(),
                                amount(
                                        requested.monthlyAmount(),
                                        currency,
                                        AmountText.Sign.NOT_NEGATIVE,
                                        "monthlyAmount"));
        GoalLedger substituted =
                new GoalLedger(
                        target, start, month, plan, ledger.recorded(), ledger.recordedByCheckIn());

        return new GoalView(
                goal.id(),
                goal.name(),
                currency,
                target,
                month,
                start,
                goal.accountId().orElse(null),
                goal.isArchived(),
                GoalProjection.figures(substituted, currentPeriod()),
                goal.createdAt(),
                goal.updatedAt(),
                goal.version());
    }

    /**
     * Pure arithmetic for the add form, before a goal exists. <b>Reads no household data</b> and
     * writes nothing, so it discloses nothing because it knows nothing. A {@code POST} for the
     * reason {@link #preview} is.
     */
    @Transactional(readOnly = true)
    public DraftView previewDraft(UUID actorId, DraftGoal draft) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Currency currency =
                draft.currency() == null
                        ? household.baseCurrency()
                        : currencyNamed(draft.currency());
        Money start =
                draft.startingAmount() == null
                        ? Money.zero(currency)
                        : amount(
                                draft.startingAmount(),
                                currency,
                                AmountText.Sign.NOT_NEGATIVE,
                                "startingAmount");
        List<PlanStep> plan =
                draft.monthlyAmount() == null
                        ? List.of()
                        : List.of(
                                new PlanStep(
                                        currentPeriod(),
                                        amount(
                                                draft.monthlyAmount(),
                                                currency,
                                                AmountText.Sign.NOT_NEGATIVE,
                                                "monthlyAmount")));
        GoalLedger ledger =
                new GoalLedger(
                        amount(
                                draft.targetAmount(),
                                currency,
                                AmountText.Sign.POSITIVE,
                                "targetAmount"),
                        start,
                        CalendarRange.within(draft.targetMonth(), "targetMonth"),
                        plan,
                        Map.of());
        return new DraftView(currency, GoalProjection.figures(ledger, currentPeriod()));
    }

    // -------------------------------------------------------------------------------- internals

    private GoalView setArchived(UUID actorId, UUID goalId, boolean archived) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Goal goal = require(goalId, household.id());
        if (archived) {
            goal.archive();
        } else {
            goal.unarchive();
        }
        Goal saved = saveDistinctly(goal);
        log.info(
                "goal {} householdId={} goalId={} byUserId={}",
                archived ? "archived" : "unarchived",
                household.id(),
                goalId,
                actorId);
        return view(household.id(), saved);
    }

    private void apply(Goal goal, String name, String targetAmount, String startingAmount) {
        if (name != null) {
            goal.rename(name);
        }
        if (targetAmount != null) {
            goal.retarget(
                    amount(
                            targetAmount,
                            goal.currency(),
                            AmountText.Sign.POSITIVE,
                            "targetAmount"));
        }
        if (startingAmount != null) {
            goal.startFrom(
                    amount(
                            startingAmount,
                            goal.currency(),
                            AmountText.Sign.NOT_NEGATIVE,
                            "startingAmount"));
        }
    }

    private GoalView view(UUID householdId, Goal goal) {
        return views(householdId, List.of(goal)).getFirst();
    }

    /** Views in the order given, with every goal's ledger read in two batched queries. */
    private List<GoalView> views(UUID householdId, List<Goal> found) {
        if (found.isEmpty()) {
            return List.of();
        }
        Map<UUID, GoalLedger> ledgers = ledgers(householdId, found);
        YearMonth current = currentPeriod();
        List<GoalView> views = new ArrayList<>(found.size());
        for (Goal goal : found) {
            GoalLedger ledger = ledgers.get(goal.id());
            views.add(
                    new GoalView(
                            goal.id(),
                            goal.name(),
                            goal.currency(),
                            goal.targetAmount(),
                            goal.targetMonth().orElse(null),
                            goal.startingAmount(),
                            goal.accountId().orElse(null),
                            goal.isArchived(),
                            GoalProjection.figures(ledger, current),
                            goal.createdAt(),
                            goal.updatedAt(),
                            goal.version()));
        }
        return List.copyOf(views);
    }

    /**
     * Each goal's ledger: its plan in one query and its contributions, summed per month, in one
     * more. <b>The only way figures are read</b>, for a list, a detail page and the summary alike.
     */
    Map<UUID, GoalLedger> ledgers(UUID householdId, Collection<Goal> found) {
        Map<UUID, GoalLedger> ledgers = new HashMap<>();
        if (found.isEmpty()) {
            return ledgers;
        }
        List<UUID> ids = found.stream().map(Goal::id).toList();
        Map<UUID, Goal> byId = new HashMap<>();
        Map<UUID, List<PlanStep>> plans = new HashMap<>();
        Map<UUID, Map<YearMonth, Money>> recorded = new HashMap<>();
        Map<UUID, Map<YearMonth, Money>> byCheckIn = new HashMap<>();
        for (Goal goal : found) {
            byId.put(goal.id(), goal);
            plans.put(goal.id(), new ArrayList<>());
            recorded.put(goal.id(), new HashMap<>());
            byCheckIn.put(goal.id(), new HashMap<>());
        }
        for (GoalContributionStep step : steps.findForGoals(householdId, ids)) {
            Goal goal = byId.get(step.goalId());
            plans.get(goal.id())
                    .add(
                            new PlanStep(
                                    step.fromPeriod(),
                                    Money.of(step.monthlyAmount(), goal.currency())));
        }
        for (GoalPeriodTotal total : contributions.totalsByPeriod(householdId, ids)) {
            Goal goal = byId.get(total.goalId());
            YearMonth month = YearMonth.from(total.period());
            Money sum = Money.of(total.total(), goal.currency());
            // One row per provenance: `recorded` holds every one of them, as `saved` always has,
            // and the check-in's part is also held apart for the fifth term (decision 6).
            recorded.get(goal.id()).merge(month, sum, Money::plus);
            if (total.provenance() == ContributionProvenance.CHECK_IN) {
                byCheckIn.get(goal.id()).merge(month, sum, Money::plus);
            }
        }
        for (Goal goal : found) {
            ledgers.put(
                    goal.id(),
                    new GoalLedger(
                            goal.targetAmount(),
                            goal.startingAmount(),
                            goal.targetMonth().orElse(null),
                            plans.get(goal.id()),
                            recorded.get(goal.id()),
                            byCheckIn.get(goal.id())));
        }
        return ledgers;
    }

    private ContributionView contributionView(Goal goal, GoalContribution contribution) {
        return contributionViews(goal, List.of(contribution)).getFirst();
    }

    /** The views, with the account each one's transfer left, in one query for the lot. */
    private List<ContributionView> contributionViews(Goal goal, List<GoalContribution> found) {
        List<UUID> linked = new ArrayList<>();
        for (GoalContribution contribution : found) {
            contribution.transactionId().ifPresent(linked::add);
        }
        Map<UUID, TransactionAccount> from = new HashMap<>();
        if (!linked.isEmpty()) {
            for (TransactionAccount other :
                    transactions.otherLegAccountsOf(goal.householdId(), linked)) {
                from.put(other.transactionId(), other);
            }
        }
        // A withdrawal that recorded a plain deposit has no other leg: the account is its own.
        List<UUID> deposits = new ArrayList<>();
        for (GoalContribution contribution : found) {
            if (contribution.recordedTransaction()
                    && contribution.amount().signum() < 0
                    && !from.containsKey(contribution.transactionId().orElseThrow())) {
                deposits.add(contribution.transactionId().orElseThrow());
            }
        }
        Map<UUID, TransactionAccount> own =
                deposits.isEmpty()
                        ? Map.of()
                        : transactions.accountsOf(goal.householdId(), deposits).stream()
                                .collect(
                                        Collectors.toMap(
                                                TransactionAccount::transactionId, row -> row));
        List<ContributionView> views = new ArrayList<>(found.size());
        for (GoalContribution contribution : found) {
            TransactionAccount other = contribution.transactionId().map(from::get).orElse(null);
            boolean withdrawal = contribution.amount().signum() < 0;
            TransactionAccount into =
                    !withdrawal || !contribution.recordedTransaction()
                            ? null
                            : other != null
                                    ? other
                                    : contribution.transactionId().map(own::get).orElse(null);
            views.add(contributionView(goal, contribution, withdrawal ? null : other, into));
        }
        return views;
    }

    private static ContributionView contributionView(
            Goal goal,
            GoalContribution contribution,
            TransactionAccount from,
            TransactionAccount into) {
        return new ContributionView(
                contribution.id(),
                contribution.goalId(),
                contribution.contributedOn(),
                contribution.period(),
                Money.of(contribution.amount(), goal.currency()),
                contribution.note().orElse(null),
                contribution.transactionId().orElse(null),
                contribution.createdAt(),
                contribution.updatedAt(),
                contribution.version(),
                contribution.recordedTransaction(),
                from == null ? null : from.accountId(),
                from == null ? null : from.accountName(),
                into == null ? null : into.accountId(),
                into == null ? null : into.accountName());
    }

    /** A decimal string for a transfer's amount: no exponent, no trailing zeros. */
    private static String plain(java.math.BigDecimal amount) {
        return amount.stripTrailingZeros().toPlainString();
    }

    private Goal require(UUID goalId, UUID householdId) {
        // Never a bill's fund (ADR-0093): every goal-id path is a 404 for one.
        return goals.findByIdAndHouseholdIdAndBillIdIsNull(goalId, householdId)
                .orElseThrow(() -> new NotFoundException("no such goal"));
    }

    /**
     * Locks, in id order, every account the movement this contribution recorded touches: both legs
     * of its transfer, or the one account of its deposit. Nothing is locked for a contribution that
     * only linked a transaction.
     */
    private void lockAccountsOfRecordedMovement(GoalContribution peeked, UUID householdId) {
        if (!peeked.recordedTransaction()) {
            return;
        }
        Transaction recorded =
                transactions
                        .findByIdAndHouseholdId(peeked.transactionId().orElseThrow(), householdId)
                        .orElse(null);
        if (recorded == null) {
            return;
        }
        java.util.SortedSet<UUID> ids = new java.util.TreeSet<>();
        ids.add(recorded.accountId());
        if (recorded.transferGroupId().isPresent()) {
            for (Transaction leg :
                    transactions.findTransferLegs(householdId, recorded.transferGroupId().get())) {
                ids.add(leg.accountId());
            }
        }
        for (UUID id : ids) {
            accounts.findByIdAndHouseholdIdForUpdate(id, householdId);
        }
    }

    /** The same, locked: a removal queues behind any other write to the contribution. */
    private GoalContribution requireContributionLocked(
            UUID contributionId, Goal goal, UUID householdId) {
        return contributions
                .findInGoalForUpdate(contributionId, goal.id(), householdId)
                .orElseThrow(() -> new NotFoundException("no such contribution"));
    }

    private GoalContribution requireContribution(UUID contributionId, Goal goal, UUID householdId) {
        return contributions
                .findInGoal(contributionId, goal.id(), householdId)
                .orElseThrow(() -> new NotFoundException("no such contribution"));
    }

    /**
     * The account a goal is kept in, resolved through the household (threat model, attack 1). An
     * archived account is accepted: a retired container does not unmake the goal.
     */
    private Account requireAccount(UUID accountId, UUID householdId) {
        return accounts.findByIdAndHouseholdId(accountId, householdId)
                .orElseThrow(() -> new NotFoundException("no such account"));
    }

    /** The same, held until the transaction ends: what a recorded movement is written against. */
    private Account requireAccountLocked(UUID accountId, UUID householdId) {
        return accounts.findByIdAndHouseholdIdForUpdate(accountId, householdId)
                .orElseThrow(() -> new NotFoundException("no such account"));
    }

    /**
     * The transaction a contribution points at, resolved through the household (threat model,
     * attack 2), and attached to no other contribution. The look-up is the readable answer; {@code
     * ux_goal_contributions_transaction_id} is the control.
     *
     * <p><b>One movement, recorded once</b> (money-flow.md): a transfer's two legs are one
     * movement, so a leg whose other leg already carries a contribution is refused too. Both legs
     * are locked before the check, in the order pairing locks its rows ({@link TransactionLocks}),
     * so a link to the other leg or a pairing racing this one waits and is then seen.
     *
     * @param self the contribution being corrected, which may keep its own link; null on create
     */
    private UUID requireUnattachedTransaction(UUID transactionId, UUID householdId, UUID self) {
        // Both legs locked in the shared UUID order, as pairing locks them (#149).
        List<UUID> movement =
                TransactionLocks.lockMovement(transactions, householdId, transactionId);
        UUID named = movement.get(0);
        if (incomeReceipts.existsRecordedBy(householdId, named)) {
            throw new ConflictException(
                    ErrorCode.TRANSACTION_RECORDED_BY_INCOME,
                    "a paycheck recorded this transaction");
        }
        recordedElsewhere.requireNotRecordedByDebtPayment(householdId, named);
        // Locked above, so an attach to a bill or paycheck racing this one waits and is seen
        // (#112).
        recordedElsewhere.requireNotLinkedToBillOrPaycheck(householdId, named);
        for (GoalContribution existing : contributions.findByTransactions(householdId, movement)) {
            if (!existing.id().equals(self)) {
                throw alreadyAttached();
            }
        }
        return named;
    }

    /**
     * The shared link rule from 0.12.0 (ADR-0093, D9, N3): <b>a link is never a non-transfer
     * outflow</b>, so no link can take spending out of {@code notInPlan} or {@code unbudgeted},
     * which ignore inflows and transfers.
     *
     * <ul>
     *   <li>money set aside links money in to the account the goal is kept in, or, for a goal kept
     *       in no account, any money-in row in its currency;
     *   <li>a withdrawal links a transfer leg leaving that account, or, for a goal kept in no
     *       account, a money-in row in its currency: the deposit in its <i>Into</i> account (#89).
     * </ul>
     *
     * @return the row, resolved through the household
     * @throws InvalidRequestException {@code validation-failed}, reason {@code link-is-spending}
     */
    Transaction requireLinkRule(
            Goal goal, UUID transactionId, java.math.BigDecimal signedAmount, UUID householdId) {
        Transaction row =
                transactions
                        .findByIdAndHouseholdId(transactionId, householdId)
                        .orElseThrow(() -> new NotFoundException("no such transaction"));
        UUID keptIn = goal.accountId().orElse(null);
        Account account = requireAccount(row.accountId(), householdId);
        boolean sameCurrency = account.currency().equals(goal.currency());
        boolean moneyIn = row.amount().signum() > 0;
        boolean allowed;
        if (signedAmount.signum() > 0) {
            allowed = moneyIn && (keptIn == null ? sameCurrency : keptIn.equals(row.accountId()));
        } else if (keptIn != null) {
            allowed =
                    row.amount().signum() < 0
                            && row.transferGroupId().isPresent()
                            && keptIn.equals(row.accountId());
        } else {
            allowed = moneyIn && sameCurrency;
        }
        if (!allowed) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "a goal links money in to its account, or a transfer out of it",
                    Map.of("field", "transactionId", "reason", "link-is-spending"));
        }
        return row;
    }

    private static ConflictException alreadyAttached() {
        return new ConflictException(
                ErrorCode.CONFLICT, "this transaction is already attached to a contribution");
    }

    private void requireRoomFor(Goal goal, UUID householdId) {
        if (contributions.countByHouseholdIdAndGoalId(householdId, goal.id())
                >= MAXIMUM_CONTRIBUTIONS_PER_GOAL) {
            throw new ConflictException(
                    ErrorCode.GOAL_LIMIT_REACHED,
                    "a goal is limited to " + MAXIMUM_CONTRIBUTIONS_PER_GOAL + " contributions");
        }
    }

    /** The named account field refused for a reason the client words. */
    private static InvalidRequestException refused(String detail, String reason, String field) {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED, detail, Map.of("field", field, "reason", reason));
    }

    /** {@code fromAccountId} refused for a reason the client words. */
    private static InvalidRequestException refused(String detail, String reason) {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED,
                detail,
                Map.of("field", "fromAccountId", "reason", reason));
    }

    private static void requireNotArchived(Goal goal) {
        if (goal.isArchived()) {
            throw new ConflictException(
                    ErrorCode.GOAL_ARCHIVED, "the goal is archived; restore it to change it");
        }
    }

    /** See {@code AccountService.requireCurrentVersion}: the clear message, not the control. */
    private static void requireCurrentVersion(long actual, long expected, String what) {
        if (actual != expected) {
            throw new ConflictException(
                    ErrorCode.STALE_VERSION, "the " + what + " changed since it was read");
        }
    }

    /**
     * A contribution is a record of something done, so it is dated no later than tomorrow on the
     * server's clock. The one day of slack is for a household east of the server at half past
     * midnight. Intent belongs in the plan.
     */
    private LocalDate requireNoLaterThanTomorrow(LocalDate date) {
        if (date == null) {
            throw invalid("a date is required", "date");
        }
        if (date.isAfter(LocalDate.now(clock).plusDays(1))) {
            throw invalid("a contribution cannot be dated in the future", "date");
        }
        return CalendarRange.within(date, "date");
    }

    private YearMonth currentPeriod() {
        return YearMonth.now(clock);
    }

    /** Saves and flushes, turning the name index's violation into {@code 409 goal-name-taken}. */
    private Goal saveDistinctly(Goal goal) {
        try {
            return goals.saveAndFlush(goal);
        } catch (DataIntegrityViolationException violation) {
            if (mentions(violation, "ux_goals_household_name_unarchived")) {
                throw new ConflictException(
                        ErrorCode.GOAL_NAME_TAKEN, "a goal with this name already exists");
            }
            throw violation;
        }
    }

    /**
     * Saves a contribution, turning the transaction index's violation into a {@code 409}: two
     * members attaching the same transaction at once both pass the look-up, and one of them still
     * has to be told.
     */
    private GoalContribution saveContribution(GoalContribution contribution) {
        try {
            return contributions.saveAndFlush(contribution);
        } catch (DataIntegrityViolationException violation) {
            if (mentions(violation, "ux_goal_contributions_transaction_id")) {
                throw alreadyAttached();
            }
            throw violation;
        }
    }

    /** Matched on our own constraint name, never on driver text. See {@code EnvelopeService}. */
    private static boolean mentions(DataIntegrityViolationException violation, String constraint) {
        for (Throwable cause = violation; cause != null; cause = cause.getCause()) {
            String message = cause.getMessage();
            if (message != null && message.contains(constraint)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Parses an amount and refuses one more precise than the goal's currency: a scale-2 amount for
     * a yen goal is a {@code 400}, not a figure rounded behind somebody's back.
     */
    /**
     * A monthly plan amount as {@link #setPlan} reads it: not negative, at the currency's own
     * decimal places. The planner checks a scenario's amount with this, so it is refused where the
     * real write would refuse it.
     *
     * @throws InvalidRequestException {@code validation-failed} naming {@code monthlyAmount}
     */
    public static Money planAmount(String text, Currency currency) {
        return amount(text, currency, AmountText.Sign.NOT_NEGATIVE, "monthlyAmount");
    }

    private static Money amount(
            String text, Currency currency, AmountText.Sign sign, String field) {
        Money parsed = AmountText.parse(text, currency, sign, field);
        int allowed = GoalProjection.minorUnitScale(currency);
        if (new java.math.BigDecimal(text.strip()).stripTrailingZeros().scale() > allowed) {
            throw invalid(
                    "an amount in "
                            + currency.getCurrencyCode()
                            + " has at most "
                            + allowed
                            + " decimal places",
                    field);
        }
        return parsed;
    }

    private static Currency currencyNamed(String code) {
        try {
            return Currency.getInstance(code.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            throw invalid("unknown currency", "currency");
        }
    }

    private static InvalidRequestException invalid(String detail, String field) {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED, detail, Map.of("field", field));
    }

    private static Pageable pageable(int page, int size) {
        return PageResponse.request(page, size);
    }
}
