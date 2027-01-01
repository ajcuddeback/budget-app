package com.budgetowl.income.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bankmatch.service.BankRows;
import com.budgetowl.common.AmountText;
import com.budgetowl.common.CalendarRange;
import com.budgetowl.common.Change;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.ForbiddenException;
import com.budgetowl.common.HouseholdDay;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.schedule.Recurrence;
import com.budgetowl.common.schedule.ScheduleKind;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.income.domain.IncomeReceipt;
import com.budgetowl.income.domain.IncomeSource;
import com.budgetowl.income.domain.IncomeTerms;
import com.budgetowl.income.domain.PayKind;
import com.budgetowl.income.persistence.IncomeReceiptRepository;
import com.budgetowl.income.persistence.IncomeSourceRepository;
import com.budgetowl.income.persistence.IncomeTermsRepository;
import com.budgetowl.payee.service.PayeeService;
import com.budgetowl.planlink.persistence.PlanLinkRepository;
import com.budgetowl.planlink.service.PlanLinkGate;
import com.budgetowl.planlink.service.RecordedDeposits;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionAccount;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transaction.service.LedgerRowChange;
import com.budgetowl.transaction.service.PlannedDeposit;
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
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Income: money the household expects to arrive on a schedule, and what it says arrived.
 *
 * <p>Scoping and roles work as everywhere else. The rules specific to this service (ADR-0044):
 *
 * <ul>
 *   <li><b>Income projects paychecks</b>, as a bill projects occurrences (ADR-0032). Listing a
 *       period computes them and writes nothing; a row appears only when one is marked received.
 *   <li><b>A paycheck uses the terms in effect on its pay date</b>, so a raise in January leaves
 *       December alone. An hourly paycheck's plan is the low end of its hours.
 *   <li><b>A period's income is what arrived plus the plan for the rest</b> — one figure, read by
 *       the page, the summary's {@code left} and the weekly check-in alike.
 *   <li><b>{@code sourceOfTruth} is always {@code MANUAL_ESTIMATE}.</b> {@code AUTO}, derived from
 *       history, needs reporting (slice 13).
 * </ul>
 *
 * <p><b>Nothing here logs an amount.</b> An income figure is somebody's salary.
 */
@Service
public class IncomeService {

    /** The cap on a household's income sources. See {@code BillService.MAXIMUM_PER_HOUSEHOLD}. */
    public static final int MAXIMUM_PER_HOUSEHOLD = 200;

    /**
     * The cap on one source's terms. Each change from a date adds a row, so without a bound a
     * caller with write access could add rows until the disk filled. A weekly raise for twenty
     * years is still under it.
     */
    public static final int MAXIMUM_TERMS_PER_SOURCE = 1_000;

    /** The cap on one source's receipts, for the reason {@code BillService} caps occurrences. */
    public static final int MAXIMUM_RECEIPTS_PER_SOURCE = 5_000;

    private static final BigDecimal MAX_HOURS = IncomeTerms.MAX_HOURS;

    private static final Logger log = LoggerFactory.getLogger(IncomeService.class);

    private final IncomeSourceRepository sources;
    private final IncomeTermsRepository terms;
    private final IncomeReceiptRepository receipts;
    private final AccountRepository accounts;
    private final TransactionRepository deposits;
    private final TransactionService transactions;
    private final RecordedTransactionGuard recordedElsewhere;
    private final PayeeService payees;
    private final MembershipService memberships;
    private final PlanLinkRepository links;
    private final PlanLinkGate gate;
    private final Clock clock;

    private final BankRows bankRows;
    private final RecordedDeposits recordedDeposits;

    public IncomeService(
            IncomeSourceRepository sources,
            IncomeTermsRepository terms,
            IncomeReceiptRepository receipts,
            AccountRepository accounts,
            TransactionRepository deposits,
            TransactionService transactions,
            RecordedTransactionGuard recordedElsewhere,
            PayeeService payees,
            MembershipService memberships,
            PlanLinkRepository links,
            PlanLinkGate gate,
            Clock clock,
            BankRows bankRows,
            RecordedDeposits recordedDeposits) {
        this.bankRows = bankRows;
        this.recordedDeposits = recordedDeposits;
        this.sources = sources;
        this.terms = terms;
        this.receipts = receipts;
        this.accounts = accounts;
        this.deposits = deposits;
        this.transactions = transactions;
        this.recordedElsewhere = recordedElsewhere;
        this.payees = payees;
        this.memberships = memberships;
        this.links = links;
        this.gate = gate;
        this.clock = clock;
    }

    /**
     * One month's income sources, each with its paychecks, plus the total.
     *
     * <p>A retired source is listed whenever it has a paycheck in the month, asked for or not: its
     * paychecks count, and a total made of sources the list does not show would not add up.
     */
    @Transactional(readOnly = true)
    public IncomeForPeriod list(UUID actorId, YearMonth period, boolean includeInactive) {
        return IncomePlan.forPeriod(inputsFor(actorId, period), includeInactive);
    }

    /**
     * Every source of the caller's household with the month's received paychecks: the one load the
     * live list and the planner's overlay both compute from (ADR-0061).
     */
    @Transactional(readOnly = true)
    public IncomeInputs inputsFor(UUID actorId, YearMonth period) {
        Household household = memberships.requireMembership(actorId).household();
        return loadInputs(household, sources.findAllForHousehold(household.id(), true), period);
    }

