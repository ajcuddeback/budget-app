package com.budgetowl.bill.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bill.domain.Bill;
import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.bill.domain.OccurrenceStatus;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.bill.persistence.BillRepository;
import com.budgetowl.common.AmountText;
import com.budgetowl.common.CalendarRange;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.schedule.Recurrence;
import com.budgetowl.common.schedule.ScheduleKind;
import com.budgetowl.debt.persistence.DebtRepository;
import com.budgetowl.goal.service.BillFunds;
import com.budgetowl.goal.service.PlanStep;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transfer.service.NewTransfer;
import com.budgetowl.transfer.service.TransferService;
import com.budgetowl.transfer.service.TransferView;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * <i>Save up for it</i> (ADR-0093, {@code docs/features/save-up-bills.md}): the switch, the
 * set-asides and the move back from savings. Money moves as ledger rows (rule 13): a set-aside
 * records a transfer into the savings account or links a money-in row there; a payment from another
 * account moves what the fund covered back in the same save.
 *
 * <p><b>Lock order</b> (L3): accounts in id order, then transaction rows, then the bill, then its
 * fund. Every writer here takes them in that order.
 *
 * <p>Behind {@code budgetowl.save-up.enabled} (default false, deliberately not in {@code
 * application.yml}: no self-hoster should turn on a half-built feature) until every path in the
 * design is built. Off, a request that switches it on is refused and nothing else here is
 * reachable, since no fund exists.
 */
@Service
public class BillSaveUpService {

    /** A fund's linked bank row may be dated up to this many days before the 1st (bank lag). */
    static final int LINK_LAG_DAYS = 7;

    /** The bank's transfer back from savings is looked for this many days around the payment. */
    static final int MOVE_WINDOW_DAYS = 14;

    private static final Logger log = LoggerFactory.getLogger(BillSaveUpService.class);

    private final boolean enabled;
    private final BillRepository bills;
    private final BillOccurrenceRepository occurrences;
    private final AccountRepository accounts;
    private final TransactionRepository transactions;
    private final DebtRepository debts;
    private final BillFunds funds;
    private final SaveUpFunds figures;
    private final TransferService transfers;
    private final MembershipService memberships;
    private final BillTermsHistoryService termHistory;
    private final Clock clock;

    @SuppressWarnings("checkstyle:ParameterNumber")
    public BillSaveUpService(
            @Value("${budgetowl.save-up.enabled:false}") boolean enabled,
            BillRepository bills,
            BillOccurrenceRepository occurrences,
            AccountRepository accounts,
            TransactionRepository transactions,
            DebtRepository debts,
            BillFunds funds,
            SaveUpFunds figures,
            TransferService transfers,
            MembershipService memberships,
            BillTermsHistoryService termHistory,
            Clock clock) {
        this.enabled = enabled;
        this.bills = bills;
        this.occurrences = occurrences;
        this.accounts = accounts;
        this.transactions = transactions;
        this.debts = debts;
        this.funds = funds;
        this.figures = figures;
        this.transfers = transfers;
        this.memberships = memberships;
        this.termHistory = termHistory;
        this.clock = clock;
    }

    /** What a bill form asks for: the savings account and what is already saved. */
    public record SaveUpRequest(UUID accountId, String alreadySaved) {

        @Override
        public String toString() {
            return "SaveUpRequest[accountId=" + accountId + "]";
        }
    }

    /** Whether this server offers Save up for it: the clients show the switch only then. */
    public boolean offered() {
        return enabled;
    }

    /** Whether a schedule can save up (D3): every 2 months or more, with a date ahead. */
    public static boolean savesUp(Recurrence recurrence) {
        return switch (recurrence.kind()) {
            case EVERY_N_MONTHS, YEARLY -> true;
            case ONE_TIME -> recurrence.anchorDate() != null;
            default -> false;
        };
    }

    // ---------------------------------------------------------------------------------- switch

