package com.budgetowl.goal.service;

import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.goal.domain.Goal;
import com.budgetowl.goal.domain.GoalContribution;
import com.budgetowl.goal.persistence.BillFundRepository;
import com.budgetowl.household.domain.Household;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * <b>The one door onto bills' funds</b> (ADR-0093, "The fund boundary"). A fund is a goal the bill
 * owns; it is reached only through its bill, so every method here names the bill as well as the
 * household, and only the bill package calls this ({@code BillFundBoundaryArchitectureTest}). The
 * engine's contribution methods it calls are package-private in {@link GoalService}.
 *
 * <p>No role check here: the bill package's callers have already checked write access and resolved
 * the bill through the household. Every method joins the caller's transaction.
 */
@Service
public class BillFunds {

    /** 50 open funds per household (L1). */
    public static final int MAXIMUM_OPEN_PER_HOUSEHOLD = 50;

    /** 12 funds per bill, switched off and on again included (L1). */
    public static final int MAXIMUM_PER_BILL = 12;

    private final BillFundRepository funds;
    private final GoalService engine;

    public BillFunds(BillFundRepository funds, GoalService engine) {
        this.funds = funds;
        this.engine = engine;
    }

    /**
     * One fund as the bill's figures read it.
     *
     * @param setAsides what was set aside, by label month
     */
    public record Fund(
            UUID fundId,
            UUID billId,
            UUID accountId,
            Money startingAmount,
            YearMonth savingFrom,
            YearMonth savingUntil,
            boolean archived,
            List<PlanStep> steps,
            Map<YearMonth, Money> setAsides,
            long version) {

        public boolean isOpen() {
            return savingUntil == null;
        }

        @Override
        public String toString() {
            return "BillFunds.Fund[fundId=" + fundId + "]";
        }
    }

    /** A set-aside, as the bill's list shows it. */
    public record SetAside(
            UUID id,
            UUID fundId,
            LocalDate date,
            YearMonth month,
            Money amount,
            UUID transactionId,
            boolean recordedTransaction,
            UUID fromAccountId,
            String fromAccountName) {

        @Override
        public String toString() {
            return "BillFunds.SetAside[id=" + id + "]";
        }
    }

    /** The funds that count in {@code period}, at most one per bill (N2). */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Fund> activeIn(UUID householdId, YearMonth period) {
        return facts(householdId, funds.findActiveIn(householdId, period.atDay(1)));
    }

    /** Every fund one bill has had, newest first. */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Fund> forBill(UUID householdId, UUID billId) {
        return facts(householdId, funds.findForBill(billId, householdId));
    }

    /** Every fund of every bill, for Reports' spread (D11). Read-only. */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Fund> all(UUID householdId) {
        return facts(householdId, funds.findAllForHousehold(householdId));
    }

    /** The bill's open fund, if the switch is on. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Fund> openFor(UUID householdId, UUID billId) {
        return forBill(householdId, billId).stream().filter(Fund::isOpen).findFirst();
    }

    /**
     * Opens a new fund for the bill: named after it, kept in {@code accountId}, counting from
     * {@code from}, with {@code alreadySaved} in no month.
     *
     * @throws ConflictException {@code save-up-limit} past either cap
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Fund open(
            Household household,
            UUID billId,
            String billName,
            Money target,
            UUID accountId,
            YearMonth from,
            Money alreadySaved) {
        if (funds.countOpen(household.id()) >= MAXIMUM_OPEN_PER_HOUSEHOLD
                || funds.findForBill(billId, household.id()).size() >= MAXIMUM_PER_BILL) {
            throw new ConflictException(
                    ErrorCode.SAVE_UP_LIMIT, "no more bills can save up in this household");
        }
        Goal fund = Goal.fundFor(household, billId, billName, target, accountId, from);
        fund.startFrom(alreadySaved);
        try {
            fund = funds.saveAndFlush(fund);
        } catch (DataIntegrityViolationException violation) {
            // ux_goals_open_fund: two switch-ons of one bill at once. The bill row lock makes this
            // a backstop.
            throw new ConflictException(ErrorCode.CONFLICT, "this bill is already saving up");
        }
        return facts(household.id(), List.of(fund)).getFirst();
    }

    /** Switches the fund off from {@code until}, archived; months before keep their figures. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void close(UUID householdId, UUID billId, UUID fundId, YearMonth until) {
        Goal fund = lock(householdId, billId, fundId);
        fund.stopSavingFrom(until);
        funds.saveAndFlush(fund);
    }

    /** Reopens a fund switched off this month (D12): the same fund, no second share. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void reopen(UUID householdId, UUID billId, UUID fundId) {
        Goal fund = lock(householdId, billId, fundId);
        fund.reopen();
        funds.saveAndFlush(fund);
    }

    /** Points the fund at another savings account, and/or sets <i>Already saved</i>. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void change(
            UUID householdId, UUID billId, UUID fundId, UUID accountId, Money alreadySaved) {
        Goal fund = lock(householdId, billId, fundId);
        if (accountId != null) {
            fund.keptIn(accountId);
        }
        if (alreadySaved != null) {
            fund.startFrom(alreadySaved);
        }
        funds.saveAndFlush(fund);
    }

    /** Replaces the fund's plan from each step's month on (When steps are written). */
    @Transactional(propagation = Propagation.MANDATORY)
    public void writePlan(UUID householdId, UUID billId, UUID fundId, List<PlanStep> steps) {
        Goal fund = lock(householdId, billId, fundId);
        for (PlanStep step : steps) {
            engine.writeFundPlan(householdId, fund, step.fromPeriod(), step.monthlyAmount());
        }
    }

