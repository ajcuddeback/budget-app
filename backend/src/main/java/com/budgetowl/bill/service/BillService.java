package com.budgetowl.bill.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bill.domain.Bill;
import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.bill.domain.OccurrenceStatus;
import com.budgetowl.bill.domain.StatusSource;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.bill.persistence.BillRepository;
import com.budgetowl.category.domain.Category;
import com.budgetowl.category.persistence.CategoryRepository;
import com.budgetowl.common.AmountText;
import com.budgetowl.common.CalendarRange;
import com.budgetowl.common.Change;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.ForbiddenException;
import com.budgetowl.common.HouseholdDay;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.MonthTerm;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.schedule.ScheduleKind;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.domain.DebtPayment;
import com.budgetowl.debt.persistence.DebtRepository;
import com.budgetowl.debt.service.DebtBox;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.payee.service.PayeeService;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionAccount;
import com.budgetowl.transaction.service.LedgerRowChange;
import com.budgetowl.transaction.service.PlannedSpending;
import com.budgetowl.transaction.service.RecordedTransactionGuard;
import com.budgetowl.transaction.service.TransactionService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Currency;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Bills: what a household expects to pay, and what it says it paid.
 *
 * <p>Scoping and roles work as everywhere else — membership resolved first, every repository call
 * given that household's id, a {@code VIEWER} never writes, another household's row a {@code 404}.
 * The database carries the same rule structurally: the bill, category and transaction foreign keys
 * are composite on {@code (id, household_id)}.
 *
 * <p>Four rules are specific to this service:
 *
 * <ul>
 *   <li><b>A transaction is written only when the household names the account</b> (ADR-0045).
 *       Marking a bill paid records a plan fact; "Paid from" also records the spending in that
 *       account, in the same save. Un-paying deletes a transaction the payment recorded, and never
 *       one it was merely linked to.
 *   <li><b>Occurrences are projected, not generated</b> (ADR-0032). Listing a period computes them
 *       from each bill's schedule and writes nothing; a row appears only when somebody records
 *       something. There is no job and no clock in the write path.
 *   <li><b>Overdue is derived per request.</b> It is the only thing here that reads the clock, so
 *       an instance that was switched off for a month is correct the moment it comes back.
 *   <li><b>A retired bill keeps its history and takes no new records.</b> It is retired, not
 *       erased.
 * </ul>
 *
 * <p><b>Nothing here logs an amount.</b> A bill's figure is somebody's rent. Audit lines carry ids,
 * dates and statuses.
 */
@Service
public class BillService {

    /**
     * The cap on a household's bills.
     *
     * <p>The list is not paged — the Bills &amp; Income page shows every bill and its headline is a
     * sum over all of them, so paging would make that figure either wrong or a second query. The
     * cap is what makes not paging safe rather than merely convenient.
     */
    public static final int MAXIMUM_PER_HOUSEHOLD = 200;

    /**
     * The cap on rows recorded against one bill.
     *
     * <p>An {@code IRREGULAR} bill accepts a record against <b>any</b> date, because it projects
     * nothing and recording is what brings its occurrences into being (ADR-0032). That is the right
     * design and it is also an unbounded write: a caller holding write access could walk dates and
     * add a row per request until the disk filled — on a machine in somebody's house. The bound is
     * generous enough that no real household meets it (a weekly bill recorded without a gap for
     * ninety years) and small enough to be a bound.
     */
    public static final int MAXIMUM_OCCURRENCES_PER_BILL = 5_000;

    private static final Logger log = LoggerFactory.getLogger(BillService.class);

    private final BillRepository bills;
    private final BillOccurrenceRepository occurrences;
    private final CategoryRepository categories;
    private final AccountRepository accounts;
    private final DebtRepository debts;
    private final DebtBox debtBox;
    private final com.budgetowl.debt.service.BillClaims claims;
    private final MembershipService memberships;
    private final TransactionService transactions;
    private final RecordedTransactionGuard recordedElsewhere;
    private final PayeeService payees;
    private final BillTermsHistoryService termHistory;
    private final SaveUpFunds saveUpFunds;

    /**
     * Resolved on use: the save-up service records transfers, and the transfer service's card
     * payments reach this one (ADR-0093). A constructor reference would be a cycle.
     */
    private final org.springframework.beans.factory.ObjectProvider<BillSaveUpService> saveUps;

    private final Clock clock;

    public BillService(
            BillRepository bills,
            BillOccurrenceRepository occurrences,
            CategoryRepository categories,
            AccountRepository accounts,
            DebtRepository debts,
            DebtBox debtBox,
            com.budgetowl.debt.service.BillClaims claims,
            MembershipService memberships,
            TransactionService transactions,
            RecordedTransactionGuard recordedElsewhere,
            PayeeService payees,
            BillTermsHistoryService termHistory,
            SaveUpFunds saveUpFunds,
            org.springframework.beans.factory.ObjectProvider<BillSaveUpService> saveUps,
            Clock clock) {
        this.bills = bills;
        this.occurrences = occurrences;
        this.categories = categories;
        this.accounts = accounts;
        this.debts = debts;
        this.debtBox = debtBox;
        this.claims = claims;
        this.memberships = memberships;
        this.transactions = transactions;
        this.recordedElsewhere = recordedElsewhere;
        this.payees = payees;
        this.termHistory = termHistory;
        this.saveUpFunds = saveUpFunds;
        this.saveUps = saveUps;
        this.clock = clock;
    }

    // ----------------------------------------------------------------------------------- bills

    /**
     * One month's bills, each with the occurrences its schedule implies, plus the month's total.
     */
    @Transactional(readOnly = true)
    public BillsForPeriod list(UUID actorId, YearMonth period, boolean includeInactive) {
        Household household = memberships.requireMembership(actorId).household();
        BillsForPeriod found = BillPlan.forPeriod(inputsFor(actorId, period), includeInactive);
        // What each saving-up date's move back would link (N8); the figures are unchanged.
        return new BillsForPeriod(
                saveUps.getObject().withTransfersToLink(household, found.bills()),
                found.total(),
                found.outstanding(),
                found.overdue(),
                found.byAccount());
    }

    /**
     * Every bill of the caller's household with the month's recorded facts: the one load the live
     * list and the planner's overlay both compute from (ADR-0061).
     */
    @Transactional(readOnly = true)
    public BillInputs inputsFor(UUID actorId, YearMonth period) {
        Household household = memberships.requireMembership(actorId).household();
        return loadInputs(household, bills.findAllForHousehold(household.id(), true), period);
    }

    /** The retired bills, by name: a month's bills line says they count nothing (ADR-0049). */
    @Transactional(readOnly = true)
    public List<MonthTerm.NotCounted> retired(UUID actorId) {
        Household household = memberships.requireMembership(actorId).household();
        return BillPlan.retired(
                bills.findAllForHousehold(household.id(), true).stream().map(BillRow::of).toList());
    }