    /**
     * Applies the form's switch to a bill just written, under the bill's lock, in the same save
     * (M6): on with an account opens (or reopens, D12) the fund and writes its steps; {@code off}
     * closes it from next month; absent leaves it, except that a schedule out of D3 is refused and
     * an amount or schedule change rewrites the steps from what is held now.
     *
     * @param change null for absent, an empty optional for {@code saveUp: null}
     * @param rescheduledOrRepriced whether this save changed the schedule or the amount
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void apply(
            Household household,
            Bill bill,
            Optional<SaveUpRequest> change,
            boolean rescheduledOrRepriced) {
        Optional<BillFunds.Fund> open = funds.openFor(household.id(), bill.id());
        if (change == null) {
            if (open.isEmpty()) {
                return;
            }
            if (!savesUp(bill.recurrence())) {
                throw new ConflictException(
                        ErrorCode.SAVE_UP_SCHEDULE,
                        "this bill is saving up; switch it off to pay it more often");
            }
            if (!bill.isActive()) {
                // Retire closes the fund; Restore does not reopen it.
                funds.close(
                        household.id(),
                        bill.id(),
                        open.get().fundId(),
                        currentMonth().plusMonths(1));
                return;
            }
            if (rescheduledOrRepriced) {
                writeSteps(household, bill, open.get().fundId());
            }
            return;
        }
        if (change.isEmpty()) {
            if (open.isPresent()) {
                funds.close(
                        household.id(),
                        bill.id(),
                        open.get().fundId(),
                        currentMonth().plusMonths(1));
                log.info(
                        "bill save-up switched off householdId={} billId={}",
                        household.id(),
                        bill.id());
            }
            return;
        }
        requireEnabled();
        SaveUpRequest wanted = change.get();
        if (wanted.accountId() != null) {
            // The savings account before the bill (accounts → rows → bill → fund), as an account's
            // currency change locks it before looking for a fund: the D5 check below and the fund
            // this opens serialise with it (the review of 843b446d, L3). BillService takes it
            // first too, so here it is already held; taken again, so no caller can skip it.
            accounts.findByIdAndHouseholdIdForUpdate(wanted.accountId(), household.id());
        }
        // Locked, as a debt's link to it is, so Save up for it and a debt never both pass (D4).
        // Only here: an edit that pays off a debt takes the debt and then the bill.
        bills.findByIdAndHouseholdIdForUpdate(bill.id(), household.id());
        if (!savesUp(bill.recurrence())) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "only a bill paid every 2 months or more saves up",
                    Map.of("field", "saveUp", "reason", "save-up-schedule"));
        }
        if (!bill.isActive()) {
            throw new ConflictException(ErrorCode.BILL_INACTIVE, "this bill is retired");
        }
        if (debts.findByHouseholdIdAndBillId(household.id(), bill.id()).isPresent()) {
            throw new ConflictException(
                    ErrorCode.SAVE_UP_PAYS_A_DEBT, "a bill that pays off a debt cannot save up");
        }
        Currency currency = household.baseCurrency();
        Account account = requireSavingsAccount(wanted.accountId(), household, "saveUp.accountId");
        Money alreadySaved =
                wanted.alreadySaved() == null
                        ? null
                        : AmountText.parse(
                                wanted.alreadySaved(),
                                currency,
                                AmountText.Sign.NOT_NEGATIVE,
                                "saveUp.alreadySaved");
        YearMonth now = currentMonth();
        UUID fundId;
        if (open.isPresent()) {
            fundId = open.get().fundId();
            funds.change(household.id(), bill.id(), fundId, account.id(), alreadySaved);
        } else {
            Optional<BillFunds.Fund> closedThisMonth =
                    funds.forBill(household.id(), bill.id()).stream()
                            .filter(fund -> now.plusMonths(1).equals(fund.savingUntil()))
                            .findFirst();
            if (closedThisMonth.isPresent()) {
                fundId = closedThisMonth.get().fundId();
                funds.reopen(household.id(), bill.id(), fundId);
                funds.change(household.id(), bill.id(), fundId, account.id(), alreadySaved);
            } else {
                Money target = amountOn(bill, currency);
                fundId =
                        funds.open(
                                        household,
                                        bill.id(),
                                        bill.name(),
                                        target,
                                        account.id(),
                                        now,
                                        alreadySaved == null ? Money.zero(currency) : alreadySaved)
                                .fundId();
            }
        }
        if (alreadySaved != null) {
            requireAlreadySavedAllowed(household, bill, fundId, account, alreadySaved);
        }
        writeSteps(household, bill, fundId);
        log.info(
                "bill save-up switched on householdId={} billId={} fundId={}",
                household.id(),
                bill.id(),
                fundId);
    }

    /** The steps from now (When steps are written), from what the fund holds now. */
    private void writeSteps(Household household, Bill bill, UUID fundId) {
        Currency currency = household.baseCurrency();
        SaveUpPlan.Fund fund = planOf(household.id(), bill.id(), fundId, currency);
        List<SaveUpPlan.Step> steps =
                SaveUpPlan.steps(BillRow.of(bill), terms(bill), currency, fund, currentMonth());
        List<PlanStep> written = new ArrayList<>(steps.size());
        for (SaveUpPlan.Step step : steps) {
            written.add(new PlanStep(step.from(), step.amount()));
        }
        funds.writePlan(household.id(), bill.id(), fundId, written);
    }