    /**
     * Locks the fund: the last lock of every fund writer (accounts, rows, bill, fund).
     *
     * @throws NotFoundException for a fund that is not this bill's
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Fund lockFund(UUID householdId, UUID billId, UUID fundId) {
        return facts(householdId, List.of(lock(householdId, billId, fundId))).getFirst();
    }

    /** A set-aside from an account (a transfer into savings), or from savings itself (earmark). */
    @Transactional(propagation = Propagation.MANDATORY)
    public SetAside setAside(
            UUID actorId,
            Household household,
            UUID billId,
            UUID fundId,
            LocalDate date,
            Money amount,
            UUID fromAccountId) {
        Goal fund = lock(household.id(), billId, fundId);
        return view(
                engine.setAsideIntoFund(actorId, household, fund, date, amount, fromAccountId),
                fund.currency());
    }

    /** A set-aside that links the bank's money-in row in savings, labelled {@code label}. */
    @Transactional(propagation = Propagation.MANDATORY)
    public SetAside link(
            Household household, UUID billId, UUID fundId, UUID transactionId, YearMonth label) {
        Goal fund = lock(household.id(), billId, fundId);
        return view(engine.linkIntoFund(household, fund, transactionId, label), fund.currency());
    }

    /**
     * Removes a set-aside of one of the bill's funds, and what it recorded. A set-aside of another
     * bill's fund is a {@code 404}.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void remove(UUID actorId, Household household, UUID billId, UUID setAsideId) {
        Goal owner = null;
        for (Goal fund : funds.findForBill(billId, household.id())) {
            if (engine.holdsContribution(setAsideId, fund, household.id())) {
                owner = fund;
                break;
            }
        }
        if (owner == null) {
            throw new NotFoundException("no such set-aside");
        }
        engine.removeContribution(actorId, household, owner, setAsideId);
    }

    /** The bill's set-asides across its funds, newest first, paged in the query (L7). */
    @Transactional(propagation = Propagation.MANDATORY)
    public org.springframework.data.domain.Page<SetAside> history(
            UUID householdId, UUID billId, int page, int size) {
        List<Goal> found = funds.findForBill(billId, householdId);
        if (found.isEmpty()) {
            return org.springframework.data.domain.Page.empty();
        }
        Currency currency = found.getFirst().currency();
        return engine.fundsHistory(householdId, found, page, size)
                .map(contribution -> view(contribution, currency));
    }

    /**
     * One of the bill's set-asides, through the bill: another bill's, or another household's, is a
     * {@code 404}.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public SetAside peekSetAside(UUID householdId, UUID billId, UUID setAsideId) {
        for (Goal fund : funds.findForBill(billId, householdId)) {
            Optional<GoalContribution> found =
                    engine.fundContribution(setAsideId, fund, householdId);
            if (found.isPresent()) {
                return view(found.get(), fund.currency());
            }
        }
        throw new NotFoundException("no such set-aside");
    }

    /**
     * What goals already claim in this account (N6): every unarchived goal's {@code saved} kept in
     * it, and what goals kept in no account have linked to rows in it. Part of the unclaimed
     * balance; the bill side subtracts the other funds' {@code held}.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Money claimedByGoals(UUID householdId, UUID accountId, Currency currency) {
        BigDecimal linked = funds.linkedByGoalsKeptNowhere(householdId, accountId);
        return engine.savedByGoalsKeptIn(householdId, accountId, currency)
                .plus(Money.of(linked == null ? BigDecimal.ZERO : linked, currency));
    }

    /** Whether a goal is kept in the account: the form says Already saved can't include it. */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean holdsGoals(UUID householdId, UUID accountId) {
        return engine.anyGoalKeptIn(householdId, accountId);
    }

    private Goal lock(UUID householdId, UUID billId, UUID fundId) {
        return funds.lockForBill(fundId, billId, householdId)
                .orElseThrow(() -> new NotFoundException("no such fund"));
    }

    private List<Fund> facts(UUID householdId, List<Goal> found) {
        if (found.isEmpty()) {
            return List.of();
        }
        Map<UUID, GoalLedger> ledgers = engine.ledgers(householdId, found);
        List<Fund> facts = new ArrayList<>(found.size());
        for (Goal fund : found) {
            GoalLedger ledger = ledgers.get(fund.id());
            facts.add(
                    new Fund(
                            fund.id(),
                            fund.billId().orElseThrow(),
                            // Null only if the account went some way other than its delete,
                            // which refuses one a fund is kept in (the review of 93a31058, H2).
                            fund.accountId().orElse(null),
                            fund.startingAmount(),
                            fund.savingFrom().orElseThrow(),
                            fund.savingUntil().orElse(null),
                            fund.isArchived(),
                            ledger.steps(),
                            ledger.recorded(),
                            fund.version()));
        }
        return List.copyOf(facts);
    }

    private static SetAside view(GoalContribution contribution, Currency currency) {
        return new SetAside(
                contribution.id(),
                contribution.goalId(),
                contribution.contributedOn(),
                contribution.period(),
                Money.of(contribution.amount(), currency),
                contribution.transactionId().orElse(null),
                contribution.recordedTransaction(),
                null,
                null);
    }
}