    @Transactional(readOnly = true)
    public IncomeView get(UUID actorId, UUID sourceId, YearMonth period) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        Household household = membership.household();
        return views(household, List.of(require(sourceId, household.id())), period).getFirst();
    }

    /**
     * @throws ForbiddenException for a {@code VIEWER}
     * @throws ConflictException {@code income-name-taken}
     */
    @Transactional
    public IncomeView create(UUID actorId, NewIncome requested) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();

        if (sources.countByHouseholdId(household.id()) >= MAXIMUM_PER_HOUSEHOLD) {
            throw new ConflictException(
                    ErrorCode.CONFLICT,
                    "this household already has the most income sources we allow");
        }

        Currency currency = household.baseCurrency();
        ParsedTerms parsed = parse(requested.terms(), currency);
        requireFixedIfOneTime(requested.recurrence(), parsed.kind());
        IncomeSource source =
                IncomeSource.of(
                        household,
                        requested.name(),
                        parsed.paycheck(requested.recurrence(), currency),
                        requested.recurrence(),
                        currency);
        source.landsIn(requireAccountOrNull(requested.accountId(), household.id()));
        source.startsOn(CalendarRange.within(requested.startDate(), "startDate"));

        IncomeSource saved = saveDistinctly(source);
        IncomeTerms first = terms.save(parsed.from(saved, null, currency));
        log.info(
                "income source created householdId={} incomeSourceId={} byUserId={} schedule={}"
                        + " payKind={}",
                household.id(),
                saved.id(),
                actorId,
                saved.recurrence().kind(),
                first.payKind());
        return views(household, List.of(saved), null).getFirst();
    }

    /**
     * A partial update. New terms apply from {@code effectiveFrom} (today when not sent) and
     * replace any that started on or after it; retiring keeps the paychecks up to the end date.
     * "Today" is the household's ({@link HouseholdDay}).
     *
     * @throws ConflictException {@code income-pay-kind-required} for an amount with no pay kind
     *     against hourly terms, and {@code income-receipt-outside-dates} for a start or end date
     *     that would leave a received paycheck outside them
     */
    @Transactional
    public IncomeView update(UUID actorId, UUID sourceId, IncomeChanges changes) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        LocalDate day = HouseholdDay.of(changes.today(), clock.instant(), today()).markedPaidOn();
        Household household = membership.household();
        IncomeSource source = require(sourceId, household.id());
        Currency currency = household.baseCurrency();

        requireCurrentVersion(source.version(), changes.version());

        if (changes.terms() != null) {
            ParsedTerms parsed = parse(changes.terms(), currency);
            LocalDate from =
                    changes.effectiveFrom() == null
                            ? day
                            : CalendarRange.within(changes.effectiveFrom(), "effectiveFrom");
            if (changes.terms().kind() == null
                    && replacesHourly(
                            terms.findForSources(household.id(), List.of(sourceId)), from)) {
                // An app that predates hourly pay sends an amount alone, and would turn the hourly
                // terms into a fixed amount without knowing they were there.
                throw new ConflictException(
                        ErrorCode.INCOME_PAY_KIND_REQUIRED,
                        "an amount with no payKind cannot replace hourly pay; update the app");
            }
            if (terms.countForSource(household.id(), sourceId) >= MAXIMUM_TERMS_PER_SOURCE) {
                throw new ConflictException(
                        ErrorCode.CONFLICT, "this income source has changed pay too many times");
            }
            terms.deleteFrom(household.id(), sourceId, from);
            terms.save(parsed.from(source, from, currency));
        } else if (changes.effectiveFrom() != null) {
            throw refuse("send the pay terms that take effect", "effectiveFrom");
        }

        if (changes.name() != null) {
            source.rename(changes.name());
        }
        if (changes.recurrence() != null) {
            if (source.recurrence().kind() == ScheduleKind.ONE_TIME
                    && !changes.recurrence().equals(source.recurrence())
                    && receipts.countForSource(household.id(), sourceId) > 0) {
                throw new ConflictException(
                        ErrorCode.ONE_TIME_ALREADY_SETTLED,
                        "this one-time income is already received; undo it first");
            }
            source.rescheduleTo(changes.recurrence());
        }
        switch (changes.accountId()) {
            case Change.Unchanged<UUID> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<UUID> ignored -> source.landsIn(null);
            case Change.SetTo<UUID> into ->
                    source.landsIn(requireAccount(into.value(), household.id()).id());
        }
        LocalDate start =
                switch (changes.startDate()) {
                    // Every few months starts on its first payday, and neither client sends a start
                    // for it: one kept from an earlier schedule would hide paydays (#210).
                    case Change.Unchanged<LocalDate> ignored ->
                            changes.recurrence() != null
                                            && changes.recurrence().kind()
                                                    == ScheduleKind.EVERY_N_MONTHS
                                    ? null
                                    : source.startDate().orElse(null);
                    case Change.Cleared<LocalDate> ignored -> null;
                    case Change.SetTo<LocalDate> on ->
                            CalendarRange.within(on.value(), "startDate");
                };
        LocalDate movedStart =
                changes.startDate() instanceof Change.SetTo<LocalDate> ? start : null;
        // The start and end dates are checked together here, and set in an order in which the
        // entity's own check never sees one new date beside the other old one.
        if (Boolean.TRUE.equals(changes.active())) {
            if (changes.endDate() != null) {
                throw refuse("an end date belongs to retiring a source", "endDate");
            }
            requireReceiptsWithin(household.id(), sourceId, movedStart, null);
            source.activate();
            source.startsOn(start);
        } else if (Boolean.FALSE.equals(changes.active())) {
            LocalDate end =
                    changes.endDate() == null
                            ? day
                            : CalendarRange.within(changes.endDate(), "endDate");
            requireOrdered(start, end, "endDate");
            requireReceiptsWithin(household.id(), sourceId, movedStart, end);
            source.startsOn(null);
            source.retire(end);
            source.startsOn(start);
        } else {
            if (changes.endDate() != null) {
                throw refuse("send active: false with an end date", "endDate");
            }
            requireOrdered(start, source.endDate().orElse(null), "startDate");
            requireReceiptsWithin(household.id(), sourceId, movedStart, null);
            source.startsOn(start);
        }

        // The mirror an older client reads: the latest terms' plan paycheck, on today's schedule.
        List<IncomeTerms> allTerms = terms.findForSources(household.id(), List.of(sourceId));
        IncomeTerms latest = IncomeTerms.latest(allTerms);
        if (source.recurrence().kind() == ScheduleKind.ONE_TIME) {
            // The terms in force on its date: an hourly row from before it was fixed is history.
            requireFixedIfOneTime(
                    source.recurrence(),
                    IncomeTerms.inEffectOn(allTerms, source.recurrence().anchorDate()).payKind());
        }
        source.expect(latest.paycheck(source.recurrence(), currency), currency);
        if (changes.terms() != null) {
            // Only terms rows may have changed: the source's version must still move, or a writer
            // holding the old one would be let through. Here, after the last query, so it is one
            // write and one version.
            source.touch();
        }

        IncomeSource saved = saveDistinctly(source);
        log.info(
                "income source updated householdId={} incomeSourceId={} byUserId={} active={}"
                        + " termsChanged={}",
                household.id(),
                sourceId,
                actorId,
                saved.isActive(),
                changes.terms() != null);
        return views(household, List.of(saved), null).getFirst();
    }

    /**
     * Deletes a source, its terms and its receipts. Nothing in the ledger changes: a deposit a
     * receipt recorded (ADR-0045, #87) is money that really arrived, so it stays, no longer linked.
     */
    @Transactional
    public void delete(UUID actorId, UUID sourceId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        IncomeSource source = require(sourceId, householdId);

        sources.delete(source);
        log.info(
                "income source deleted householdId={} incomeSourceId={} byUserId={}",
                householdId,
                sourceId,
                actorId);
    }

    // ------------------------------------------------------------------------------- paychecks

    /**
     * Marks one paycheck received — idempotent, and it creates the row (ADR-0032's write path).
     *
     * <p>With {@code recordDeposit}, the money in is recorded in the source's own account, dated
     * the pay date, in the same save (ADR-0045, #87). The account is the source's, re-read under
     * the source's lock, never one the request named. Re-stating the receipt keeps a deposit it
     * recorded in step with the amount; {@code recordDeposit=false} removes it; absent leaves
     * things as an older client expects. A transaction linked some other way is never re-recorded
     * or deleted.
     *
     * @param payDate a date the source projects a paycheck on, or one a receipt already exists at
     * @param receivedAmount what arrived; null means the plan figure
     * @param transactionId the deposit, or null. It must be this household's and money in
     * @param recordDeposit null, true or false, as above. True with {@code transactionId} is
     *     refused: a deposit is recorded or linked, not both
     * @throws NotFoundException if the date is not a paycheck of this source
     * @throws ConflictException {@code conflict} for a deposit that already records a paycheck;
     *     {@code account-archived}; {@code income-deposit-linked}
     * @throws InvalidRequestException {@code validation-failed} naming {@code recordDeposit} with
     *     reason {@code no-account} or {@code one-or-the-other}, or {@code currency-mismatch}
     */
    @Transactional
    public PaycheckView receive(
            UUID actorId,
            UUID sourceId,
            LocalDate payDate,
            String receivedAmount,
            UUID transactionId,
            Boolean recordDeposit) {
        return receive(
                actorId, sourceId, payDate, receivedAmount, transactionId, recordDeposit, false);
    }

    /**
     * {@link #receive(UUID, UUID, LocalDate, String, UUID, Boolean)}, for a client that opted in to
     * "receiving a paycheck always records or links" (#115).
     *
     * @param requireDeposit a receipt that would end with no deposit behind it is refused: {@code
     *     422 paycheck-needs-deposit}, and nothing is written
     */
    @Transactional
    public PaycheckView receive(
            UUID actorId,
            UUID sourceId,
            LocalDate payDate,
            String receivedAmount,
            UUID transactionId,
            Boolean recordDeposit,
            boolean requireDeposit) {
        return receive(
                actorId,
                sourceId,
                payDate,
                receivedAmount,
                transactionId,
                recordDeposit,
                requireDeposit,
                null);
    }

    /**
     * {@link #receive(UUID, UUID, LocalDate, String, UUID, Boolean, boolean)}, using the bank's row
     * the token names as the deposit (rule 30): linked, not recorded, so undo leaves it.
     *
     * @throws ConflictException {@code bank-match-stale}
     */
    @Transactional
    public PaycheckView receive(
            UUID actorId,
            UUID sourceId,
            LocalDate payDate,
            String receivedAmount,
            UUID requestedTransactionId,
            Boolean recordDeposit,
            boolean requireDeposit,
            String bankMatchToken) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        CalendarRange.within(payDate, "payDate");
        Household household = membership.household();
        if (bankMatchToken != null
                && requestedTransactionId == null
                && !Boolean.TRUE.equals(recordDeposit)
                && receivedAmount != null) {
            PaycheckView repeat =
                    alreadyReceived(household, sourceId, payDate, receivedAmount, bankMatchToken);
            if (repeat != null) {
                return repeat;
            }
        }
        UUID transactionId =
                bankMatchToken == null
                        ? requestedTransactionId
                        : claimDeposit(
                                household,
                                sourceId,
                                payDate,
                                receivedAmount,
                                requestedTransactionId,
                                recordDeposit,
                                bankMatchToken);
        // The deposit it is given and the one it already has (re-stating may amend, move or remove
        // it), in id order, and both before the source, as attaching a deposit takes it. An absent
        // one is answered below.
        lockDepositsBeforeTheSource(household.id(), sourceId, payDate, transactionId);
        // Locked: two receipts of one paycheck queue, so the second finds the first's row and
        // amends its deposit instead of writing another.
        IncomeSource source = requireLocked(sourceId, household.id());
        Currency currency = household.baseCurrency();
        boolean record = Boolean.TRUE.equals(recordDeposit);
        IncomeReceipt existing = receipts.findOne(household.id(), sourceId, payDate).orElse(null);
        if (existing != null
                && existing.recordedTransaction()
                && !ownsDeposit(household.id(), existing)) {
            // Recorded by this receipt, but since paired into a transfer: it belongs to the
            // transfer as well, so no re-PUT may move, re-state, unlink or replace it. Undo is the
            // way out, and leaves the transfer's leg alone.
            throw new ConflictException(
                    ErrorCode.INCOME_DEPOSIT_LINKED,
                    "this paycheck's deposit is now half of a transfer");
        }
        if (transactionId != null && (record || ownsDepositOf(household.id(), sourceId, payDate))) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "a deposit is recorded or linked, not both",
                    Map.of("field", "recordDeposit", "reason", "one-or-the-other"));
        }

        IncomeReceipt receipt = existing;
        if (receipt == null) {
            if (!source.takesReceiptOn(payDate)) {
                throw new NotFoundException("this income source has no paycheck on that date");
            }
            if (receipts.countForSource(household.id(), sourceId) >= MAXIMUM_RECEIPTS_PER_SOURCE) {
                throw new ConflictException(
                        ErrorCode.CONFLICT,
                        "this income source already has the most receipts we allow");
            }
            receipt = IncomeReceipt.of(source, payDate);
        }

        Money planned = planned(source, payDate, currency);
        Money amount =
                receivedAmount == null
                        // One tap: "it arrived" means "the plan figure arrived".
                        ? planned
                        : AmountText.parse(
                                receivedAmount,
                                currency,
                                AmountText.Sign.NOT_NEGATIVE,
                                "receivedAmount");

        Deposit deposit =
                settleDeposit(
                        household, source, receipt, payDate, amount, transactionId, recordDeposit);
        if (requireDeposit && deposit.transactionId() == null) {
            // Rolls back whatever settleDeposit did: nothing is written for a refused receipt.
            throw new InvalidRequestException(
                    ErrorCode.PAYCHECK_NEEDS_DEPOSIT,
                    "record the deposit, or link a transaction",
                    Map.of("field", "recordDeposit"));
        }
        receipt.receive(amount, deposit.transactionId(), deposit.recorded(), currency);

        IncomeReceipt saved = saveReceiptDistinctly(receipt);
        log.info(
                "paycheck received householdId={} incomeSourceId={} payDate={} linked={}"
                        + " recorded={} byUserId={}",
                household.id(),
                sourceId,
                payDate,
                saved.transactionId().isPresent(),
                saved.recordedTransaction(),
                actorId);
        return IncomePlan.paycheck(IncomeSourceRow.of(source), payDate, planned, saved, currency);
    }

    /**
     * The paycheck as it stands when this request already succeeded: it holds the token's row, for
     * the amount sent, in the source's account. Null when it does not.
     */
    private PaycheckView alreadyReceived(
            Household household,
            UUID sourceId,
            LocalDate payDate,
            String receivedAmount,
            String bankMatchToken) {
        Transaction named = bankRows.lockNamed(household.id(), List.of(bankMatchToken)).getFirst();
        IncomeSource source = sources.findByIdAndHouseholdId(sourceId, household.id()).orElse(null);
        IncomeReceipt receipt = receipts.findOne(household.id(), sourceId, payDate).orElse(null);
        Currency currency = household.baseCurrency();
        Money amount =
                AmountText.parse(
                        receivedAmount, currency, AmountText.Sign.POSITIVE, "receivedAmount");
        if (source == null
                || receipt == null
                || receipt.recordedTransaction()
                || !receipt.transactionId().equals(Optional.of(named.id()))
                || !source.accountId().equals(Optional.of(named.accountId()))
                || receipt.receivedAmount().compareTo(amount.amount()) != 0) {
            return null;
        }
        return IncomePlan.paycheck(
                IncomeSourceRow.of(source),
                payDate,
                planned(source, payDate, currency),
                receipt,
                currency);
    }

    private UUID claimDeposit(
            Household household,
            UUID sourceId,
            LocalDate payDate,
            String receivedAmount,
            UUID transactionId,
            Boolean recordDeposit,
            String bankMatchToken) {
        if (transactionId != null || Boolean.TRUE.equals(recordDeposit) || receivedAmount == null) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "a bank row is used with its amount, instead of recording or linking",
                    Map.of("field", "bankMatchToken", "reason", "one-or-the-other"));
        }
        IncomeSource source =
                sources.findByIdAndHouseholdId(sourceId, household.id())
                        .orElseThrow(() -> new NotFoundException("no such income source"));
        UUID accountId =
                source.accountId()
                        .orElseThrow(
                                () ->
                                        new InvalidRequestException(
                                                ErrorCode.VALIDATION_FAILED,
                                                "this income source has no account",
                                                Map.of(
                                                        "field",
                                                        "bankMatchToken",
                                                        "reason",
                                                        "no-account")));
        Money amount =
                AmountText.parse(
                        receivedAmount,
                        household.baseCurrency(),
                        AmountText.Sign.POSITIVE,
                        "receivedAmount");
        return bankRows.claimOne(
                        household.id(), bankMatchToken, accountId, amount.amount(), payDate)
                .id();
    }

    /**
     * The transaction a paycheck already has is locked before the source is, as attaching and
     * detaching take it, so none of them locks the two in opposite orders (the lock order in
     * docs/features/bills-and-income.md).
     */
    private void lockDepositsBeforeTheSource(
            UUID householdId, UUID sourceId, LocalDate payDate, UUID given) {
        java.util.SortedSet<UUID> rows = new java.util.TreeSet<>();
        if (given != null) {
            rows.add(given);
        }
        receipts.findDepositId(householdId, sourceId, payDate).ifPresent(rows::add);
        for (UUID row : rows) {
            transactions.lockRow(householdId, row);
        }
    }

    /** The deposit a receipt ends up pointing at, and whether it recorded it. */
    private record Deposit(UUID transactionId, boolean recorded) {}

    /**
     * Decides the deposit for this save: records, amends, removes or links one. See {@link
     * #receive} for the rules; they are the bill payment's ({@code BillService.markPaid}).
     */
    private Deposit settleDeposit(
            Household household,
            IncomeSource source,
            IncomeReceipt receipt,
            LocalDate payDate,
            Money amount,
            UUID requestedTransactionId,
            Boolean recordDeposit) {
        UUID householdId = household.id();
        UUID current = receipt.transactionId().orElse(null);
        boolean recordedHere = current != null && ownsDeposit(householdId, receipt);
        boolean record = Boolean.TRUE.equals(recordDeposit);
        boolean remove = Boolean.FALSE.equals(recordDeposit);

        if (record) {
            if (current != null && !recordedHere) {
                throw new ConflictException(
                        ErrorCode.INCOME_DEPOSIT_LINKED,
                        "this paycheck's deposit is not the paycheck's alone");
            }
            UUID accountId =
                    source.accountId()
                            .orElseThrow(
                                    () ->
                                            new InvalidRequestException(
                                                    ErrorCode.VALIDATION_FAILED,
                                                    "this income source has no account to deposit"
                                                            + " into",
                                                    Map.of(
                                                            "field",
                                                            "recordDeposit",
                                                            "reason",
                                                            "no-account")));
            if (!amount.isPositive()) {
                // Zero moves no money, and a transaction of zero is refused by the ledger too.
                throw new InvalidRequestException(
                        ErrorCode.VALIDATION_FAILED,
                        "a deposit is more than zero",
                        Map.of("field", "receivedAmount"));
            }
            UUID payeeId = payeeFor(household, source);
            if (recordedHere && !accountId.equals(accountOf(householdId, current))) {
                // The source's account changed since: record it afresh where the source pays now.
                transactions.deleteRecordedUnlessSettled(
                        householdId, current, ErrorCode.INCOME_DEPOSIT_LINKED);
                recordedHere = false;
            }
            if (recordedHere) {
                transactions.amendRecordedDeposit(householdId, current, payDate, amount, payeeId);
                return new Deposit(current, true);
            }
            UUID recorded =
                    transactions
                            .recordDeposit(
                                    household,
                                    new PlannedDeposit(accountId, payDate, amount, payeeId),
                                    "recordDeposit")
                            .id();
            return new Deposit(recorded, true);
        }

        if (recordedHere && !remove && requestedTransactionId == null) {
            // Absent: an older phone re-stating a received paycheck keeps its deposit, in step.
            if (!amount.isPositive()) {
                throw new InvalidRequestException(
                        ErrorCode.VALIDATION_FAILED,
                        "a deposit is more than zero",
                        Map.of("field", "receivedAmount"));
            }
            transactions.amendRecordedDeposit(
                    householdId, current, payDate, amount, payeeFor(household, source));
            return new Deposit(current, true);
        }
        if (recordedHere) {
            // recordDeposit=false: take back what this receipt wrote.
            transactions.deleteRecordedUnlessSettled(
                    householdId, current, ErrorCode.INCOME_DEPOSIT_LINKED);
            return new Deposit(
                    requireDepositOrNull(requestedTransactionId, household, null), false);
        }
        return new Deposit(requireDepositOrNull(requestedTransactionId, household, current), false);
    }

    /** Whether a receipt exists at this date whose own deposit is still the receipt's alone. */
    private boolean ownsDepositOf(UUID householdId, UUID sourceId, LocalDate payDate) {
        return receipts.findOne(householdId, sourceId, payDate)
                .filter(receipt -> ownsDeposit(householdId, receipt))
                .isPresent();
    }

    /**
     * Whether the receipt still owns the deposit it recorded. One that has since become half of a
     * transfer belongs to the transfer as well, and is treated as merely linked.
     */
    private boolean ownsDeposit(UUID householdId, IncomeReceipt receipt) {
        return receipt.recordedTransaction()
                && !transactions.isTransferHalf(householdId, receipt.transactionId().orElseThrow());
    }

    /** The ledger row a recorded deposit writes is paid by the source, by name. */
    private UUID payeeFor(Household household, IncomeSource source) {
        return payees.getOrCreate(household, source.name()).id();
    }

    private UUID accountOf(UUID householdId, UUID transactionId) {
        TransactionAccount account =
                transactions.accountsOf(householdId, List.of(transactionId)).get(transactionId);
        return account == null ? null : account.accountId();
    }

    /**
     * Undoes a receipt, so the paycheck counts its plan figure again. A deposit the receipt
     * recorded goes with it; one it was merely linked to stays, and so does one that has since
     * become half of a transfer. Like un-paying a bill, this deletes the recorded deposit whatever
     * has happened to it since (reconciled, adopted by an import).
     */
    @Transactional
    public void undo(UUID actorId, UUID sourceId, LocalDate payDate) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        CalendarRange.within(payDate, "payDate");
        UUID householdId = membership.household().id();
        lockDepositsBeforeTheSource(householdId, sourceId, payDate, null);
        requireLocked(sourceId, householdId);

        IncomeReceipt receipt =
                receipts.findOne(householdId, sourceId, payDate)
                        .orElseThrow(
                                () -> new NotFoundException("nothing is received for that date"));
        boolean ownsDeposit = ownsDeposit(householdId, receipt);
        UUID deposit = receipt.transactionId().orElse(null);
        // The receipt first, so the deposit's delete has no row left to detach.
        receipts.delete(receipt);
        if (ownsDeposit) {
            transactions.deleteRecordedUnlessSettled(
                    householdId, deposit, ErrorCode.INCOME_DEPOSIT_LINKED);
        }
        log.info(
                "paycheck receipt undone householdId={} incomeSourceId={} payDate={}"
                        + " depositRemoved={} byUserId={}",
                householdId,
                sourceId,
                payDate,
                ownsDeposit,
                actorId);
    }

    /**
     * A paycheck's deposit edited in Transactions (#176, G5): the received amount follows the row,
     * so the month's income says what really arrived.
     *
     * @throws InvalidRequestException {@code validation-failed}, reason {@code plan-row-direction},
     *     for a deposit that would become money out
     */
    @EventListener
    @Order(30)
    @Transactional(propagation = Propagation.MANDATORY)
    public void on(LedgerRowChange.Amended amended) {
        Transaction row = amended.row();
        if (row.amount().compareTo(amended.previousAmount()) == 0) {
            return;
        }
        IncomeReceipt receipt =
                receipts.findByTransaction(amended.householdId(), row.id()).orElse(null);
        if (receipt == null) {
            return;
        }
        if (row.amount().signum() <= 0) {
            throw LedgerRowChange.directionKept();
        }
        // A paycheck is in the household's currency, so the deposit it was received as is too.
        Currency currency =
                accounts.findByIdAndHouseholdId(row.accountId(), amended.householdId())
                        .orElseThrow(() -> new NotFoundException("no such account"))
                        .currency();
        receipt.followDeposit(Money.of(row.amount(), currency), currency);
        receipts.saveAndFlush(receipt);
        log.info(
                "paycheck followed its deposit householdId={} incomeSourceId={} payDate={}",
                amended.householdId(),
                receipt.incomeSourceId(),
                receipt.payDate());
    }

    /**
     * Marks a paycheck received against a deposit that is already in the ledger (#112): the same
     * save as {@link #receive} with a {@code transactionId}, for a paycheck not yet received, or
     * received with no deposit. The received amount is the deposit's own.
     *
     * <p>A paycheck already marked received with no deposit behind it is filled in (#116): the same
     * receipt now names this deposit and its amount, so the paycheck is received once, not twice,
     * and it remembers the amount it was received at ({@code received_before_fill}, V83). Detaching
     * the deposit later, or deleting it, puts the paycheck back at that amount, received with no
     * deposit ({@link #releaseDeposit}; ADR-0045).
     *
     * @throws ConflictException {@code conflict} when the paycheck is already received with a
     *     deposit
     * @throws NotFoundException for a source, a pay date or a transaction that is not this
     *     household's, or a date the source projects no paycheck on
     */
    @Transactional
    public PaycheckView attachDeposit(
            UUID actorId, UUID sourceId, LocalDate payDate, UUID transactionId) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        CalendarRange.within(payDate, "payDate");
        requireLocked(sourceId, householdId);
        IncomeReceipt bare = receipts.findOne(householdId, sourceId, payDate).orElse(null);
        if (bare != null && bare.transactionId().isPresent()) {
            throw new ConflictException(
                    ErrorCode.CONFLICT, "this paycheck is already marked received");
        }
        // A fill: remember what it was received at, so unlinking puts it back (#116, V83).
        BigDecimal before = bare == null ? null : bare.receivedAmount();
        Transaction deposit =
                deposits.findByIdAndHouseholdId(transactionId, householdId)
                        .orElseThrow(() -> new NotFoundException("no such transaction"));
        PaycheckView received =
                receive(
                        actorId,
                        sourceId,
                        payDate,
                        deposit.amount().toPlainString(),
                        deposit.id(),
                        null);
        if (before != null) {
            IncomeReceipt filled =
                    receipts.findOne(householdId, sourceId, payDate)
                            .orElseThrow(() -> new IllegalStateException("the fill was not saved"));
            filled.filledFrom(before);
            saveReceiptDistinctly(filled);
        }
        return received;
    }

    /**
     * "Use this bank deposit instead" (0.10.2): a paycheck already received, whose receipt recorded
     * its own deposit, takes the bank's row in that deposit's place. In this one save the receipt
     * is re-pointed at the bank's row, at the row's amount, as a link it did not record, and the
     * deposit it recorded is deleted: only that one (ADR-0045: what an item recorded, it owns;
     * undoing removes only that). The bank's row already moved its account, so the money is counted
     * once, and unlinking it later returns the paycheck to expected, as any link does.
     *
     * <p>The caller ({@code PlanLinkService#replaceRecordedDeposit}) has locked both rows in id
     * order, checked the bank's row may be linked and the recorded deposit may go. The source is
     * locked here, after them, as every paycheck write takes it. The source and receipt come back
     * as the copies the caller already read, not fresh reads: a receipt changed in between fails
     * its {@code @Version} check on save ({@code 409 stale-version}), and a source renamed or moved
     * in between can only make an untouched deposit read as replaceable, never lose an edit.
     *
     * @throws NotFoundException for a source or a date with nothing received
     * @throws ConflictException {@code conflict} when the receipt no longer holds {@code
     *     recordedId} as its own; {@code deposit-not-replaceable} for a deposit the bank settled
     */
    @Transactional
    public PaycheckView replaceRecordedDeposit(
            UUID actorId, UUID sourceId, LocalDate payDate, UUID recordedId, Transaction bankRow) {
        Household household = memberships.requireWriteAccess(actorId).household();
        UUID householdId = household.id();
        CalendarRange.within(payDate, "payDate");
        IncomeSource source = requireLocked(sourceId, householdId);
        IncomeReceipt receipt =
                receipts.findOne(householdId, sourceId, payDate)
                        .orElseThrow(
                                () -> new NotFoundException("nothing is received for that date"));
        if (!receipt.recordedTransaction()
                || !receipt.transactionId().equals(Optional.of(recordedId))
                || !ownsDeposit(householdId, receipt)) {
            throw new ConflictException(
                    ErrorCode.CONFLICT, "this paycheck's deposit changed a moment ago");
        }
        // Asked again now that the source is locked too (security review of 408b0b1a, L2): a tag,
        // a split or a link added since the caller asked refuses here rather than being deleted.
        // The row itself was locked and refreshed by the caller, so its own fields stand. Children
        // (tags, splits, links) take FOR KEY SHARE on it, so none can land while we hold it.
        Transaction recorded =
                deposits.findByIdAndHouseholdIdForUpdate(recordedId, householdId)
                        .orElseThrow(
                                () ->
                                        new ConflictException(
                                                ErrorCode.CONFLICT,
                                                "this paycheck's deposit changed a moment ago"));
        RecordedDeposits.requireReplaceable(
                recordedDeposits.refusal(
                        householdId,
                        recorded,
                        payDate,
                        source.name(),
                        source.accountId().orElse(null)),
                payDate,
                bankRow.date());
        Currency currency = household.baseCurrency();
        Money amount = Money.of(bankRow.amount(), currency);
        receipt.receive(amount, bankRow.id(), false, currency);
        IncomeReceipt saved = saveReceiptDistinctly(receipt);
        transactions.deleteRecordedUnlessSettled(
                householdId, recordedId, ErrorCode.DEPOSIT_NOT_REPLACEABLE);
        log.info(
                "paycheck deposit replaced by a bank row householdId={} incomeSourceId={}"
                        + " payDate={} removedTransactionId={} linkedTransactionId={} byUserId={}",
                householdId,
                sourceId,
                payDate,
                recordedId,
                bankRow.id(),
                actorId);
        return IncomePlan.paycheck(
                IncomeSourceRow.of(source),
                payDate,
                planned(source, payDate, currency),
                saved,
                currency);
    }

    /** A paycheck returned to expected by detaching its deposit. */
    public record Released(UUID incomeSourceId, LocalDate payDate) {}

    /**
     * Detach: the paycheck this deposit was received as counts its plan figure again, and the
     * deposit stays in the ledger. A deposit that filled a paycheck already received with none
     * (#116) puts that paycheck back as it was instead: received, no deposit, at the amount it was
     * received at. A deposit the receipt <em>recorded</em> is the receipt's, and undoing it deletes
     * it, so it is refused: undo the paycheck instead.
     *
     * @return what was released, or empty when no paycheck of this household was received as it
     * @throws ConflictException {@code transaction-recorded-by-income}
     */
    @Transactional
    public Optional<Released> releaseDeposit(UUID actorId, UUID transactionId) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        IncomeReceipt found = receipts.findByTransaction(householdId, transactionId).orElse(null);
        if (found == null) {
            return Optional.empty();
        }
        requireLocked(found.incomeSourceId(), householdId);
        IncomeReceipt receipt = receipts.findByTransaction(householdId, transactionId).orElse(null);
        if (receipt == null) {
            return Optional.empty();
        }
        if (ownsDeposit(householdId, receipt)) {
            throw new ConflictException(
                    ErrorCode.TRANSACTION_RECORDED_BY_INCOME,
                    "a paycheck recorded this deposit; undo the paycheck instead");
        }
        if (receipt.isFill()) {
            // It was received before the deposit filled it: put it back as it was (#116).
            receipt.unfill();
            saveReceiptDistinctly(receipt);
        } else {
            receipts.delete(receipt);
        }
        log.info(
                "paycheck receipt released from its deposit householdId={} incomeSourceId={}"
                        + " payDate={} byUserId={}",
                householdId,
                receipt.incomeSourceId(),
                receipt.payDate(),
                actorId);
        return Optional.of(new Released(receipt.incomeSourceId(), receipt.payDate()));
    }

    // ------------------------------------------------------------------------------- internals

    /**
     * @param period the month to project, or null for a source on its own — see {@code
     *     BillService.views} for why a write answers with the second kind
     */
    private List<IncomeView> views(
            Household household, List<IncomeSource> found, YearMonth period) {
        if (found.isEmpty()) {
            return List.of();
        }
        IncomeInputs inputs = loadInputs(household, found, period);
        return IncomePlan.views(inputs, inputs.sources());
    }

    /** The load half of the income read: repositories in, one immutable record out. */
    private IncomeInputs loadInputs(
            Household household, List<IncomeSource> found, YearMonth period) {
        Currency currency = household.baseCurrency();
        if (found.isEmpty()) {
            return new IncomeInputs(currency, period, List.of(), Map.of(), Map.of(), Map.of());
        }
        Map<UUID, String> accountNames = accountNamesFor(household.id(), found);

        Set<UUID> ids = new HashSet<>();
        Map<UUID, Recurrence> schedules = new HashMap<>();
        List<IncomeSourceRow> rows = new ArrayList<>(found.size());
        for (IncomeSource source : found) {
            ids.add(source.id());
            schedules.put(source.id(), source.recurrence());
            rows.add(IncomeSourceRow.of(source));
        }
        Map<UUID, List<IncomeTermRow>> termsBySource = new HashMap<>();
        for (IncomeTerms row : terms.findForSources(household.id(), ids)) {
            termsBySource
                    .computeIfAbsent(row.incomeSourceId(), id -> new ArrayList<>())
                    .add(IncomeTermRow.of(row, schedules.get(row.incomeSourceId()), currency));
        }
        Map<UUID, List<IncomeReceipt>> receiptsBySource = new HashMap<>();
        if (period != null) {
            for (IncomeReceipt row :
                    receipts.findBetween(household.id(), period.atDay(1), period.atEndOfMonth())) {
                receiptsBySource
                        .computeIfAbsent(row.incomeSourceId(), id -> new ArrayList<>())
                        .add(row);
            }
        }
        return new IncomeInputs(
                currency, period, List.copyOf(rows), termsBySource, receiptsBySource, accountNames);
    }

    private Money planned(IncomeSource source, LocalDate payDate, Currency currency) {
        return IncomeTerms.inEffectOn(
                        terms.findForSources(source.householdId(), List.of(source.id())), payDate)
                .paycheck(source.recurrence(), currency);
    }

    private Map<UUID, String> accountNamesFor(UUID householdId, List<IncomeSource> found) {
        Set<UUID> accountIds = new HashSet<>();
        for (IncomeSource source : found) {
            source.accountId().ifPresent(accountIds::add);
        }
        Map<UUID, String> names = new HashMap<>();
        if (accountIds.isEmpty()) {
            return names;
        }
        for (Account account : accounts.findAllByHouseholdIdAndIdIn(householdId, accountIds)) {
            names.put(account.id(), account.name());
        }
        return names;
    }

    /**
     * Terms checked field by field, so a form can put the message beside the input. The entity
     * checks the same rules and is the control.
     */
    private static ParsedTerms parse(PayTermsText text, Currency currency) {
        if (text == null) {
            throw refuse("pay terms are required", "amount");
        }
        PayKind kind = text.kind() == null ? PayKind.FIXED : text.kind();
        if (kind == PayKind.FIXED) {
            if (text.hourlyRate() != null || text.minHours() != null || text.maxHours() != null) {
                throw refuse("a fixed amount has no hourly terms", "hourlyRate");
            }
            return new ParsedTerms(
                    kind,
                    AmountText.parse(
                            text.amount(), currency, AmountText.Sign.NOT_NEGATIVE, "amount"),
                    null,
                    null,
                    null);
        }
        if (text.amount() != null) {
            throw refuse("an hourly paycheck is worked out from its rate and hours", "amount");
        }
        Money rate =
                AmountText.parse(
                        text.hourlyRate(), currency, AmountText.Sign.NOT_NEGATIVE, "hourlyRate");
        BigDecimal min = hours(text.minHours(), "minHours");
        BigDecimal max = hours(text.maxHours(), "maxHours");
        if (max.signum() == 0) {
            throw refuse("the most hours a week must be more than zero", "maxHours");
        }
        if (min.compareTo(max) > 0) {
            throw refuse("the fewest hours cannot be more than the most", "minHours");
        }
        return new ParsedTerms(kind, null, rate, min, max);
    }

    private static BigDecimal hours(String text, String field) {
        if (text == null) {
            throw refuse("hours per week are required", field);
        }
        BigDecimal hours;
        try {
            hours = new BigDecimal(text.strip());
        } catch (NumberFormatException malformed) {
            throw refuse("unparseable hours", field);
        }
        if (hours.signum() < 0
                || hours.compareTo(MAX_HOURS) > 0
                || hours.stripTrailingZeros().scale() > 2) {
            throw refuse("hours per week are 0–168 with at most two decimal places", field);
        }
        return hours;
    }

    private record ParsedTerms(
            PayKind kind, Money amount, Money rate, BigDecimal minHours, BigDecimal maxHours) {

        /** The plan paycheck, as {@link IncomeTerms#paycheck} works it out. */
        Money paycheck(Recurrence schedule, Currency currency) {
            return kind == PayKind.FIXED
                    ? amount
                    : IncomeTerms.hourlyPaycheck(rate.amount(), minHours, schedule, currency);
        }

        IncomeTerms from(IncomeSource source, LocalDate effectiveFrom, Currency currency) {
            return kind == PayKind.FIXED
                    ? IncomeTerms.fixed(source, effectiveFrom, amount, currency)
                    : IncomeTerms.hourly(source, effectiveFrom, rate, minHours, maxHours, currency);
        }

        /** Redacted: it carries somebody's pay. */
        @Override
        public String toString() {
            return "ParsedTerms[kind=" + kind + "]";
        }
    }

    /**
     * Whether terms from {@code from} would replace hourly ones: in effect then, or dated later.
     */
    private static boolean replacesHourly(List<IncomeTerms> existing, LocalDate from) {
        if (IncomeTerms.inEffectOn(existing, from).payKind() == PayKind.HOURLY) {
            return true;
        }
        return existing.stream()
                .anyMatch(
                        row ->
                                row.payKind() == PayKind.HOURLY
                                        && row.effectiveFrom()
                                                .map(start -> start.isAfter(from))
                                                .orElse(false));
    }

    /**
     * A receipt before {@code start} or after {@code end} would no longer be a paycheck of the
     * source: it would pair with another pay date, and the month would count one paycheck too few.
     *
     * @param start the new start date, or null when it is not moving
     * @param end the new end date, or null when it is not moving
     */
    private void requireReceiptsWithin(
            UUID householdId, UUID sourceId, LocalDate start, LocalDate end) {
        if (start != null) {
            receipts.earliestPayDate(householdId, sourceId)
                    .filter(first -> first.isBefore(start))
                    .ifPresent(first -> refuseReceiptOutside(first, "startDate"));
        }
        if (end != null) {
            receipts.latestPayDate(householdId, sourceId)
                    .filter(last -> last.isAfter(end))
                    .ifPresent(last -> refuseReceiptOutside(last, "endDate"));
        }
    }

    private static void refuseReceiptOutside(LocalDate payDate, String field) {
        throw new ConflictException(
                ErrorCode.INCOME_RECEIPT_OUTSIDE_DATES,
                "a received paycheck falls outside the source's dates; undo it first",
                Map.of("payDate", payDate.toString(), "field", field));
    }

    private static void requireOrdered(LocalDate start, LocalDate end, String field) {
        if (start != null && end != null && end.isBefore(start)) {
            throw refuse("an end date cannot be before the start date", field);
        }
    }

    /**
     * A one-time paycheck is one amount: there are no weeks of hours for it to be worked out from.
     */
    private static void requireFixedIfOneTime(Recurrence schedule, PayKind kind) {
        if (schedule.kind() == ScheduleKind.ONE_TIME && kind != PayKind.FIXED) {
            throw refuse("a one-time paycheck is a fixed amount", "payKind");
        }
    }

    private static InvalidRequestException refuse(String detail, String field) {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED, detail, Map.of("field", field));
    }

    private IncomeSource requireLocked(UUID sourceId, UUID householdId) {
        return sources.findByIdAndHouseholdIdForUpdate(sourceId, householdId)
                .orElseThrow(() -> new NotFoundException("no such income source"));
    }

    private IncomeSource require(UUID sourceId, UUID householdId) {
        return sources.findByIdAndHouseholdId(sourceId, householdId)
                .orElseThrow(() -> new NotFoundException("no such income source"));
    }

    private Account requireAccount(UUID accountId, UUID householdId) {
        return accounts.findByIdAndHouseholdId(accountId, householdId)
                .orElseThrow(() -> new NotFoundException("no such account"));
    }

    private UUID requireAccountOrNull(UUID accountId, UUID householdId) {
        return accountId == null ? null : requireAccount(accountId, householdId).id();
    }

    /** A deposit: this household's transaction, and money in. Another household's is a 404. */
    private UUID requireDepositOrNull(UUID transactionId, Household household, UUID keeping) {
        UUID householdId = household.id();
        if (transactionId == null) {
            return null;
        }
        Transaction deposit =
                // Locked, so a hand attach to a bill or another link of this row racing this one
                // waits and is then seen (#112).
                deposits.findByIdAndHouseholdIdForUpdate(transactionId, householdId)
                        .orElseThrow(() -> new NotFoundException("no such transaction"));
        if (deposit.amount().signum() <= 0) {
            throw refuse("a paycheck is recorded against money in", "transactionId");
        }
        // The hand attach's own gate (#115): not half of a transfer, in the household's currency.
        gate.structuralRefusal(household, deposit)
                .ifPresent(
                        refusal -> {
                            throw new InvalidRequestException(
                                    ErrorCode.PLAN_LINK_NOT_APPLICABLE,
                                    "this transaction cannot be attached to that",
                                    Map.of("reason", refusal.name()));
                        });
        recordedElsewhere.requireNotRecordedByDebtPaymentOrGoal(householdId, deposit.id());
        // One owner per transaction: the receipt may keep the deposit it already has.
        if (!deposit.id().equals(keeping) && links.isOwned(householdId, deposit.id())) {
            throw new ConflictException(
                    ErrorCode.TRANSACTION_ALREADY_PLANNED,
                    "something in the plan already owns this transaction");
        }
        return deposit.id();
    }

    private static void requireCurrentVersion(long actual, long expected) {
        if (actual != expected) {
            throw new ConflictException(
                    ErrorCode.STALE_VERSION, "the income source changed since it was read");
        }
    }

    private IncomeSource saveDistinctly(IncomeSource source) {
        try {
            return sources.saveAndFlush(source);
        } catch (DataIntegrityViolationException violation) {
            if (mentions(violation, "ux_income_sources_household_name")) {
                throw new ConflictException(
                        ErrorCode.INCOME_NAME_TAKEN,
                        "an income source with this name already exists");
            }
            throw violation;
        }
    }

    /** Two members receiving the same paycheck at once, or one deposit for two paychecks: a 409. */
    private IncomeReceipt saveReceiptDistinctly(IncomeReceipt receipt) {
        try {
            return receipts.saveAndFlush(receipt);
        } catch (DataIntegrityViolationException violation) {
            if (mentions(violation, "ux_income_receipts_source_pay_date")) {
                throw new ConflictException(
                        ErrorCode.CONFLICT, "this paycheck was recorded a moment ago");
            }
            if (mentions(violation, "ux_income_receipts_transaction_id")) {
                throw new ConflictException(
                        ErrorCode.CONFLICT, "this deposit already records another paycheck");
            }
            throw violation;
        }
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

    private LocalDate today() {
        return LocalDate.now(clock);
    }
}