    /** <i>Already saved</i> ≤ min(A, unclaimed) (M4, N6). */
    private void requireAlreadySavedAllowed(
            Household household, Bill bill, UUID fundId, Account account, Money alreadySaved) {
        Currency currency = household.baseCurrency();
        Money target = amountOn(bill, currency);
        Money unclaimed = unclaimed(household, account.id(), fundId, true);
        if (alreadySaved.amount().compareTo(target.amount()) > 0
                || alreadySaved.amount().compareTo(unclaimed.amount().max(BigDecimal.ZERO)) > 0) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "already saved is more than the account holds for it",
                    Map.of("field", "saveUp.alreadySaved", "reason", "more-than-unclaimed"));
        }
    }

    // ------------------------------------------------------------------------------ set-asides

    /**
     * Sets money aside for the bill this month: from an account (a transfer into savings), from
     * savings itself (an earmark, within the unclaimed balance), or by linking a money-in row in
     * savings (D9).
     *
     * @throws ConflictException {@code bill-not-saving-up}, {@code account-archived}
     */
    @Transactional
    public BillFunds.SetAside setAside(
            UUID actorId,
            UUID billId,
            LocalDate date,
            String amountText,
            UUID fromAccountId,
            UUID transactionId,
            LocalDate clientToday) {
        Household household = memberships.requireWriteAccess(actorId).household();
        requireEnabled();
        Bill peeked =
                bills.findByIdAndHouseholdId(billId, household.id())
                        .orElseThrow(() -> new NotFoundException("no such bill"));
        BillFunds.Fund peekedFund =
                funds.openFor(household.id(), peeked.id())
                        .orElseThrow(
                                () ->
                                        new ConflictException(
                                                ErrorCode.BILL_NOT_SAVING_UP,
                                                "this bill is not saving up"));
        if (peekedFund.accountId() == null) {
            throw new ConflictException(
                    ErrorCode.ACCOUNT_ARCHIVED, "the bill's savings account is gone");
        }
        if ((fromAccountId == null) == (transactionId == null)) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "set aside from an account, or link a row, not both",
                    Map.of("field", fromAccountId == null ? "fromAccountId" : "transactionId"));
        }
        Currency currency = household.baseCurrency();
        LocalDate today =
                com.budgetowl.common.HouseholdDay.of(clientToday, clock.instant(), today())
                        .markedPaidOn();
        YearMonth month = YearMonth.from(today);
        // Accounts in id order, then the row, then the bill, then the fund (L3).
        SortedSet<UUID> accountIds = new TreeSet<>();
        accountIds.add(peekedFund.accountId());
        if (fromAccountId != null) {
            accountIds.add(fromAccountId);
        }
        for (UUID id : accountIds) {
            accounts.findByIdAndHouseholdIdForUpdate(id, household.id())
                    .orElseThrow(() -> new NotFoundException("no such account"));
        }
        Transaction linked = null;
        if (transactionId != null) {
            linked =
                    transactions
                            .findByIdAndHouseholdIdForUpdate(transactionId, household.id())
                            .orElseThrow(() -> new NotFoundException("no such transaction"));
        }
        Bill bill =
                bills.findByIdAndHouseholdIdForUpdate(billId, household.id())
                        .orElseThrow(() -> new NotFoundException("no such bill"));
        BillFunds.Fund fund = funds.lockFund(household.id(), bill.id(), peekedFund.fundId());
        if (!fund.isOpen() || !fund.accountId().equals(peekedFund.accountId())) {
            throw new ConflictException(ErrorCode.STALE_VERSION, "the bill changed; try again");
        }
        Account savings =
                accounts.findByIdAndHouseholdId(fund.accountId(), household.id()).orElseThrow();
        if (savings.isArchived()) {
            throw new ConflictException(
                    ErrorCode.ACCOUNT_ARCHIVED, "the savings account is archived");
        }

        BillFunds.SetAside saved;
        if (linked != null) {
            // The bank's row: this month, or up to 7 days before its 1st (bank lag), labelled
            // this month.
            LocalDate earliest = month.atDay(1).minusDays(LINK_LAG_DAYS);
            if (linked.date().isBefore(earliest) || linked.date().isAfter(today.plusDays(1))) {
                throw new InvalidRequestException(
                        ErrorCode.VALIDATION_FAILED,
                        "link a row from this month",
                        Map.of("field", "transactionId", "reason", "set-aside-month"));
            }
            saved = funds.link(household, bill.id(), fund.fundId(), linked.id(), month);
        } else {
            LocalDate on = date == null ? today : CalendarRange.within(date, "date");
            if (!YearMonth.from(on).equals(month) || on.isAfter(today.plusDays(1))) {
                throw new InvalidRequestException(
                        ErrorCode.VALIDATION_FAILED,
                        "a set-aside is dated this month",
                        Map.of("field", "date", "reason", "set-aside-month"));
            }
            Account from = requireFromAccount(fromAccountId, household);
            Money amount =
                    AmountText.parse(amountText, currency, AmountText.Sign.POSITIVE, "amount");
            if (from.id().equals(fund.accountId())) {
                Money unclaimed = unclaimed(household, fund.accountId(), fund.fundId(), false);
                if (amount.amount().compareTo(unclaimed.amount()) > 0) {
                    throw new InvalidRequestException(
                            ErrorCode.VALIDATION_FAILED,
                            "more than the savings account holds unclaimed",
                            Map.of("field", "amount", "reason", "more-than-unclaimed"));
                }
            }
            saved =
                    funds.setAside(
                            actorId, household, bill.id(), fund.fundId(), on, amount, from.id());
        }
        log.info(
                "bill set-aside recorded householdId={} billId={} setAsideId={} byUserId={}"
                        + " recordedTransfer={}",
                household.id(),
                bill.id(),
                saved.id(),
                actorId,
                saved.recordedTransaction());
        return saved;
    }

    /**
     * The weekly check-in's Set aside (D14), at completion, inside its transaction: the accounts
     * are already locked (the check-in takes every account it writes to first); here the bill, then
     * the fund. The remainder of this month's share is recomputed under those locks and recorded
     * only if still above zero, at the new remainder, never more. Nothing is recorded, and empty is
     * returned, when the month is no longer {@code month}, the bill no longer saves up, the savings
     * account or the one named is archived or not usable, or an earmark from savings would pass its
     * unclaimed balance. Provenance {@code USER_LOGGED}: it counts inside {@code max(planned,
     * setAside)}, never on top.
     *
     * @param today the household's day at completion
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Money> setAsideFromCheckIn(
            UUID actorId,
            Household household,
            UUID billId,
            YearMonth month,
            UUID fromAccountId,
            LocalDate today) {
        if (!enabled || !YearMonth.from(today).equals(month)) {
            return Optional.empty();
        }
        Currency currency = household.baseCurrency();
        Bill bill = bills.findByIdAndHouseholdIdForUpdate(billId, household.id()).orElse(null);
        if (bill == null || !bill.isActive()) {
            return Optional.empty();
        }
        Optional<BillFunds.Fund> open = funds.openFor(household.id(), bill.id());
        if (open.isEmpty()) {
            return Optional.empty();
        }
        BillFunds.Fund fund = funds.lockFund(household.id(), bill.id(), open.get().fundId());
        Account savings =
                accounts.findByIdAndHouseholdId(fund.accountId(), household.id()).orElse(null);
        Account from = accounts.findByIdAndHouseholdId(fromAccountId, household.id()).orElse(null);
        if (savings == null
                || savings.isArchived()
                || from == null
                || from.isArchived()
                || from.isCard()
                || !from.currency().equals(currency)) {
            return Optional.empty();
        }
        SaveUpPlan.Fund plan = planOf(household.id(), bill.id(), fund.fundId(), currency);
        Money remainder =
                SaveUpPlan.figures(BillRow.of(bill), terms(bill), currency, plan, month)
                        .toSetAside();
        if (!remainder.isPositive()) {
            return Optional.empty();
        }
        if (from.id().equals(savings.id())
                && remainder
                                .amount()
                                .compareTo(
                                        unclaimed(household, savings.id(), fund.fundId(), false)
                                                .amount())
                        > 0) {
            return Optional.empty();
        }
        BillFunds.SetAside saved =
                funds.setAside(
                        actorId, household, bill.id(), fund.fundId(), today, remainder, from.id());
        log.info(
                "bill set-aside recorded from a check-in householdId={} billId={} setAsideId={}"
                        + " byUserId={}",
                household.id(),
                bill.id(),
                saved.id(),
                actorId);
        return Optional.of(saved.amount());
    }

    /** Removes a set-aside of this bill and what it recorded. Another bill's is a {@code 404}. */
    @Transactional
    public void removeSetAside(UUID actorId, UUID billId, UUID setAsideId) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Bill peeked =
                bills.findByIdAndHouseholdId(billId, household.id())
                        .orElseThrow(() -> new NotFoundException("no such bill"));
        BillFunds.SetAside aside = funds.peekSetAside(household.id(), peeked.id(), setAsideId);
        // Accounts in id order (its transfer's legs), then the bill, then the fund (L3).
        SortedSet<UUID> accountIds = new TreeSet<>();
        if (aside.recordedTransaction() && aside.transactionId() != null) {
            transactions
                    .findByIdAndHouseholdId(aside.transactionId(), household.id())
                    .ifPresent(
                            row -> {
                                accountIds.add(row.accountId());
                                row.transferGroupId()
                                        .ifPresent(
                                                group ->
                                                        transactions
                                                                .findTransferLegs(
                                                                        household.id(), group)
                                                                .forEach(
                                                                        leg ->
                                                                                accountIds.add(
                                                                                        leg
                                                                                                .accountId())));
                            });
        }
        for (UUID id : accountIds) {
            accounts.findByIdAndHouseholdIdForUpdate(id, household.id());
        }
        Bill bill =
                bills.findByIdAndHouseholdIdForUpdate(billId, household.id())
                        .orElseThrow(() -> new NotFoundException("no such bill"));
        funds.lockFund(household.id(), bill.id(), aside.fundId());
        funds.remove(actorId, household, bill.id(), setAsideId);
        log.info(
                "bill set-aside removed householdId={} billId={} setAsideId={} byUserId={}",
                household.id(),
                bill.id(),
                setAsideId,
                actorId);
    }

    /** The bill's set-asides, newest first. A {@code VIEWER} may read. */
    @Transactional(readOnly = true)
    public org.springframework.data.domain.Page<BillFunds.SetAside> setAsides(
            UUID actorId, UUID billId, int page, int size) {
        Household household = memberships.requireMembership(actorId).household();
        Bill bill =
                bills.findByIdAndHouseholdId(billId, household.id())
                        .orElseThrow(() -> new NotFoundException("no such bill"));
        return funds.history(household.id(), bill.id(), page, Math.min(Math.max(size, 1), 200));
    }

    // ------------------------------------------------------------------------------- move back

    /**
     * The savings account of the bill's fund for the month of {@code dueDate}, for a writer that
     * must lock it before the bill.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<UUID> savingsAccountFor(
            UUID householdId, UUID billId, LocalDate dueDate, Currency currency) {
        return figures.forMonth(householdId, billId, dueDate, currency)
                .map(SaveUpPlan.Fund::accountId);
    }

    /**
     * Moves what the fund covered back from savings to the account the bill was paid from (D10), in
     * the caller's save: links the bank's unowned transfer of that amount within 14 days when there
     * is one (N8), else records a transfer owned by the occurrence. Nothing when the fund covered
     * nothing.
     *
     * @param transactionId the bank's transfer to link, or null to record one (or link the one
     *     found)
     * @throws ConflictException {@code bill-paid-from-savings}, {@code account-archived}, {@code
     *     conflict} when already moved or not paid
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void moveBack(
            UUID actorId, Household household, BillOccurrence occurrence, UUID transactionId) {
        requireEnabled();
        if (occurrence.status() != OccurrenceStatus.PAID) {
            throw new ConflictException(ErrorCode.CONFLICT, "this bill date is not paid");
        }
        if (occurrence.fundMoveTransactionId().isPresent()) {
            throw new ConflictException(ErrorCode.CONFLICT, "the money was already moved back");
        }
        Currency currency = household.baseCurrency();
        SaveUpPlan.Fund fund =
                figures.forMonth(
                                household.id(), occurrence.billId(), occurrence.dueDate(), currency)
                        .orElseThrow(
                                () ->
                                        new ConflictException(
                                                ErrorCode.BILL_NOT_SAVING_UP,
                                                "this bill was not saving up"));
        if (fund.accountId() == null) {
            throw new ConflictException(
                    ErrorCode.ACCOUNT_ARCHIVED, "the bill's savings account is gone");
        }
        Transaction payment =
                occurrence
                        .transactionId()
                        .flatMap(id -> transactions.findByIdAndHouseholdId(id, household.id()))
                        .orElseThrow(
                                () ->
                                        new ConflictException(
                                                ErrorCode.CONFLICT,
                                                "this payment is in no account"));
        if (payment.accountId().equals(fund.accountId())) {
            throw new ConflictException(
                    ErrorCode.BILL_PAID_FROM_SAVINGS, "this bill was paid from its savings");
        }
        Account paidFrom =
                accounts.findByIdAndHouseholdId(payment.accountId(), household.id()).orElseThrow();
        if (paidFrom.isCard()) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "money is not moved back to a card; pay the card from savings",
                    Map.of("field", "moveFromSavings", "reason", "save-up-account"));
        }
        Account savings =
                accounts.findByIdAndHouseholdId(fund.accountId(), household.id()).orElseThrow();
        if (savings.isArchived()) {
            throw new ConflictException(
                    ErrorCode.ACCOUNT_ARCHIVED, "the savings account is archived");
        }
        BigDecimal covered = occurrence.fundCovered().orElse(BigDecimal.ZERO);
        if (covered.signum() <= 0) {
            return;
        }
        LocalDate paidOn = occurrence.paidDate().orElse(occurrence.dueDate());
        Transaction bankLeg = null;
        if (transactionId != null) {
            bankLeg =
                    transactions
                            .findByIdAndHouseholdId(transactionId, household.id())
                            .orElseThrow(() -> new NotFoundException("no such transaction"));
            boolean fits =
                    unownedMoves(household.id(), savings.id(), paidFrom.id(), covered, paidOn)
                            .stream()
                            .anyMatch(leg -> leg.id().equals(transactionId));
            if (!fits) {
                throw new InvalidRequestException(
                        ErrorCode.VALIDATION_FAILED,
                        "link the bank's transfer of that amount from savings",
                        Map.of("field", "transactionId", "reason", "not-the-move"));
            }
        } else {
            List<Transaction> found =
                    unownedMoves(household.id(), savings.id(), paidFrom.id(), covered, paidOn);
            bankLeg = found.isEmpty() ? null : found.getFirst();
        }
        if (bankLeg != null) {
            occurrence.fundMovedBy(bankLeg.id(), false);
            return;
        }
        TransferView moved =
                transfers.create(
                        actorId,
                        new NewTransfer(
                                savings.id(),
                                paidFrom.id(),
                                paidOn,
                                covered.stripTrailingZeros().toPlainString(),
                                null,
                                null));
        occurrence.fundMovedBy(transfers.arrivingLeg(household.id(), moved.id()).id(), true);
        log.info(
                "bill fund moved back householdId={} billId={} dueDate={} byUserId={}",
                household.id(),
                occurrence.billId(),
                occurrence.dueDate(),
                actorId);
    }

    /**
     * <i>Move $600 from Savings</i>, later (D10, N8): for a payment made from another account and
     * not moved. {@code transactionId} links the bank's transfer instead of recording one.
     *
     * @throws ConflictException {@code bill-paid-from-savings}, {@code conflict} when not paid or
     *     already moved
     */
    @Transactional
    public BillOccurrence moveLater(
            UUID actorId, UUID billId, LocalDate dueDate, UUID transactionId) {
        Household household = memberships.requireWriteAccess(actorId).household();
        requireEnabled();
        CalendarRange.within(dueDate, "dueDate");
        BillOccurrence peeked =
                occurrences
                        .findOne(household.id(), billId, dueDate)
                        .orElseThrow(
                                () -> new NotFoundException("nothing is recorded for that date"));
        // Accounts in id order (the payment's and the savings account), the rows, then the bill.
        SortedSet<UUID> accountIds = new TreeSet<>();
        peeked.transactionId()
                .flatMap(id -> transactions.findByIdAndHouseholdId(id, household.id()))
                .ifPresent(row -> accountIds.add(row.accountId()));
        savingsAccountFor(household.id(), billId, dueDate, household.baseCurrency())
                .ifPresent(accountIds::add);
        for (UUID id : accountIds) {
            accounts.findByIdAndHouseholdIdForUpdate(id, household.id());
        }
        if (transactionId != null) {
            transactions.findByIdAndHouseholdIdForUpdate(transactionId, household.id());
        }
        bills.findByIdAndHouseholdIdForUpdate(billId, household.id())
                .orElseThrow(() -> new NotFoundException("no such bill"));
        BillOccurrence occurrence =
                occurrences
                        .findOne(household.id(), billId, dueDate)
                        .orElseThrow(
                                () -> new NotFoundException("nothing is recorded for that date"));
        moveBack(actorId, household, occurrence, transactionId);
        return occurrences.saveAndFlush(occurrence);
    }

    /**
     * Locks the accounts of the move back this occurrence recorded, in id order: for an un-pay path
     * that takes the bill next (accounts, then the bill; the review of 93a31058, L2).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockMoveAccounts(UUID householdId, BillOccurrence occurrence) {
        if (!occurrence.fundMoveRecorded()) {
            return;
        }
        SortedSet<UUID> ids = new TreeSet<>();
        occurrence
                .fundMoveTransactionId()
                .flatMap(leg -> transactions.findByIdAndHouseholdId(leg, householdId))
                .flatMap(Transaction::transferGroupId)
                .ifPresent(
                        group ->
                                transactions
                                        .findTransferLegs(householdId, group)
                                        .forEach(leg -> ids.add(leg.accountId())));
        for (UUID id : ids) {
            accounts.findByIdAndHouseholdIdForUpdate(id, householdId);
        }
    }

    /**
     * Undoes the move back with its payment (un-pay, N1): a recorded transfer is deleted, a linked
     * one unlinked.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void undoMove(UUID actorId, UUID householdId, BillOccurrence occurrence) {
        Optional<UUID> leg = occurrence.fundMoveTransactionId();
        if (leg.isEmpty()) {
            return;
        }
        boolean recorded = occurrence.fundMoveRecorded();
        occurrence.fundMoveRemoved();
        if (occurrence.id() != null) {
            // Unlinked before its rows go, so nothing reads a move that is being deleted (L3).
            occurrences.saveAndFlush(occurrence);
        }
        if (!recorded) {
            return;
        }
        transactions
                .findByIdAndHouseholdId(leg.get(), householdId)
                .flatMap(Transaction::transferGroupId)
                .ifPresent(group -> transfers.delete(actorId, group));
    }

    /**
     * The bank's transfers from savings into the paid-from account of exactly {@code amount},
     * within 14 days of the payment, that nothing owns: what <i>Link the bank's transfer</i> offers
     * (N8). The arriving legs.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Transaction> unownedMoves(
            UUID householdId, UUID savingsId, UUID intoId, BigDecimal amount, LocalDate paidOn) {
        return occurrences.findUnownedMoves(
                householdId,
                savingsId,
                intoId,
                amount,
                paidOn.minusDays(MOVE_WINDOW_DAYS),
                paidOn.plusDays(MOVE_WINDOW_DAYS));
    }

    /**
     * The bills with, on each date of a saving-up bill whose money would move back from savings,
     * the bank's unowned transfer that move would link instead of recording one (N8): so <i>Mark
     * paid</i> and <i>Move later</i> can say "Link the bank's transfer from Savings". The same
     * query the write runs: a paid date with nothing moved, by its payment's account, stored {@code
     * covered} and paid date; a date still due, by the bill's paid-from account, what the fund
     * would cover of the budgeted amount, and today. A hint the write checks again. The bills
     * unchanged while the flag is off.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<BillView> withTransfersToLink(Household household, List<BillView> views) {
        if (!enabled) {
            return views;
        }
        List<BillView> out = new ArrayList<>(views.size());
        for (BillView view : views) {
            BillView.SaveUp saveUp = view.saveUp();
            boolean moves =
                    saveUp != null && saveUp.accountId() != null && !saveUp.accountArchived();
            out.add(moves ? linking(household, view) : view);
        }
        return out;
    }

    private BillView linking(Household household, BillView bill) {
        List<OccurrenceView> linked = new ArrayList<>(bill.occurrences().size());
        boolean changed = false;
        for (OccurrenceView occurrence : bill.occurrences()) {
            Optional<OccurrenceView.BankTransfer> transfer =
                    occurrence.status() == OccurrenceStatus.PAID
                            ? transferForPaid(household, bill.saveUp().accountId(), occurrence)
                            : transferForDue(household, bill, occurrence);
            linked.add(transfer.map(occurrence::linking).orElse(occurrence));
            changed |= transfer.isPresent();
        }
        return changed ? bill.withOccurrences(linked) : bill;
    }

    /** What <i>Move later</i> would link: {@link #moveBack}'s own checks and query. */
    private Optional<OccurrenceView.BankTransfer> transferForPaid(
            Household household, UUID savings, OccurrenceView occurrence) {
        UUID into = occurrence.paidFromAccountId();
        if (occurrence.fundMoveTransactionId() != null
                || occurrence.transactionId() == null
                || occurrence.fundCovered() == null
                || into == null
                || into.equals(savings)) {
            return Optional.empty();
        }
        boolean card =
                accounts.findByIdAndHouseholdId(into, household.id())
                        .map(Account::isCard)
                        .orElse(true);
        if (card) {
            return Optional.empty();
        }
        LocalDate paidOn =
                occurrence.paidDate() == null ? occurrence.dueDate() : occurrence.paidDate();
        return firstUnownedMove(
                household, savings, into, occurrence.fundCovered().amount(), paidOn);
    }

    /** What <i>Mark paid</i> with "Also move from Savings" would link, paid today as budgeted. */
    private Optional<OccurrenceView.BankTransfer> transferForDue(
            Household household, BillView bill, OccurrenceView occurrence) {
        BillView.PaidFrom from = bill.paidFrom();
        UUID savings = bill.saveUp().accountId();
        if (occurrence.status() != OccurrenceStatus.DUE
                || from == null
                || from.card()
                || from.archived()
                || from.accountId().equals(savings)) {
            return Optional.empty();
        }
        Optional<Bill> row = bills.findByIdAndHouseholdId(bill.id(), household.id());
        if (row.isEmpty()) {
            return Optional.empty();
        }
        BigDecimal covered =
                figures.coveredIfPaid(
                                row.get(),
                                occurrence.dueDate(),
                                occurrence.expectedAmount().amount(),
                                household.baseCurrency())
                        .map(Money::amount)
                        .orElse(BigDecimal.ZERO);
        return firstUnownedMove(household, savings, from.accountId(), covered, today());
    }

    private Optional<OccurrenceView.BankTransfer> firstUnownedMove(
            Household household, UUID savings, UUID into, BigDecimal amount, LocalDate paidOn) {
        if (amount.signum() <= 0) {
            return Optional.empty();
        }
        return unownedMoves(household.id(), savings, into, amount, paidOn).stream()
                .findFirst()
                .map(
                        leg ->
                                new OccurrenceView.BankTransfer(
                                        leg.id(),
                                        leg.date(),
                                        Money.of(amount, household.baseCurrency())));
    }

    // ------------------------------------------------------------------------------- reports

    /**
     * Reports' spread for the months {@code [from, to]} (D11), in the household's base currency.
     * Computed on read from the funds, the stored {@code covered} of each payment and the funds'
     * label months, so an early or late payment, or a bank re-dating a leg, changes no earlier
     * month. Empty while the flag is off and no fund exists.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<SaveUpSpread> spreadIn(Household household, YearMonth from, YearMonth to) {
        Currency currency = household.baseCurrency();
        List<BillFunds.Fund> all = funds.all(household.id());
        if (all.isEmpty()) {
            return List.of();
        }
        Map<UUID, Bill> billsById = new java.util.HashMap<>();
        for (BillFunds.Fund fund : all) {
            billsById.computeIfAbsent(
                    fund.billId(),
                    id -> bills.findByIdAndHouseholdId(id, household.id()).orElse(null));
        }
        List<SaveUpSpread> spread = new ArrayList<>();
        for (BillFunds.Fund fund : all) {
            Bill bill = billsById.get(fund.billId());
            if (bill == null) {
                continue;
            }
            UUID category = bill.categoryId().orElse(null);
            for (Map.Entry<YearMonth, Money> month : fund.setAsides().entrySet()) {
                if (!month.getKey().isBefore(from)
                        && !month.getKey().isAfter(to)
                        && month.getValue().amount().signum() != 0) {
                    spread.add(
                            new SaveUpSpread(
                                    month.getKey(),
                                    bill.id(),
                                    bill.name(),
                                    category,
                                    SaveUpSpread.Kind.SET_ASIDE,
                                    Money.of(month.getValue().amount(), currency)));
                }
            }
            if (fund.savingUntil() != null) {
                YearMonth last = fund.savingUntil().minusMonths(1);
                if (!last.isBefore(from) && !last.isAfter(to)) {
                    SaveUpPlan.Fund plan =
                            planOf(household.id(), bill.id(), fund.fundId(), currency);
                    // What its set-asides put in, less what payments really took: an occurrence
                    // still unpaid at the close is paid in full later, not by this fund.
                    BigDecimal held = BigDecimal.ZERO;
                    for (Map.Entry<YearMonth, Money> month : plan.setAsides().entrySet()) {
                        if (month.getKey().isBefore(fund.savingUntil())) {
                            held = held.add(month.getValue().amount());
                        }
                    }
                    for (BillOccurrence row : plan.recorded()) {
                        if (row.status() == OccurrenceStatus.PAID
                                && YearMonth.from(row.dueDate()).isBefore(fund.savingUntil())) {
                            held = held.subtract(row.fundCovered().orElse(BigDecimal.ZERO));
                        }
                    }
                    held = held.max(BigDecimal.ZERO);
                    if (held.signum() > 0) {
                        spread.add(
                                new SaveUpSpread(
                                        last,
                                        bill.id(),
                                        bill.name(),
                                        category,
                                        SaveUpSpread.Kind.RETURNED,
                                        Money.of(held.negate(), currency)));
                    }
                }
            }
        }
        // Each payment's covered amount over its category lines, in proportion; the last line
        // takes the rounding, so the lines add up to it exactly (N5).
        Map<UUID, List<com.budgetowl.bill.persistence.CoveredPayment>> byPayment =
                new java.util.LinkedHashMap<>();
        for (com.budgetowl.bill.persistence.CoveredPayment paid :
                occurrences.findCoveredPayments(
                        household.id(), from.atDay(1), to.plusMonths(1).atDay(1))) {
            byPayment.computeIfAbsent(paid.occurrenceId(), id -> new ArrayList<>()).add(paid);
        }
        int scale = Math.max(0, currency.getDefaultFractionDigits());
        for (List<com.budgetowl.bill.persistence.CoveredPayment> lines : byPayment.values()) {
            com.budgetowl.bill.persistence.CoveredPayment first = lines.getFirst();
            Bill bill = billsById.get(first.billId());
            if (bill == null || first.rowAmount().signum() == 0) {
                continue;
            }
            BigDecimal left = first.covered();
            for (int i = 0; i < lines.size(); i++) {
                com.budgetowl.bill.persistence.CoveredPayment line = lines.get(i);
                BigDecimal share =
                        i == lines.size() - 1
                                ? left
                                : first.covered()
                                        .multiply(line.lineAmount())
                                        .divide(
                                                first.rowAmount(),
                                                scale,
                                                java.math.RoundingMode.HALF_EVEN);
                left = left.subtract(share);
                if (share.signum() == 0) {
                    continue;
                }
                spread.add(
                        new SaveUpSpread(
                                YearMonth.from(line.date()),
                                bill.id(),
                                bill.name(),
                                line.categoryId(),
                                SaveUpSpread.Kind.COVERED,
                                Money.of(share.negate(), currency)));
            }
        }
        return List.copyOf(spread);
    }

    // ------------------------------------------------------------------------------- helpers

    /**
     * The savings account's unclaimed balance (M4, N6): its balance over all its rows dated on or
     * before today; less what goals kept in it have saved; less what goals kept in no account have
     * linked there; less what every active fund kept there holds now, this bill's own included (the
     * security review of 93a31058, H1), each at least 0.
     *
     * @param ownFundId the fund being written to
     * @param withoutOwnStarting for <i>Already saved</i>: the own fund's starting amount is the
     *     figure being set, so only the rest of what it holds is subtracted
     */
    public Money unclaimed(
            Household household, UUID accountId, UUID ownFundId, boolean withoutOwnStarting) {
        Currency currency = household.baseCurrency();
        Account account = accounts.findByIdAndHouseholdId(accountId, household.id()).orElseThrow();
        BigDecimal balance =
                account.openingBalance()
                        .amount()
                        .add(transactions.sumUpTo(household.id(), accountId, today()));
        Money claimed = funds.claimedByGoals(household.id(), accountId, currency);
        BigDecimal held = BigDecimal.ZERO;
        YearMonth now = currentMonth();
        for (BillFunds.Fund fund : funds.activeIn(household.id(), now)) {
            if (!accountId.equals(fund.accountId())) {
                continue;
            }
            Bill bill = bills.findByIdAndHouseholdId(fund.billId(), household.id()).orElse(null);
            if (bill == null) {
                continue;
            }
            SaveUpPlan.Fund plan = planOf(household.id(), fund.billId(), fund.fundId(), currency);
            BigDecimal holds =
                    heldNow(SaveUpPlan.figures(BillRow.of(bill), terms(bill), currency, plan, now));
            if (withoutOwnStarting && fund.fundId().equals(ownFundId)) {
                holds = holds.subtract(plan.startingAmount().amount());
            }
            held = held.add(holds.max(BigDecimal.ZERO));
        }
        return Money.of(balance.subtract(claimed.amount()).subtract(held), currency);
    }

    /** What a fund holds now: its set-asides so far, less a payment made from it this month. */
    private static BigDecimal heldNow(SaveUpPlan.Figures figures) {
        BigDecimal saved = figures.saved().amount();
        return figures.dueThisMonth() && figures.paidThisCycle()
                ? saved.subtract(figures.covered().amount())
                : saved;
    }

    private SaveUpPlan.Fund planOf(UUID householdId, UUID billId, UUID fundId, Currency currency) {
        return figures.forBill(householdId, billId, currency).stream()
                .filter(fund -> fund.fundId().equals(fundId))
                .findFirst()
                .orElseThrow(() -> new NotFoundException("no such fund"));
    }

    /** The bill's amount in force today, from its terms (ADR-0056). */
    private Money amountOn(Bill bill, Currency currency) {
        return Money.of(terms(bill).inForce(bill.id(), today()).expectedAmount(), currency);
    }

    private BillTermRow.History terms(Bill bill) {
        return BillTermRow.History.of(termHistory.timeline(bill.householdId()), List.of(bill.id()));
    }

    /**
     * The savings account (D5): the household's, base currency, open, not a card. Read under its
     * lock, which {@link #apply} has already taken before the bill's (L3).
     */
    private Account requireSavingsAccount(UUID accountId, Household household, String field) {
        if (accountId == null) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "choose the savings account",
                    Map.of("field", field));
        }
        Account account =
                accounts.findByIdAndHouseholdIdForUpdate(accountId, household.id())
                        .orElseThrow(() -> new NotFoundException("no such account"));
        if (account.isCard()
                || !account.currency().equals(household.baseCurrency())
                || account.isArchived()) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "money is saved in an open account in the household's currency, not a card",
                    Map.of("field", field, "reason", "save-up-account"));
        }
        return account;
    }

    /** A set-aside's From: the household's, base currency, open, never a card. */
    private Account requireFromAccount(UUID accountId, Household household) {
        Account account =
                accounts.findByIdAndHouseholdId(accountId, household.id())
                        .orElseThrow(() -> new NotFoundException("no such account"));
        if (account.isCard() || !account.currency().equals(household.baseCurrency())) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "set money aside from an account in the household's currency, not a card",
                    Map.of("field", "fromAccountId", "reason", "save-up-account"));
        }
        if (account.isArchived()) {
            throw new ConflictException(ErrorCode.ACCOUNT_ARCHIVED, "the account is archived");
        }
        return account;
    }

    private void requireEnabled() {
        if (!enabled) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "this server does not offer saving up for a bill yet",
                    Map.of("field", "saveUp", "reason", "save-up-unavailable"));
        }
    }

    private YearMonth currentMonth() {
        return YearMonth.from(today());
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    /** For a schedule the summary needs to tell apart from a plain one. */
    static boolean isOneTime(Recurrence recurrence) {
        return recurrence.kind() == ScheduleKind.ONE_TIME;
    }
}