    @Transactional(readOnly = true)
    public BillView get(UUID actorId, UUID billId, YearMonth period) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        Household household = membership.household();
        List<BillView> found = views(household, List.of(require(billId, household.id())), period);
        return saveUps.getObject().withTransfersToLink(household, found).getFirst();
    }

    /**
     * @throws ForbiddenException for a {@code VIEWER}
     * @throws ConflictException {@code bill-name-taken}, {@code bill-limit-reached}
     */
    @Transactional
    public BillView create(UUID actorId, NewBill requested) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();

        if (bills.countByHouseholdId(household.id()) >= MAXIMUM_PER_HOUSEHOLD) {
            throw new ConflictException(
                    ErrorCode.CONFLICT, "this household already has the most bills we allow");
        }

        if (requested.saveUp() != null && requested.saveUp().accountId() != null) {
            // The savings account before the bill (L3), so Already saved is checked under its
            // lock (the review of 93a31058, L5). Not this household's: answered where it is used.
            accounts.findByIdAndHouseholdIdForUpdate(
                    requested.saveUp().accountId(), household.id());
        }
        Currency currency = household.baseCurrency();
        Bill bill =
                Bill.of(
                        household,
                        requested.name(),
                        amount(requested.expectedAmount(), currency),
                        requested.recurrence(),
                        currency);
        bill.fileUnder(requireCategoryOrNull(requested.categoryId(), household.id()));
        bill.variesBy(
                requested.amountVaries(),
                tolerance(requested.amountVaries(), requested.tolerance(), currency));
        bill.startOn(startDate(requested.startDate()));
        endOn(bill, requested.endDate(), "endDate");
        if (requested.paidFromAccountId() != null) {
            bill.paidFrom(requirePayingAccount(requested.paidFromAccountId(), household));
        }
        bill.payAt(requested.payUrl());

        Bill saved = saveDistinctly(bill);
        // The first terms, undated: the bill's columns are their mirror from here on (ADR-0056).
        termHistory.writeFirst(saved, currency);
        if (requested.saveUp() != null) {
            saveUps.getObject()
                    .apply(
                            household,
                            requireLocked(saved.id(), household.id()),
                            Optional.of(requested.saveUp()),
                            false);
        }
        log.info(
                "bill created householdId={} billId={} byUserId={} schedule={}",
                household.id(),
                saved.id(),
                actorId,
                saved.recurrence().kind());
        return views(household, List.of(saved), null).getFirst();
    }

    /**
     * A partial update. The schedule and the varies/tolerance pair each move wholesale.
     *
     * <p>Changing the schedule re-projects periods nobody recorded anything against, the past
     * included. ADR-0032 explains why that is the right trade and how a settled period is kept.
     */
    @Transactional
    public BillView update(UUID actorId, UUID billId, BillChanges changes) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        if (changes.saveUp() instanceof Change.SetTo<BillSaveUpService.SaveUpRequest> on
                && on.value().accountId() != null) {
            // The savings account before the bill (L3, L5), as on create.
            accounts.findByIdAndHouseholdIdForUpdate(on.value().accountId(), household.id());
        }
        Bill bill = require(billId, household.id());
        Currency currency = household.baseCurrency();

        requireCurrentVersion(bill.version(), changes.version(), "bill");

        if (changes.name() != null) {
            bill.rename(changes.name());
        }
        boolean rescheduled =
                changes.recurrence() != null && !changes.recurrence().equals(bill.recurrence());
        if (rescheduled) {
            if (bill.recurrence().kind() == ScheduleKind.ONE_TIME
                    && occurrences.countForBill(household.id(), billId) > 0) {
                throw new ConflictException(
                        ErrorCode.ONE_TIME_ALREADY_SETTLED,
                        "this one-time bill is already paid or marked; undo it first");
            }
            bill.rescheduleTo(changes.recurrence());
        }
        switch (changes.startDate()) {
            case Change.Unchanged<LocalDate> ignored -> {
                if (rescheduled && bill.firstDateIsStart()) {
                    // Fortnightly and every few months start on their first date, and neither
                    // client sends a start for them: the start follows the first date, earlier as
                    // well as later. Keeping the old one would hide every date before it (#210).
                    bill.startOn(null);
                } else if (rescheduled) {
                    bill.startOn(bill.startDate().orElse(null));
                }
            }
            case Change.Cleared<LocalDate> ignored -> bill.startOn(null);
            case Change.SetTo<LocalDate> start -> bill.startOn(startDate(start.value()));
        }
        switch (changes.endDate()) {
            // Absent leaves it: an older phone's edit never drops an end date (#85). It is still
            // checked against a start date or schedule that moved, and a one-time bill has none.
            case Change.Unchanged<LocalDate> ignored ->
                    endOn(bill, bill.endDate().orElse(null), "startDate");
            case Change.Cleared<LocalDate> ignored -> endOn(bill, null, "endDate");
            case Change.SetTo<LocalDate> end -> endOn(bill, end.value(), "endDate");
        }
        switch (changes.paidFromAccountId()) {
            case Change.Unchanged<UUID> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<UUID> ignored -> bill.paidFrom(null);
            case Change.SetTo<UUID> account ->
                    bill.paidFrom(requirePayingAccount(account.value(), household));
        }
        switch (changes.payUrl()) {
            case Change.Unchanged<String> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<String> ignored -> bill.payAt(null);
            case Change.SetTo<String> url -> bill.payAt(url.value());
        }
        switch (changes.categoryId()) {
            case Change.Unchanged<UUID> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<UUID> ignored -> bill.fileUnder(null);
            case Change.SetTo<UUID> filed ->
                    bill.fileUnder(requireCategory(filed.value(), household.id()).id());
        }
        boolean amountMentioned =
                changes.expectedAmount() != null
                        || changes.amountVaries() != null
                        || changes.tolerance() != null;
        if (changes.amountVaries() == null && changes.tolerance() != null) {
            // A tolerance without saying whether the amount varies is ambiguous: it would set a
            // number that means nothing on a fixed bill. Refused rather than guessed at.
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "send amountVaries alongside a tolerance",
                    Map.of("field", "tolerance"));
        }
        if (amountMentioned) {
            // The amount terms change from a date (ADR-0056): by default today, so an older
            // client's edit never re-prices an occurrence before it.
            LocalDate from =
                    changes.effectiveFrom() == null
                            ? today()
                            : CalendarRange.within(changes.effectiveFrom(), "effectiveFrom");
            termHistory.change(
                    bill,
                    currency,
                    from,
                    changes.expectedAmount() == null
                            ? null
                            : amount(changes.expectedAmount(), currency),
                    changes.amountVaries(),
                    changes.amountVaries() == null
                            ? null
                            : tolerance(changes.amountVaries(), changes.tolerance(), currency));
        } else if (changes.effectiveFrom() != null) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "send the amount that takes effect",
                    Map.of("field", "effectiveFrom"));
        }
        if (changes.active() != null) {
            if (changes.active()) {
                bill.activate();
            } else {
                bill.deactivate();
            }
        }

        Bill saved = saveDistinctly(bill);
        Optional<BillSaveUpService.SaveUpRequest> saveUp =
                switch (changes.saveUp()) {
                    case Change.Unchanged<BillSaveUpService.SaveUpRequest> ignored -> null;
                    case Change.Cleared<BillSaveUpService.SaveUpRequest> ignored ->
                            Optional.empty();
                    case Change.SetTo<BillSaveUpService.SaveUpRequest> on ->
                            Optional.of(on.value());
                };
        saveUps.getObject().apply(household, saved, saveUp, rescheduled || amountMentioned);
        log.info(
                "bill updated householdId={} billId={} byUserId={} active={}",
                household.id(),
                billId,
                actorId,
                saved.isActive());
        return views(household, List.of(saved), null).getFirst();
    }

    /**
     * Deletes a bill and everything recorded about it.
     *
     * <p><b>No transaction is deleted.</b> A bill is a plan; a transaction is a record of something
     * that happened in the world and outlives any plan it was filed under (ADR-0025). Retiring is
     * the usual answer and keeps the history — this is for a bill that was a mistake.
     */
    @Transactional
    public void delete(UUID actorId, UUID billId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        Bill bill = require(billId, householdId);

        bills.delete(bill);
        log.info("bill deleted householdId={} billId={} byUserId={}", householdId, billId, actorId);
    }

    // ----------------------------------------------------------------------------- occurrences

    /**
     * Records what the household says about one occurrence — the one-tap action on the page.
     *
     * <p><b>Idempotent, and it creates the row.</b> The URL is valid before anything exists at it
     * (ADR-0032), so this is the whole write path: an upsert on {@code (billId, dueDate)}.
     *
     * @param dueDate must be a date the bill's schedule implies, or one a row already exists at. An
     *     {@code IRREGULAR} bill is the exception: it projects nothing by definition, so recording
     *     against a date is what brings the occurrence into being
     * @throws NotFoundException if the date is not an occurrence of this bill and cannot become one
     * @throws ConflictException {@code bill-inactive}
     * @throws InvalidRequestException {@code validation-failed} naming {@code today}, for a date
     *     that is not today anywhere on Earth
     */
    @Transactional
    public OccurrenceView record(
            UUID actorId, UUID billId, LocalDate dueDate, StatusRecord recorded) {
        return record(actorId, billId, dueDate, recorded, null);
    }

    /**
     * {@link #record(UUID, UUID, LocalDate, StatusRecord)}, running {@code beforeTheBill} once the
     * accounts and the transaction are held and the bill is shown to be the household's, and before
     * the bill is locked (#127: the debt payment's lock goes there).
     */
    @Transactional
    public OccurrenceView record(
            UUID actorId,
            UUID billId,
            LocalDate dueDate,
            StatusRecord recorded,
            BeforeTheBill beforeTheBill) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        CalendarRange.within(dueDate, "dueDate");
        // The household's today, not the server's UTC one: east of UTC, the morning of the 1st is
        // still the 31st on the server, and a one-tap payment would land in the month before.
        HouseholdDay day = HouseholdDay.of(recorded.today(), clock.instant(), today());
        Household household = membership.household();
        UUID readTransactionId =
                lockBeforeTheBill(household.id(), billId, dueDate, recorded.paidFromAccountId());
        runBeforeTheBill(household.id(), billId, dueDate, beforeTheBill);
        // Locked, so a hand-set status and a card payment's automatic match of the same bill queue.
        Bill bill = requireLocked(billId, household.id());
        requireUnchanged(household.id(), billId, dueDate, readTransactionId);
        Currency currency = household.baseCurrency();

        if (recorded.paidFromAccountId() != null) {
            requireRecordablePayment(household.id(), billId);
        }
        if (recorded.paidFromAccountId() != null && recorded.status() != OccurrenceStatus.PAID) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "only a payment is paid from an account",
                    Map.of("field", "paidFromAccountId"));
        }

        BillOccurrence occurrence = occurrenceToRecord(household, bill, dueDate);

        if (recorded.requireTransaction()
                && recorded.status() == OccurrenceStatus.PAID
                && recorded.paidFromAccountId() == null
                && occurrence.transactionId().isEmpty()) {
            // Opted in (#115): marking paid records a payment or links a transaction. Re-stating a
            // payment that already has one is fine; a tick with nothing behind it is not. Refused
            // before anything is written.
            throw new InvalidRequestException(
                    ErrorCode.BILL_PAID_NEEDS_TRANSACTION,
                    "mark it paid from an account, or link a transaction",
                    Map.of("field", "paidFromAccountId"));
        }

        switch (recorded.status()) {
            case DUE -> {
                saveUps.getObject().undoMove(actorId, household.id(), occurrence);
                undoRecordedPayment(household.id(), occurrence);
                occurrence.markDue();
            }
            case SKIPPED -> {
                saveUps.getObject().undoMove(actorId, household.id(), occurrence);
                undoRecordedPayment(household.id(), occurrence);
                occurrence.markSkipped();
            }
            case PAID ->
                    markPaid(
                            household,
                            bill,
                            occurrence,
                            recorded.actualAmount() == null
                                    // One tap: "I paid it" means "I paid what was budgeted".
                                    ? Money.of(occurrence.expectedAmount(), currency)
                                    : amount(recorded.actualAmount(), currency),
                            recorded.paidDate() == null ? day.markedPaidOn() : recorded.paidDate(),
                            recorded.paidFromAccountId());
        }

        BillOccurrence saved = saveOccurrenceDistinctly(occurrence);
        if (recorded.moveFromSavings()
                && saved.status() == OccurrenceStatus.PAID
                && saved.fundMoveTransactionId().isEmpty()) {
            // "Also move from Savings" (D10): what the fund covered, back in the same save.
            saveUps.getObject().moveBack(actorId, household, saved, null);
            saved = occurrences.saveAndFlush(saved);
        }
        log.info(
                "bill occurrence recorded householdId={} billId={} dueDate={} status={}"
                        + " byUserId={}",
                household.id(),
                billId,
                dueDate,
                saved.status(),
                actorId);
        return viewOf(household, bill, saved);
    }

    /**
     * One recorded occurrence as the occurrence {@code PUT} answers with it. For a writer that
     * settled the occurrence elsewhere (linking a transaction, #115) and must answer in the same
     * shape.
     *
     * @throws NotFoundException for a bill that is not this household's, or a date nothing is
     *     recorded at
     */
    @Transactional(readOnly = true)
    public OccurrenceView recordedOccurrence(UUID actorId, UUID billId, LocalDate dueDate) {
        Household household = memberships.requireMembership(actorId).household();
        Bill bill = require(billId, household.id());
        BillOccurrence row =
                occurrences
                        .findOne(household.id(), billId, dueDate)
                        .orElseThrow(() -> new NotFoundException("no such occurrence"));
        return viewOf(household, bill, row);
    }

    /**
     * Whether a payment can be recorded from an account for this bill, for a draft that will record
     * it later (a check-in's MARK_PAID, #115). The very test {@link #record} applies.
     *
     * @throws InvalidRequestException {@code validation-failed}, {@code reason: pay-the-card}
     */
    @Transactional(readOnly = true)
    public void requirePaidFromAllowed(UUID actorId, UUID billId) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        require(billId, householdId);
        requireRecordablePayment(householdId, billId);
    }

    private void requireRecordablePayment(UUID householdId, UUID billId) {
        if (debts.findByHouseholdIdAndBillId(householdId, billId)
                .filter(debt -> debt.isBalanceFromAccount() || heldAtACard(householdId, debt))
                .isPresent()) {
            // A manually tracked debt held at a card is paid by paying the card too (#176, G3):
            // Pay a card moves the card and marks this bill; a spending row would move neither.
            // The card's ledger is the record of what it owes: Pay a card is how this bill is paid,
            // and a spending row here would count the payment a second time.
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "this bill is paid by paying the card",
                    Map.of("field", "paidFromAccountId", "reason", "pay-the-card"));
        }
    }

    private boolean heldAtACard(UUID householdId, Debt debt) {
        return debt.accountId()
                .flatMap(held -> accounts.findByIdAndHouseholdId(held, householdId))
                .filter(Account::isCard)
                .isPresent();
    }

    /**
     * Says that the automatic mark that just marked this date paid held the debt's pay-down back
     * for a payment logged by hand (V95, #176): Needs you asks about it however long ago it was,
     * and deleting that payment records the bank's. Within the mark's transaction; no money moves.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void holdDebtPayment(UUID actorId, UUID occurrenceId) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        occurrences
                .findByIdAndHouseholdId(occurrenceId, householdId)
                .ifPresent(
                        occurrence -> {
                            occurrence.debtPaymentHeld(true);
                            occurrences.saveAndFlush(occurrence);
                        });
    }

    /** The row id of the occurrence recorded at this date, for a debt payment that names it. */
    @Transactional(readOnly = true)
    public UUID recordedOccurrenceId(UUID actorId, UUID billId, LocalDate dueDate) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        return occurrences
                .findOne(householdId, billId, dueDate)
                .map(BillOccurrence::id)
                .orElseThrow(() -> new NotFoundException("no such occurrence"));
    }

    private OccurrenceView viewOf(Household household, Bill bill, BillOccurrence saved) {
        return BillPlan.occurrenceView(
                BillRow.of(bill),
                new ProjectedOccurrence(saved.dueDate(), saved),
                household.baseCurrency(),
                today(),
                paidFrom(household.id(), List.of(saved)),
                BillTermRow.History.of(
                        termHistory.timeline(household.id(), List.of(bill.id())),
                        List.of(bill.id())));
    }

    /**
     * Marks an occurrence paid, and keeps the transaction its payment recorded in step.
     *
     * <p>With {@code paidFromAccountId}, the spending is recorded in that account — or, when this
     * payment already recorded one in another account, moved there by recording it afresh. Without
     * one, whatever is linked stays linked, and a transaction this payment recorded follows the
     * amount and date. A transaction linked some other way (a check-in's charge) is never
     * re-recorded: un-pay first. One this payment recorded that is now half of a transfer is not
     * the payment's alone, so it is neither moved nor re-stated: un-pay or split the transfer
     * first.
     *
     * @throws ConflictException {@code bill-payment-linked}, rather than writing a second
     *     transaction beside the one already linked
     */
    private void markPaid(
            Household household,
            Bill bill,
            BillOccurrence occurrence,
            Money actual,
            LocalDate paidOn,
            UUID paidFromAccountId) {
        // Named for the request field it came from; the transaction would say "date".
        CalendarRange.within(paidOn, "paidDate");
        if (occurrence.fundMoveTransactionId().isPresent()
                && (occurrence
                                .actualAmount()
                                .map(was -> was.compareTo(actual.amount()) != 0)
                                .orElse(true)
                        || paidFromAccountId != null
                                && occurrence.transactionId().isPresent()
                                && !paidFromAccountId.equals(
                                        accountOf(
                                                household.id(),
                                                occurrence.transactionId().get())))) {
            // While a move back exists the payment's amount is frozen (D13).
            throw new ConflictException(
                    ErrorCode.BILL_FUND_MOVED, "undo the move from savings first");
        }
        UUID transactionId = occurrence.transactionId().orElse(null);
        boolean recordedHere = ownsTransaction(household.id(), occurrence);
        boolean nowInTransfer = occurrence.recordedTransaction() && !recordedHere;
        if (transactionId != null
                && !recordedHere
                && (paidFromAccountId != null || nowInTransfer)) {
            throw new ConflictException(
                    ErrorCode.BILL_PAYMENT_LINKED,
                    "this payment's transaction is not the bill's alone");
        }
        if ((paidFromAccountId != null || recordedHere) && !actual.isPositive()) {
            // Zero moves no money, and a transaction of zero is refused by the ledger too.
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "a payment from an account is more than zero",
                    Map.of("field", "actualAmount"));
        }
        UUID payeeId = recordedHere || paidFromAccountId != null ? payeeFor(household, bill) : null;

        if (recordedHere
                && paidFromAccountId != null
                && !paidFromAccountId.equals(accountOf(household.id(), transactionId))) {
            transactions.deleteRecordedUnlessSettled(
                    household.id(), transactionId, ErrorCode.BILL_PAYMENT_TRANSACTION_LINKED);
            transactionId = null;
            recordedHere = false;
        }
        if (recordedHere) {
            transactions.amendRecorded(household.id(), transactionId, paidOn, actual, payeeId);
        } else if (paidFromAccountId != null) {
            transactionId =
                    transactions
                            .recordSpending(
                                    household,
                                    new PlannedSpending(
                                            paidFromAccountId,
                                            paidOn,
                                            actual,
                                            payeeId,
                                            bill.categoryId().orElse(null)),
                                    "paidFromAccountId")
                            .id();
            recordedHere = true;
        }
        occurrence.markPaid(
                actual,
                paidOn,
                transactionId,
                recordedHere,
                StatusSource.MANUAL,
                household.baseCurrency());
    }

    /**
     * What every writer of an occurrence holds before it locks the bill (the lock order in
     * docs/features/bills-and-income.md): the accounts a payment touches, in id order (the one it
     * is paid from, and the one the transaction it recorded is in), then that transaction's row. An
     * attach and a detach take the transaction first and the bill last, so the three agree.
     */
    private UUID lockBeforeTheBill(
            UUID householdId, UUID billId, LocalDate dueDate, UUID paidFromAccountId) {
        UUID recordedId =
                occurrences.findLinkedTransactionId(householdId, billId, dueDate).orElse(null);
        java.util.SortedSet<UUID> accountIds = new java.util.TreeSet<>();
        if (paidFromAccountId != null) {
            accountIds.add(paidFromAccountId);
        }
        if (recordedId != null) {
            UUID account = accountOf(householdId, recordedId);
            if (account != null) {
                accountIds.add(account);
            }
        }
        // A saving-up bill's savings account too, before the bill (L3): the move back, or its
        // undo, writes there in the same save.
        saveUps.getObject()
                .savingsAccountFor(householdId, billId, dueDate, null)
                .ifPresent(accountIds::add);
        for (UUID accountId : accountIds) {
            // An account that is not this household's is answered where it is used.
            accounts.findByIdAndHouseholdIdForUpdate(accountId, householdId);
        }
        if (recordedId != null) {
            transactions.lockRow(householdId, recordedId);
        }
        return recordedId;
    }

    /**
     * The accounts and the transaction were locked for the occurrence as it stood before the bill
     * was. A writer that got in between (it held the bill) may have recorded or replaced the
     * transaction, whose account and row this one then never locked, and whose debt payment this
     * one's hook never saw. Nothing is written on a stale read: the caller retries (409
     * stale-version, nothing changed).
     */
    private void requireUnchanged(
            UUID householdId, UUID billId, LocalDate dueDate, UUID readTransactionId) {
        UUID now = occurrences.findLinkedTransactionId(householdId, billId, dueDate).orElse(null);
        if (!Objects.equals(now, readTransactionId)) {
            throw new ConflictException(
                    ErrorCode.STALE_VERSION, "the occurrence changed while it was being recorded");
        }
    }

    private void runBeforeTheBill(
            UUID householdId, UUID billId, LocalDate dueDate, BeforeTheBill beforeTheBill) {
        if (beforeTheBill == null) {
            return;
        }
        // A bill that is not the household's is a 404 before anything else looks at it.
        require(billId, householdId);
        beforeTheBill.hold(
                occurrences
                        .findOne(householdId, billId, dueDate)
                        .map(
                                row ->
                                        new BeforeTheBill.Held(
                                                row.id(),
                                                row.transactionId().orElse(null),
                                                row.transactionId().isPresent()
                                                        && ownsTransaction(householdId, row)))
                        .orElse(null));
    }

    /** Un-paying removes a transaction the payment recorded; a linked one is only unlinked. */
    private void undoRecordedPayment(UUID householdId, BillOccurrence occurrence) {
        if (ownsTransaction(householdId, occurrence)) {
            transactions.deleteRecordedUnlessSettled(
                    householdId,
                    occurrence.transactionId().orElseThrow(),
                    ErrorCode.BILL_PAYMENT_TRANSACTION_LINKED);
        }
    }

    /**
     * Whether the payment still owns the transaction it recorded. One that has since become half of
     * a transfer belongs to the transfer as well, and is treated as merely linked.
     */
    private boolean ownsTransaction(UUID householdId, BillOccurrence occurrence) {
        return occurrence.recordedTransaction()
                && !transactions.isTransferHalf(
                        householdId, occurrence.transactionId().orElseThrow());
    }

    /** The ledger row a "Paid from" payment writes is paid to the bill, by name. */
    private UUID payeeFor(Household household, Bill bill) {
        return payees.getOrCreate(household, bill.name()).id();
    }

    private UUID accountOf(UUID householdId, UUID transactionId) {
        TransactionAccount account =
                transactions.accountsOf(householdId, List.of(transactionId)).get(transactionId);
        return account == null ? null : account.accountId();
    }

    /** The account each recorded row's transaction is in, in one query. */
    private Map<UUID, TransactionAccount> paidFrom(UUID householdId, List<BillOccurrence> rows) {
        return transactions.accountsOf(
                householdId,
                rows.stream()
                        .map(row -> row.transactionId().orElse(null))
                        .filter(Objects::nonNull)
                        .toList());
    }

    /**
     * What a completed weekly check-in records about one occurrence: paid (with the charge that
     * paid it, when there is one) or skipped.
     *
     * <p><b>The same path as {@link #record}</b> — the same role check, the same retired-bill and
     * projection gates, the same per-bill cap and identity index — with the two things the
     * occurrence {@code PUT} does not carry: the transaction, and whether a person said so ({@code
     * MANUAL}) or a charge rule did ({@code AUTO_MATCHED}, the value bills reserved for exactly
     * this). It refuses an occurrence that is no longer {@code DUE}: the check-in only ever settles
     * what was still owed when it was shown.
     *
     * @param actual the amount paid, for {@code PAID}; null for "what was budgeted"
     * @param transactionId the charge, or null. {@code ux_bill_occurrences_transaction_id} refuses
     *     one that already settles another occurrence
     * @return the occurrence's row id, for a debt payment that names it
     * @throws ConflictException {@code bill-inactive}; {@code conflict} for an occurrence already
     *     settled, or a charge already attached
     */
    @Transactional
    public UUID recordFromCheckIn(
            UUID actorId,
            UUID billId,
            LocalDate dueDate,
            OccurrenceStatus status,
            Money actual,
            LocalDate paidDate,
            UUID transactionId,
            StatusSource source) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        CalendarRange.within(dueDate, "dueDate");
        // Locked, as the occurrence PUT locks it: a hand attach, a card payment's match and a
        // rule's auto-attach of the same bill queue instead of racing the identity index.
        Bill bill = requireLocked(billId, household.id());
        Currency currency = household.baseCurrency();
        if (!bill.isActive()) {
            throw new ConflictException(
                    ErrorCode.BILL_INACTIVE,
                    "this bill is retired; restore it to record against it");
        }

        BillOccurrence occurrence = occurrenceToRecord(household, bill, dueDate);
        if (occurrence.status() != OccurrenceStatus.DUE) {
            throw new ConflictException(ErrorCode.CONFLICT, "this occurrence is already recorded");
        }
        if (transactionId != null) {
            recordedElsewhere.requireNotRecordedByDebtPaymentOrGoal(household.id(), transactionId);
        }
        switch (status) {
            case SKIPPED -> occurrence.markSkipped();
            case PAID ->
                    occurrence.markPaid(
                            actual == null
                                    ? Money.of(occurrence.expectedAmount(), currency)
                                    : actual,
                            paidDate,
                            transactionId,
                            false,
                            source,
                            currency);
            case DUE -> throw new IllegalArgumentException("a check-in settles an occurrence");
        }
        BillOccurrence saved = saveOccurrenceDistinctly(occurrence);
        log.info(
                "bill occurrence recorded from a check-in householdId={} billId={} dueDate={}"
                        + " status={} source={} byUserId={}",
                household.id(),
                billId,
                dueDate,
                saved.status(),
                saved.statusSource(),
                actorId);
        return saved.id();
    }

    /**
     * Links an existing transaction to an occurrence, by hand (#112, #115): the occurrence becomes
     * {@code PAID} for the transaction's amount on its date, or, when it was already {@code PAID}
     * with no transaction, stays exactly as paid and gains the link and the transaction's amount
     * (so the bill is not counted twice, and the transaction stops counting as unplanned).
     *
     * <p>The same role check, retired-bill and projection gates as {@link #recordFromCheckIn}, and
     * the bill is locked first. An occurrence that is skipped, or already has a transaction, is a
     * {@code 409 conflict}: the weekly check-in's settle keeps its own, stricter rule.
     *
     * @return the occurrence's row id, for a debt payment that names it, and whether an occurrence
     *     already paid was filled in
     * @throws ConflictException {@code bill-inactive}; {@code conflict}
     */
    @Transactional
    public LinkedOccurrence attachTransaction(
            UUID actorId,
            UUID billId,
            LocalDate dueDate,
            Money actual,
            LocalDate paidDate,
            UUID transactionId,
            StatusSource source) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        CalendarRange.within(dueDate, "dueDate");
        Bill bill = requireLocked(billId, household.id());
        Currency currency = household.baseCurrency();
        if (!bill.isActive()) {
            throw new ConflictException(
                    ErrorCode.BILL_INACTIVE,
                    "this bill is retired; restore it to record against it");
        }
        BillOccurrence occurrence = occurrenceToRecord(household, bill, dueDate);
        recordedElsewhere.requireNotRecordedByDebtPaymentOrGoal(household.id(), transactionId);
        boolean filled = occurrence.isPaidWithoutTransaction();
        if (filled) {
            occurrence.fillTransaction(actual, transactionId, currency);
        } else if (occurrence.status() == OccurrenceStatus.DUE
                && occurrence.transactionId().isEmpty()) {
            occurrence.markPaid(actual, paidDate, transactionId, false, source, currency);
        } else {
            throw new ConflictException(ErrorCode.CONFLICT, "this occurrence is already recorded");
        }
        BillOccurrence saved = saveOccurrenceDistinctly(occurrence);
        log.info(
                "transaction linked to a bill occurrence householdId={} billId={} dueDate={}"
                        + " status={} byUserId={}",
                household.id(),
                billId,
                dueDate,
                saved.status(),
                actorId);
        return new LinkedOccurrence(saved.id(), filled);
    }

    /**
     * What {@link #attachTransaction} linked: the occurrence's row id, and whether it was already
     * paid (so it was filled in, not newly paid).
     */
    public record LinkedOccurrence(UUID occurrenceId, boolean filled) {}

    /**
     * What {@link #autoAttached} did, read under the bill's lock: {@code paidBefore} is the amount
     * a "Paid, no transaction" occurrence was paid at when the row filled it, or null when it
     * marked a due one. The undo of a statement name's mark puts back exactly this (ADR-0083).
     */
    public record AutoAttached(BigDecimal paidBefore) {

        public boolean filled() {
            return paidBefore != null;
        }
    }

    /**
     * A charge rule (#112) or a statement name (ADR-0083) settles a bill with a row just written:
     * marks the occurrence paid with {@code AUTO_MATCHED}, in a transaction of its own, after the
     * row was written and committed.
     *
     * <p><b>Never overwrites and never throws for "not applicable".</b> An occurrence that is
     * {@code PAID} with no transaction is filled in (#115: the link and the charge's amount, the
     * status and its source untouched). One that is skipped, already linked, or paid by a card
     * payment, a retired bill, a date the schedule does not project, a bill at its occurrences cap,
     * or a charge dated in the future is answered empty and nothing is written — the caller
     * (PlanLinkAutoAttach) also isolates each row, so even an unexpected failure only loses that
     * row's match. The bill is locked first, so two charges racing for one occurrence queue and the
     * second sees it paid.
     *
     * <p>Called only through {@code AutomaticBillPayment}, which pays down the debt behind the bill
     * when it can be sure (#176). What it did is decided under the bill's lock.
     *
     * @param actual what was charged, positive, in the household's currency
     * @return what it did, or empty when nothing applied and nothing was written
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<AutoAttached> autoAttached(
            UUID actorId,
            UUID billId,
            LocalDate dueDate,
            Money actual,
            LocalDate paidOn,
            UUID transactionId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        Currency currency = household.baseCurrency();
        if (!actual.currency().equals(currency)
                || !actual.isPositive()
                || paidOn.isAfter(HouseholdDay.latestToday(clock.instant()))) {
            return Optional.empty();
        }
        Bill bill = bills.findByIdAndHouseholdIdForUpdate(billId, household.id()).orElse(null);
        if (bill == null || !bill.isActive()) {
            return Optional.empty();
        }
        BillOccurrence occurrence =
                occurrences.findOne(household.id(), billId, dueDate).orElse(null);
        if (occurrence == null
                && (!projects(bill, dueDate)
                        || occurrences.countForBill(household.id(), billId)
                                >= MAXIMUM_OCCURRENCES_PER_BILL)) {
            return Optional.empty();
        }
        if (occurrence == null) {
            occurrence = occurrenceToRecord(household, bill, dueDate);
        }
        if (occurrence.transactionId().isPresent()) {
            return Optional.empty();
        }
        BigDecimal paidBefore = null;
        if (occurrence.isPaidWithoutTransaction()) {
            paidBefore = occurrence.actualAmount().orElse(occurrence.expectedAmount());
            // Paid before anything recorded it (#115): the link is filled in and the person's own
            // "paid" stands, so it is not re-labelled as inferred, and deleting the transaction
            // later leaves it paid as it was.
            occurrence.fillTransaction(actual, transactionId, currency);
        } else if (occurrence.status() == OccurrenceStatus.DUE) {
            occurrence.markPaid(
                    actual, paidOn, transactionId, false, StatusSource.AUTO_MATCHED, currency);
        } else {
            return Optional.empty();
        }
        saveOccurrenceDistinctly(occurrence);
        log.info(
                "bill occurrence attached by a charge rule householdId={} billId={} dueDate={}"
                        + " byUserId={}",
                household.id(),
                billId,
                dueDate,
                actorId);
        return Optional.of(new AutoAttached(paidBefore));
    }

    /**
     * A payment logged on the debt this bill pays, with the row it recorded, also answers the
     * bill's date in its month (#176, G8): otherwise the bill stays due, and marking it paid would
     * take the money out of the account a second time.
     *
     * <p>The occurrence is marked {@code PAID} with that row, linked and not owned: the debt
     * payment owns the row, and deleting the payment returns the bill to due ({@link
     * #releaseTransaction}). Only a date still due with nothing attached is touched. With {@code
     * chosen} null, the one such date in the month is taken; when the month has two (a weekly or
     * fortnightly bill), nothing is marked and the caller says which dates are open.
     *
     * <p>The caller holds the debt's lock; the bill is locked here (debts, then bills).
     *
     * <p>A date a payment already answers is not open (#176 review, L3): after its bill was
     * un-paid, the person's payment still names it, and answering it twice would break the one
     * payment per occurrence rule.
     *
     * @param chosen the date the person said the payment answers, or null. A date in another month
     *     than {@code month} (the bank's row moved the payment there after the person chose) is
     *     ignored, and the month's own rule applies
     * @param answered whether a payment already answers an occurrence, by its id
     * @return the occurrence's id when one was marked, and the dates still open otherwise
     * @throws InvalidRequestException {@code validation-failed} naming {@code billDueDate} when
     *     {@code chosen} is in the month but not a date still due
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public PaidByItsDebt markPaidByItsDebtsPayment(
            UUID actorId,
            UUID billId,
            YearMonth month,
            LocalDate chosen,
            Money actual,
            LocalDate paidOn,
            UUID transactionId,
            Predicate<UUID> answered) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Bill bill = bills.findByIdAndHouseholdIdForUpdate(billId, household.id()).orElse(null);
        if (bill == null
                || !bill.isActive()
                || !actual.currency().equals(household.baseCurrency())) {
            return PaidByItsDebt.NOTHING;
        }
        List<LocalDate> open = stillDueIn(household.id(), bill, month, answered);
        LocalDate date;
        if (chosen != null && YearMonth.from(chosen).equals(month)) {
            if (!open.contains(chosen)) {
                throw new InvalidRequestException(
                        ErrorCode.VALIDATION_FAILED,
                        "that bill date is not due in the payment's month",
                        Map.of("field", "billDueDate", "reason", "not-due"));
            }
            date = chosen;
        } else if (open.size() == 1) {
            date = open.getFirst();
        } else {
            return new PaidByItsDebt(null, List.copyOf(open));
        }
        if (occurrences.findOne(household.id(), billId, date).isEmpty()
                && occurrences.countForBill(household.id(), billId)
                        >= MAXIMUM_OCCURRENCES_PER_BILL) {
            return PaidByItsDebt.NOTHING;
        }
        BillOccurrence occurrence = occurrenceToRecord(household, bill, date);
        occurrence.markPaid(
                actual,
                paidOn,
                transactionId,
                false,
                StatusSource.MANUAL,
                household.baseCurrency());
        BillOccurrence saved = saveOccurrenceDistinctly(occurrence);
        log.info(
                "bill occurrence paid by its debt's payment householdId={} billId={} dueDate={}"
                        + " byUserId={}",
                household.id(),
                billId,
                date,
                actorId);
        return new PaidByItsDebt(saved.id(), List.of());
    }

    /**
     * The bill's dates in {@code month} still due with nothing attached: what a payment logged on
     * its debt that month would answer ({@link #markPaidByItsDebtsPayment}). Any member.
     */
    @Transactional(readOnly = true)
    public List<LocalDate> datesStillDue(
            UUID actorId, UUID billId, YearMonth month, Predicate<UUID> answered) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        return bills.findByIdAndHouseholdId(billId, householdId)
                .filter(Bill::isActive)
                .map(bill -> stillDueIn(householdId, bill, month, answered))
                .orElse(List.of());
    }

    private List<LocalDate> stillDueIn(
            UUID householdId, Bill bill, YearMonth month, Predicate<UUID> answered) {
        List<LocalDate> open = new ArrayList<>();
        for (LocalDate date : bill.datesIn(month)) {
            BillOccurrence row = occurrences.findOne(householdId, bill.id(), date).orElse(null);
            if (row == null
                    ? projects(bill, date)
                    : row.status() == OccurrenceStatus.DUE
                            && row.transactionId().isEmpty()
                            && !answered.test(row.id())) {
                open.add(date);
            }
        }
        return List.copyOf(open);
    }

    /**
     * What {@link #markPaidByItsDebtsPayment} did: the occurrence it marked, or none, with the
     * dates still open for a person to choose from when the month has more than one.
     */
    public record PaidByItsDebt(UUID marked, List<LocalDate> open) {

        static final PaidByItsDebt NOTHING = new PaidByItsDebt(null, List.of());

        public Optional<UUID> occurrenceId() {
            return Optional.ofNullable(marked);
        }
    }

    /**
     * The bill date a row pays follows the row when it is edited in Transactions (#176, G5): the
     * paid amount is the row's new one, so Bills and the month's figures say what really left the
     * account. After the debt payment's own follower, so the debt is locked before the bill.
     *
     * @throws InvalidRequestException {@code validation-failed}, reason {@code plan-row-direction},
     *     for a payment that would become money in
     */
    @EventListener
    @Order(20)
    @Transactional(propagation = Propagation.MANDATORY)
    public void on(LedgerRowChange.Amended amended) {
        Transaction row = amended.row();
        UUID householdId = amended.householdId();
        BillOccurrence paid = occurrences.findByTransaction(householdId, row.id()).orElse(null);
        if (paid == null
                || (row.amount().compareTo(amended.previousAmount()) == 0
                        && row.date().equals(amended.previousDate()))) {
            return;
        }
        if (row.amount().signum() >= 0) {
            throw LedgerRowChange.directionKept();
        }
        if (!row.date().equals(amended.previousDate())) {
            LedgerRowChange.requireNotInTheFuture(row.date(), clock.instant());
        }
        // A bill is paid in the household's currency, so the row that pays one is in it too.
        Currency currency =
                accounts.findByIdAndHouseholdId(row.accountId(), householdId)
                        .orElseThrow(() -> new NotFoundException("no such account"))
                        .currency();
        followRow(
                householdId,
                row.id(),
                Money.of(row.amount().negate(), currency),
                amended.previousDate(),
                row.date());
    }

    /**
     * The bill date a row pays takes the row's new amount and date (#176): for an edit in
     * Transactions, and for the row a debt payment recorded when the payment is corrected on the
     * debt. The caller holds the debt's lock, if any; the bill is locked here (debts, then bills).
     *
     * @param paid what the row now pays, positive, in the household's currency
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void followRow(
            UUID householdId,
            UUID transactionId,
            Money paid,
            LocalDate previousDate,
            LocalDate date) {
        BillOccurrence found =
                occurrences.findByTransaction(householdId, transactionId).orElse(null);
        if (found == null) {
            return;
        }
        bills.findByIdAndHouseholdIdForUpdate(found.billId(), householdId);
        BillOccurrence occurrence =
                occurrences.findByTransaction(householdId, transactionId).orElseThrow();
        if (occurrence.fundMoveTransactionId().isPresent()
                && occurrence
                        .actualAmount()
                        .map(was -> was.compareTo(paid.amount()) != 0)
                        .orElse(true)) {
            // While a move back exists the payment's amount is frozen (D13).
            throw new ConflictException(
                    ErrorCode.BILL_FUND_MOVED, "undo the move from savings first");
        }
        occurrence.followRow(paid, previousDate, date, paid.currency());
        occurrences.saveAndFlush(occurrence);
        log.info(
                "bill occurrence followed its row householdId={} billId={} dueDate={}",
                householdId,
                occurrence.billId(),
                occurrence.dueDate());
    }

    /** An occurrence returned to unpaid by detaching its transaction. */
    public record Released(UUID billId, LocalDate dueDate) {}

    /**
     * Detach: returns the occurrence this transaction pays to {@code DUE} (clearing the paid amount
     * and date) and leaves the transaction exactly where it is.
     *
     * <p>Only for a transaction the occurrence was <em>linked</em> to (a check-in's attach, a rule,
     * or this feature's attach). One a "Paid from" payment recorded is that payment's, and undoing
     * it deletes it, so it is refused: un-pay the occurrence instead.
     *
     * @return what was released, or empty when no occurrence of this household pays it
     * @throws ConflictException {@code transaction-recorded-by-bill}
     */
    @Transactional
    public Optional<Released> releaseTransaction(UUID actorId, UUID transactionId) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        BillOccurrence occurrence =
                occurrences.findByTransaction(householdId, transactionId).orElse(null);
        if (occurrence == null) {
            return Optional.empty();
        }
        // A move back from savings goes with the payment: its accounts first (L2).
        saveUps.getObject().lockMoveAccounts(householdId, occurrence);
        // Locked as every writer of this bill's occurrences does, then read again under the lock.
        bills.findByIdAndHouseholdIdForUpdate(occurrence.billId(), householdId);
        BillOccurrence row = occurrences.findByTransaction(householdId, transactionId).orElse(null);
        if (row == null) {
            return Optional.empty();
        }
        if (ownsTransaction(householdId, row)) {
            throw new ConflictException(
                    ErrorCode.TRANSACTION_RECORDED_BY_BILL,
                    "a bill payment recorded this transaction; un-pay the bill instead");
        }
        // Detaching a saving-up bill's payment un-pays it: its move back goes with it (N1).
        saveUps.getObject().undoMove(actorId, householdId, row);
        row.markDue();
        occurrences.saveAndFlush(row);
        log.info(
                "bill occurrence released from its transaction householdId={} billId={}"
                        + " dueDate={} byUserId={}",
                householdId,
                row.billId(),
                row.dueDate(),
                actorId);
        return Optional.of(new Released(row.billId(), row.dueDate()));
    }

    /**
     * Undo of a statement name's mark that filled a "Paid, no transaction" occurrence (ADR-0083):
     * the row is unlinked and the occurrence is paid, with no transaction, at the amount it had.
     * The caller holds the transaction's lock; the bill is locked here, as every writer of its
     * occurrences does.
     *
     * @return what was put back, or empty when no occurrence of this household is linked to it
     * @throws ConflictException {@code transaction-recorded-by-bill} for a row the bill recorded
     */
    @Transactional
    public Optional<Released> unfillTransaction(
            UUID actorId,
            UUID transactionId,
            UUID expectedBillId,
            LocalDate expectedDueDate,
            BigDecimal paidBefore) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        BillOccurrence occurrence =
                occurrences.findByTransaction(householdId, transactionId).orElse(null);
        if (occurrence == null) {
            return Optional.empty();
        }
        bills.findByIdAndHouseholdIdForUpdate(occurrence.billId(), householdId);
        BillOccurrence row = occurrences.findByTransaction(householdId, transactionId).orElse(null);
        if (row == null) {
            return Optional.empty();
        }
        if (!row.billId().equals(expectedBillId) || !row.dueDate().equals(expectedDueDate)) {
            // Linked somewhere else since: not the fill being undone.
            throw new ConflictException(
                    ErrorCode.CONFLICT, "this transaction pays another bill date now");
        }
        if (ownsTransaction(householdId, row)) {
            throw new ConflictException(
                    ErrorCode.TRANSACTION_RECORDED_BY_BILL,
                    "a bill payment recorded this transaction; un-pay the bill instead");
        }
        row.unfill(paidBefore);
        occurrences.saveAndFlush(row);
        log.info(
                "bill occurrence unfilled householdId={} billId={} dueDate={} byUserId={}",
                householdId,
                row.billId(),
                row.dueDate(),
                actorId);
        return Optional.of(new Released(row.billId(), row.dueDate()));
    }

    /** A bill a card payment marked paid. */
    public record AutoPaid(UUID billId, String name) {

        @Override
        public String toString() {
            return "AutoPaid[billId=" + billId + "]";
        }
    }

    /**
     * A card payment paid the debt this bill pays: marks the bill's occurrence in the payment's
     * month paid, as an auto match (ADR-0058), in the payment's own database transaction.
     *
     * <p>Only an occurrence that is not already paid or skipped is touched, so a hand-set status is
     * never overwritten, and the earliest such occurrence in the month is the one (a weekly bill
     * has several). Nothing is recorded where nothing applies: the bill is retired, in another
     * currency from the household's, has no occurrence left in the month, or is at its occurrences
     * cap, or the payment is dated in the future. Refusals are answered with an empty result rather
     * than thrown, because an exception crossing this proxy would mark the card payment's
     * transaction rollback-only; a database failure is still not caught.
     *
     * <p>Locks the bill's row {@code FOR UPDATE} before reading its occurrences, after the card and
     * the debts (cards, debts, bills), so a status somebody sets by hand at the same moment either
     * is seen here or waits for this.
     *
     * <p>Marks the status only: writes no transaction and no debt payment (a card payment already
     * did both).
     *
     * @param actual what the card payment paid, in the card's currency
     * @return the bill, or empty when nothing was marked
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<AutoPaid> markPaidByCardPayment(
            UUID actorId, UUID billId, Money actual, LocalDate paidOn, UUID transferGroupId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        Currency currency = household.baseCurrency();
        if (paidOn.isAfter(HouseholdDay.latestToday(clock.instant()))) {
            // A payment dated ahead has not happened, as the debt's payment is not logged for one.
            return Optional.empty();
        }
        // After the debts and before the occurrences are read: a hand-mark racing this queues.
        Bill bill = bills.findByIdAndHouseholdIdForUpdate(billId, household.id()).orElse(null);
        if (bill == null || !bill.isActive() || !actual.currency().equals(currency)) {
            return Optional.empty();
        }
        YearMonth month = YearMonth.from(paidOn);
        List<BillOccurrence> recorded =
                occurrences.findForBillInPeriod(household.id(), billId, month.atDay(1));
        ProjectedOccurrence open = earliestOpen(bill, month, recorded);
        if (open == null) {
            return Optional.empty();
        }
        BillOccurrence row = open.recorded();
        if (row == null
                && occurrences.countForBill(household.id(), billId)
                        >= MAXIMUM_OCCURRENCES_PER_BILL) {
            return Optional.empty();
        }
        BillOccurrence occurrence =
                row != null ? row : occurrenceToRecord(household, bill, open.dueDate());
        occurrence.paidByCardPayment(actual, paidOn, transferGroupId, currency);
        saveOccurrenceDistinctly(occurrence);
        log.info(
                "bill occurrence marked paid by a card payment householdId={} billId={}"
                        + " dueDate={} transferGroupId={} byUserId={}",
                household.id(),
                billId,
                occurrence.dueDate(),
                transferGroupId,
                actorId);
        return Optional.of(new AutoPaid(bill.id(), bill.name()));
    }

    /** The earliest occurrence in the month that is neither paid nor skipped, or null. */
    private static ProjectedOccurrence earliestOpen(
            Bill bill, YearMonth month, List<BillOccurrence> recorded) {
        for (ProjectedOccurrence candidate :
                BillPlan.occurrencesOf(BillRow.of(bill), month, recorded)) {
            BillOccurrence row = candidate.recorded();
            if (row == null || row.status() == OccurrenceStatus.DUE) {
                return candidate;
            }
        }
        return null;
    }

    /** A bill returned to unpaid by an undo, and the month of the occurrence. */
    public record Reverted(UUID billId, YearMonth month) {}

    /**
     * Undo: returns the occurrence a card payment marked paid to unpaid, <b>only while it is still
     * that auto match</b>. A status somebody set by hand has no card payment on it and is left
     * alone. Idempotent. Locks the bill first.
     *
     * @return what was returned to unpaid, for a caller that looks for another payment to match
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Reverted> undoCardPayment(UUID actorId, UUID transferGroupId) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        BillOccurrence row =
                occurrences.findByCardPayment(householdId, transferGroupId).orElse(null);
        if (row == null) {
            return Optional.empty();
        }
        bills.findByIdAndHouseholdIdForUpdate(row.billId(), householdId);
        if (row.status() != OccurrenceStatus.PAID
                || row.statusSource() != StatusSource.AUTO_MATCHED) {
            return Optional.empty();
        }
        row.markDue();
        occurrences.saveAndFlush(row);
        log.info(
                "bill occurrence returned to unpaid with its card payment householdId={}"
                        + " billId={} dueDate={} transferGroupId={} byUserId={}",
                householdId,
                row.billId(),
                row.dueDate(),
                transferGroupId,
                actorId);
        return Optional.of(new Reverted(row.billId(), row.period()));
    }

    /**
     * The row to record against: the existing one, or a new one where the schedule projects the
     * date. Shared by both writers so the gates cannot drift apart.
     */
    private BillOccurrence occurrenceToRecord(Household household, Bill bill, LocalDate dueDate) {
        Currency currency = household.baseCurrency();
        UUID billId = bill.id();
        BillOccurrence occurrence =
                occurrences.findOne(household.id(), billId, dueDate).orElse(null);

        if (occurrence == null) {
            if (!bill.isActive()) {
                throw new ConflictException(
                        ErrorCode.BILL_INACTIVE,
                        "this bill is retired; restore it to record against it");
            }
            if (!projects(bill, dueDate)) {
                throw new NotFoundException("this bill has no occurrence on that date");
            }
            if (occurrences.countForBill(household.id(), billId) >= MAXIMUM_OCCURRENCES_PER_BILL) {
                throw new ConflictException(
                        ErrorCode.CONFLICT,
                        "this bill already has the most recorded occurrences we allow");
            }
            occurrence =
                    BillOccurrence.recordedFor(
                            bill,
                            YearMonth.from(dueDate),
                            dueDate,
                            Money.of(
                                    termHistory
                                            .timeline(household.id(), List.of(billId))
                                            .inForce(billId, dueDate)
                                            .expectedAmount(),
                                    currency));
        }
        return occurrence;
    }

    /**
     * Forgets what was recorded, so the date reads as its projection again.
     *
     * <p>Not the same as marking it {@code DUE}: that is an assertion, and this is the absence of
     * one. A household that ticked the wrong bill off wants the record gone, not replaced with a
     * different record.
     */
    @Transactional
    public void forget(UUID actorId, UUID billId, LocalDate dueDate) {
        forget(actorId, billId, dueDate, null);
    }

    /** {@link #forget(UUID, UUID, LocalDate)} with a {@link BeforeTheBill} step (#127). */
    @Transactional
    public void forget(UUID actorId, UUID billId, LocalDate dueDate, BeforeTheBill beforeTheBill) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        CalendarRange.within(dueDate, "dueDate");
        UUID householdId = membership.household().id();
        UUID readTransactionId = lockBeforeTheBill(householdId, billId, dueDate, null);
        runBeforeTheBill(householdId, billId, dueDate, beforeTheBill);
        requireLocked(billId, householdId);
        requireUnchanged(householdId, billId, dueDate, readTransactionId);

        BillOccurrence occurrence =
                occurrences
                        .findOne(householdId, billId, dueDate)
                        .orElseThrow(
                                () -> new NotFoundException("nothing is recorded for that date"));
        saveUps.getObject().undoMove(actorId, householdId, occurrence);
        undoRecordedPayment(householdId, occurrence);
        occurrences.delete(occurrence);
        log.info(
                "bill occurrence forgotten householdId={} billId={} dueDate={} byUserId={}",
                householdId,
                billId,
                dueDate,
                actorId);
    }

    // ------------------------------------------------------------------------------- internals

    /** Whether the schedule puts an occurrence on this date — the only gate on creating a row. */
    private static boolean projects(Bill bill, LocalDate dueDate) {
        // IRREGULAR projects nothing by definition, and ADR-0032 is explicit that recording
        // against a period is what creates its occurrence. Anything else would make the schedule
        // unusable rather than merely unpredictable. Not before its start date or after its end
        // date, though.
        if (bill.recurrence().kind() == ScheduleKind.IRREGULAR) {
            return !beforeStart(bill, dueDate) && !afterEnd(bill, dueDate);
        }
        return bill.datesIn(YearMonth.from(dueDate)).contains(dueDate);
    }

    private static boolean beforeStart(Bill bill, LocalDate date) {
        return bill.startDate().map(date::isBefore).orElse(false);
    }

    private static boolean afterEnd(Bill bill, LocalDate date) {
        return bill.endDate().map(date::isAfter).orElse(false);
    }

    /**
     * @param period the month to project, or <b>null</b> for a bill on its own, with no occurrences
     *     at all. A write returns the second kind: which month the client is looking at is the
     *     client's question, and answering it from the server's clock would make a created bill
     *     carry a different month from the list it is about to appear in
     */
    private List<BillView> views(Household household, List<Bill> found, YearMonth period) {
        if (found.isEmpty()) {
            return List.of();
        }
        BillInputs inputs = loadInputs(household, found, period);
        return BillPlan.views(inputs, inputs.bills());
    }

    /** The load half of the bills read: repositories in, one immutable record out. */
    private BillInputs loadInputs(Household household, List<Bill> found, YearMonth period) {
        Currency currency = household.baseCurrency();
        Map<UUID, List<BillOccurrence>> recordedByBill = new HashMap<>();
        List<BillOccurrence> rows =
                period == null || found.isEmpty()
                        ? List.of()
                        : occurrences.findForPeriod(household.id(), period.atDay(1));
        for (BillOccurrence row : rows) {
            recordedByBill.computeIfAbsent(row.billId(), id -> new ArrayList<>()).add(row);
        }
        Map<UUID, TransactionAccount> paidFrom =
                found.isEmpty() ? Map.of() : paidFrom(household.id(), rows);

        List<BillRow> billRows = new ArrayList<>(found.size());
        List<UUID> ids = new ArrayList<>(found.size());
        for (Bill bill : found) {
            billRows.add(BillRow.of(bill));
            ids.add(bill.id());
        }
        // Every bill's terms in one query: each occurrence reads the row in force on its due date.
        BillTermRow.History terms =
                found.isEmpty()
                        ? new BillTermRow.History(List.of())
                        : BillTermRow.History.of(termHistory.timeline(household.id()), ids);
        Map<UUID, BillInputs.CategoryRef> categoriesById = new HashMap<>();
        Map<UUID, BillView.PaidFrom> payingAccounts = new HashMap<>();
        Map<UUID, BillView.LinkedDebt> linkedDebts = new HashMap<>();
        if (!found.isEmpty()) {
            for (Map.Entry<UUID, Category> entry :
                    categoriesFor(household.id(), found).entrySet()) {
                Category category = entry.getValue();
                categoriesById.put(
                        entry.getKey(),
                        new BillInputs.CategoryRef(
                                category.id(), category.name(), category.parentId().orElse(null)));
            }
            for (Map.Entry<UUID, Account> entry :
                    payingAccounts(household.id(), found).entrySet()) {
                Account account = entry.getValue();
                payingAccounts.put(
                        entry.getKey(),
                        new BillView.PaidFrom(
                                account.id(),
                                account.name(),
                                account.isArchived(),
                                account.isCard()));
            }
            Map<UUID, Bill> billsById = new HashMap<>();
            found.forEach(bill -> billsById.put(bill.id(), bill));
            List<Debt> linked =
                    debts.findAllForHousehold(household.id(), true).stream()
                            .filter(debt -> debt.billId().isPresent())
                            .toList();
            DebtBox.Rule box = debtBox.forDebts(household.id(), linked, currency);
            for (Debt debt : linked) {
                linkedDebts.put(
                        debt.billId().orElseThrow(),
                        new BillView.LinkedDebt(
                                debt.id(),
                                debt.name(),
                                debt.payUrl().orElse(null),
                                claimedIn(
                                        household.id(),
                                        debt,
                                        billsById.get(debt.billId().orElseThrow()),
                                        period),
                                box.applies(debt)));
            }
        }
        // Saving-up bills (ADR-0093): the fund counting in the period, and its savings account.
        Map<UUID, SaveUpPlan.Fund> funds =
                found.isEmpty()
                        ? Map.of()
                        : saveUpFunds.activeIn(
                                household.id(),
                                ids,
                                period == null ? YearMonth.from(today()) : period,
                                currency);
        for (SaveUpPlan.Fund fund : funds.values()) {
            if (!payingAccounts.containsKey(fund.accountId())) {
                accounts.findByIdAndHouseholdId(fund.accountId(), household.id())
                        .ifPresent(
                                account ->
                                        payingAccounts.put(
                                                account.id(),
                                                new BillView.PaidFrom(
                                                        account.id(),
                                                        account.name(),
                                                        account.isArchived(),
                                                        account.isCard())));
            }
        }
        return new BillInputs(
                currency,
                today(),
                period,
                List.copyOf(billRows),
                recordedByBill,
                paidFrom,
                terms,
                categoriesById,
                payingAccounts,
                linkedDebts,
                funds);
    }

    /**
     * A payment logged by hand that claims one of the bill's dates in the listed month (#113; keyed
     * on the date it pays, BillClaims, not the month it is dated in): it may be the one "Mark paid"
     * would record, so clients ask unticked.
     */
    private BillView.LoggedPayment claimedIn(
            UUID householdId, Debt debt, Bill bill, YearMonth period) {
        if (period == null || bill == null) {
            return null;
        }
        for (LocalDate date : bill.datesIn(period)) {
            DebtPayment payment = claims.loggedFor(householdId, debt, date).orElse(null);
            if (payment != null) {
                return new BillView.LoggedPayment(
                        Money.of(payment.amount(), debt.currency()), payment.paidDate());
            }
        }
        return null;
    }

    private Map<UUID, Category> categoriesFor(UUID householdId, List<Bill> found) {
        Set<UUID> categoryIds = new HashSet<>();
        for (Bill bill : found) {
            bill.categoryId().ifPresent(categoryIds::add);
        }
        Map<UUID, Category> byId = new HashMap<>();
        if (categoryIds.isEmpty()) {
            return byId;
        }
        for (Category category : categories.findAllByHouseholdIdAndIdIn(householdId, categoryIds)) {
            byId.put(category.id(), category);
        }
        Set<UUID> parentIds = new HashSet<>();
        for (Category category : byId.values()) {
            category.parentId().filter(id -> !byId.containsKey(id)).ifPresent(parentIds::add);
        }
        if (!parentIds.isEmpty()) {
            for (Category parent : categories.findAllByHouseholdIdAndIdIn(householdId, parentIds)) {
                byId.put(parent.id(), parent);
            }
        }
        return byId;
    }

    private Bill requireLocked(UUID billId, UUID householdId) {
        return bills.findByIdAndHouseholdIdForUpdate(billId, householdId)
                .orElseThrow(() -> new NotFoundException("no such bill"));
    }

    private Bill require(UUID billId, UUID householdId) {
        return bills.findByIdAndHouseholdId(billId, householdId)
                .orElseThrow(() -> new NotFoundException("no such bill"));
    }

    /**
     * An account a bill may name as Paid from: this household's ({@code 404} otherwise), open, and
     * in the bill's currency, the rules "Paid from" on a payment already applies.
     */
    private UUID requirePayingAccount(UUID accountId, Household household) {
        Account account =
                accounts.findByIdAndHouseholdId(accountId, household.id())
                        .orElseThrow(() -> new NotFoundException("no such account"));
        if (account.isArchived()) {
            throw new ConflictException(
                    ErrorCode.ACCOUNT_ARCHIVED,
                    "the account is archived; un-archive it or choose another");
        }
        if (!account.currency().equals(household.baseCurrency())) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "this account is in a different currency",
                    Map.of("field", "paidFromAccountId", "reason", "currency-mismatch"));
        }
        return account.id();
    }

    private Map<UUID, Account> payingAccounts(UUID householdId, List<Bill> found) {
        Set<UUID> ids = new HashSet<>();
        for (Bill bill : found) {
            bill.paidFromAccountId().ifPresent(ids::add);
        }
        Map<UUID, Account> byId = new HashMap<>();
        if (!ids.isEmpty()) {
            for (Account account : accounts.findAllByHouseholdIdAndIdIn(householdId, ids)) {
                byId.put(account.id(), account);
            }
        }
        return byId;
    }

    private Category requireCategory(UUID categoryId, UUID householdId) {
        return categories
                .findByIdAndHouseholdId(categoryId, householdId)
                .orElseThrow(() -> new NotFoundException("no such category"));
    }

    private UUID requireCategoryOrNull(UUID categoryId, UUID householdId) {
        return categoryId == null ? null : requireCategory(categoryId, householdId).id();
    }

    /** See {@code AccountService.requireCurrentVersion} — the clear message, not the control. */
    private static void requireCurrentVersion(long actual, long expected, String what) {
        if (actual != expected) {
            throw new ConflictException(
                    ErrorCode.STALE_VERSION, "the " + what + " changed since it was read");
        }
    }

    private Bill saveDistinctly(Bill bill) {
        try {
            return bills.saveAndFlush(bill);
        } catch (DataIntegrityViolationException violation) {
            if (mentions(violation, "ux_bills_household_name")) {
                throw new ConflictException(
                        ErrorCode.BILL_NAME_TAKEN, "a bill with this name already exists");
            }
            throw violation;
        }
    }

    /**
     * Saves an occurrence, turning the identity index's violation into a {@code 409}.
     *
     * <p>The look-up above is the good path; this is the control. Two members tapping "paid" on the
     * same occurrence at the same moment both find no row, and one of them still has to be told —
     * and the thing to tell them is that it is already recorded, not that something broke.
     */
    private BillOccurrence saveOccurrenceDistinctly(BillOccurrence occurrence) {
        storeFundCovered(occurrence);
        try {
            return occurrences.saveAndFlush(occurrence);
        } catch (DataIntegrityViolationException violation) {
            if (mentions(violation, "ux_bill_occurrences_bill_due_date")) {
                throw new ConflictException(
                        ErrorCode.CONFLICT, "this occurrence was recorded a moment ago");
            }
            if (mentions(violation, "ux_bill_occurrences_transaction_id")) {
                // Only the check-in's attach sets a transaction (slice 14). One charge settles at
                // most one occurrence, and a second attach is told so rather than given a 500.
                throw new ConflictException(
                        ErrorCode.CONFLICT, "this charge already settles another occurrence");
            }
            throw violation;
        }
    }

    /**
     * Every way a bill date is paid saves here: a saving-up bill's payment stores what its fund
     * covered now (ADR-0093, D7, N1). Not paid, or not saving up in its month: nothing.
     */
    private void storeFundCovered(BillOccurrence occurrence) {
        if (occurrence.status() != OccurrenceStatus.PAID) {
            return;
        }
        bills.findByIdAndHouseholdId(occurrence.billId(), occurrence.householdId())
                .ifPresent(bill -> saveUpFunds.storeCovered(bill, occurrence, null));
    }

    /** See {@code EnvelopeService.mentions} — matched on our own constraint name, not on text. */
    private static boolean mentions(DataIntegrityViolationException violation, String constraint) {
        for (Throwable cause = violation; cause != null; cause = cause.getCause()) {
            String message = cause.getMessage();
            if (message != null && message.contains(constraint)) {
                return true;
            }
        }
        return false;
    }

    private static LocalDate startDate(LocalDate date) {
        return date == null ? null : CalendarRange.within(date, "startDate");
    }

    /**
     * Ends the bill on {@code date} (#85), after its start date has been set: an end before the
     * start is a {@code 400} naming {@code endDate}, never the database's {@code CHECK}.
     *
     * @param date null for none
     * @param field what the refusal names: the end date, or the start date that moved past it
     */
    private static void endOn(Bill bill, LocalDate date, String field) {
        LocalDate end = date == null ? null : CalendarRange.within(date, "endDate");
        LocalDate start = bill.startDate().orElse(null);
        if (end != null && start != null && end.isBefore(start)) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "a bill cannot end before it starts",
                    Map.of("field", field));
        }
        bill.endOn(end);
    }

    private static Money amount(String text, Currency currency) {
        return AmountText.parse(text, currency, AmountText.Sign.NOT_NEGATIVE, "amount");
    }

    /**
     * A tolerance belongs to a bill that varies, and a varying bill needs one to mean anything.
     *
     * <p>{@code Bill.variesBy} enforces the same rule — this is where the message that names the
     * field comes from, and the entity is the control.
     */
    private static BigDecimal tolerance(boolean varies, String text, Currency currency) {
        if (!varies) {
            if (text != null) {
                throw new InvalidRequestException(
                        ErrorCode.VALIDATION_FAILED,
                        "a bill with a fixed amount has no tolerance",
                        Map.of("field", "tolerance"));
            }
            return null;
        }
        if (text == null) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "a bill whose amount varies needs a tolerance",
                    Map.of("field", "tolerance"));
        }
        // Parsed through the same path as any other amount: a tolerance is money.
        return AmountText.parse(text, currency, AmountText.Sign.NOT_NEGATIVE, "tolerance").amount();
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }
}
