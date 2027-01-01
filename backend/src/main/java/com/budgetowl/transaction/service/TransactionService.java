package com.budgetowl.transaction.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.bill.persistence.BillRepository;
import com.budgetowl.bill.persistence.PayingOccurrence;
import com.budgetowl.card.domain.CardItems;
import com.budgetowl.card.persistence.CardCashBackRepository;
import com.budgetowl.card.persistence.CardItemPaymentRepository;
import com.budgetowl.card.persistence.ItemPayment;
import com.budgetowl.category.domain.Category;
import com.budgetowl.category.persistence.CategoryRepository;
import com.budgetowl.common.AmountText;
import com.budgetowl.common.Change;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.ForbiddenException;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.web.PageResponse;
import com.budgetowl.debt.persistence.DebtPaymentRepository;
import com.budgetowl.debt.persistence.SettlingPayment;
import com.budgetowl.envelope.domain.EnvelopeEntry;
import com.budgetowl.envelope.persistence.EnvelopeEntryRepository;
import com.budgetowl.envelope.persistence.FiledEntry;
import com.budgetowl.envelope.service.EntryPlacement;
import com.budgetowl.goal.persistence.FundingContribution;
import com.budgetowl.goal.persistence.GoalContributionRepository;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.income.persistence.IncomeReceiptRepository;
import com.budgetowl.income.persistence.PayingReceipt;
import com.budgetowl.investmove.domain.MoveKind;
import com.budgetowl.investmove.persistence.InvestmentMoveRepository;
import com.budgetowl.investmove.persistence.MoveLink;
import com.budgetowl.payee.domain.Payee;
import com.budgetowl.payee.persistence.PayeeRepository;
import com.budgetowl.payee.service.PayeeService;
import com.budgetowl.tag.service.TagService;
import com.budgetowl.tag.service.TagView;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.domain.TransactionStatus;
import com.budgetowl.transaction.persistence.CurrencyTotal;
import com.budgetowl.transaction.persistence.DayCurrencyTotal;
import com.budgetowl.transaction.persistence.SplitLineRow;
import com.budgetowl.transaction.persistence.TransactionAccount;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transaction.service.TransactionPage.DayTotal;
import com.budgetowl.transaction.service.TransactionSplits.SplitLine;
import com.budgetowl.transaction.service.TransactionView.BillLink;
import com.budgetowl.transaction.service.TransactionView.CardItemLink;
import com.budgetowl.transaction.service.TransactionView.EnvelopeLink;
import com.budgetowl.transaction.service.TransactionView.GoalLink;
import com.budgetowl.transaction.service.TransactionView.IncomeLink;
import com.budgetowl.transaction.service.TransactionView.InvestmentLink;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Currency;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Transactions: the record of what actually happened to the household's money.
 *
 * <p>Scoping and roles work as everywhere else — membership resolved first, every repository call
 * given that household's id, a {@code VIEWER} never writes, another household's row a {@code 404}
 * and never a {@code 403}. The database carries the same rule structurally: {@code
 * fk_transactions_account} is composite on {@code (account_id, household_id)}, so a transaction
 * cannot physically reference another household's account however wrong this class gets.
 *
 * <p>Four rules are specific to this service:
 *
 * <ul>
 *   <li><b>An amount is in its account's currency.</b> There is no currency on a transaction and
 *       none accepted from the caller: it is read from the account. This is what makes {@code
 *       account-currency-immutable} meaningful rather than decorative.
 *   <li><b>An archived account takes no new transactions.</b> Un-archiving is one click and is a
 *       deliberate act; an archived account quietly accepting money and then not appearing in the
 *       list it was recorded against is the bug that behaviour would cause.
 *   <li><b>A category is optional and a payee is created on the way past.</b> Recording what
 *       happened must never be gated on tidying up first — "Needs a category" is a work queue, not
 *       an error, and that is the single biggest difference between a budget somebody keeps using
 *       and one they abandon.
 *   <li><b>The account cannot be edited.</b> See {@link TransactionChanges}.
 *   <li><b>A transaction in an envelope keeps its entry in step</b> (docs/features/money-flow.md,
 *       "Linked pairs"): a new date, amount or payee reaches the entry, and a date in another month
 *       moves it to that month's copy of the envelope. One an entry recorded ("Paid with") is one
 *       purchase with it, and deleting either deletes both. A transaction a bill payment recorded
 *       is deleted when the payment is undone; deleting it here leaves the payment standing, no
 *       longer linked.
 * </ul>
 *
 * <p><b>Nothing here logs an amount, a payee or a note.</b> Audit lines carry ids only. An amount
 * is somebody's money, a payee says where they shop and a note is whatever they wrote.
 */
@Service
public class TransactionService {

    private static final Logger log = LoggerFactory.getLogger(TransactionService.class);

    private final TransactionRepository transactions;
    private final AccountRepository accounts;
    private final CategoryRepository categories;
    private final PayeeRepository payees;
    private final PayeeService payeeService;
    private final MembershipService memberships;
    private final EnvelopeEntryRepository envelopeEntries;
    private final EntryPlacement placement;
    private final BillOccurrenceRepository billOccurrences;
    private final BillRepository bills;
    private final CardItemPaymentRepository cardItems;
    private final GoalContributionRepository goalContributions;
    private final SettledTransactionGuard settledGuard;
    private final ApplicationEventPublisher events;
    private final IncomeReceiptRepository incomeReceipts;
    private final org.springframework.beans.factory.ObjectProvider<OwnedChargeDeletion>
            ownedChargeDeletion;

    /** Resolved on use: the save-up service records and deletes transfers, which use this one. */
    private final org.springframework.beans.factory.ObjectProvider<
                    com.budgetowl.bill.service.BillSaveUpService>
            saveUps;

    private final CardCashBackRepository cashBacks;
    private final TransactionSplits splits;
    private final TagService tags;
    private final InvestmentMoveRepository investmentMoves;
    private final DebtPaymentRepository debtPayments;
    private final com.budgetowl.household.persistence.MemberBankRowsSeen bankRowsSeen;

    public TransactionService(
            TransactionRepository transactions,
            AccountRepository accounts,
            CategoryRepository categories,
            PayeeRepository payees,
            PayeeService payeeService,
            MembershipService memberships,
            EnvelopeEntryRepository envelopeEntries,
            EntryPlacement placement,
            BillOccurrenceRepository billOccurrences,
            BillRepository bills,
            CardItemPaymentRepository cardItems,
            GoalContributionRepository goalContributions,
            SettledTransactionGuard settledGuard,
            ApplicationEventPublisher events,
            IncomeReceiptRepository incomeReceipts,
            org.springframework.beans.factory.ObjectProvider<OwnedChargeDeletion>
                    ownedChargeDeletion,
            org.springframework.beans.factory.ObjectProvider<
                            com.budgetowl.bill.service.BillSaveUpService>
                    saveUps,
            CardCashBackRepository cashBacks,
            TransactionSplits splits,
            TagService tags,
            InvestmentMoveRepository investmentMoves,
            DebtPaymentRepository debtPayments,
            com.budgetowl.household.persistence.MemberBankRowsSeen bankRowsSeen) {
        this.bankRowsSeen = bankRowsSeen;
        this.debtPayments = debtPayments;
        this.cashBacks = cashBacks;
        this.splits = splits;
        this.tags = tags;
        this.investmentMoves = investmentMoves;
        this.transactions = transactions;
        this.accounts = accounts;
        this.categories = categories;
        this.payees = payees;
        this.payeeService = payeeService;
        this.memberships = memberships;
        this.envelopeEntries = envelopeEntries;
        this.placement = placement;
        this.billOccurrences = billOccurrences;
        this.bills = bills;
        this.cardItems = cardItems;
        this.goalContributions = goalContributions;
        this.settledGuard = settledGuard;
        this.events = events;
        this.incomeReceipts = incomeReceipts;
        this.ownedChargeDeletion = ownedChargeDeletion;
        this.saveUps = saveUps;
    }

    /** The ledger, newest first, narrowed by whichever filters were supplied. */
    @Transactional(readOnly = true)
    public TransactionPage list(UUID actorId, LedgerFilter filter, int page, int size) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        UUID householdId = membership.household().id();

        Pageable pageable = PageResponse.request(page, size);
        // One query with every filter bound, including the work queue. An earlier version routed
        // "uncategorised" to a method of its own, which silently discarded the account, date and
        // search the caller had also set — a data bug on a financial screen, found in review.
        UUID tagId = filter.tagId();
        tags.requireTagIfAny(householdId, tagId);
        requirePayeeIfAny(householdId, filter.payeeId());
        // The caller's own mark (#184, rule 33d): rows a sync wrote after it are New to them.
        Instant newSince = bankRowsSeen.seenAt(householdId, actorId);
        Page<Transaction> found =
                transactions.findLedger(
                        householdId,
                        filter.accountId(),
                        filter.categoryId(),
                        filter.uncategorisedOnly(),
                        tagId,
                        filter.fromOrEarliest(),
                        filter.toOrLatest(),
                        likePattern(filter.search()),
                        filter.bankOnly(),
                        filter.handOnly(),
                        filter.payeeId(),
                        filter.newFromBankOnly(),
                        newSince,
                        pageable);

        List<TransactionView> views = views(householdId, found.getContent());
        return new TransactionPage(
                views,
                pageTotal(views),
                found.getNumber(),
                found.getSize(),
                found.getTotalElements(),
                found.getTotalPages(),
                tagId == null ? null : tagTotal(householdId, filter, tagId, newSince),
                dayTotals(householdId, filter, views, newSince),
                bankRowsSeen.newAmong(
                        householdId,
                        newSince,
                        found.getContent().stream().map(Transaction::id).toList()));
    }

    /**
     * How many rows the ledger holds under {@code filter}, over every page: the ledger's own count,
     * for a caller that shows only the number ("Needs you"'s summary, 0.9.0). Any member.
     *
     * @throws NotFoundException for a tag or payee that is not this household's
     */
    @Transactional(readOnly = true)
    public long count(UUID actorId, LedgerFilter filter) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        tags.requireTagIfAny(householdId, filter.tagId());
        requirePayeeIfAny(householdId, filter.payeeId());
        Instant newSince = bankRowsSeen.seenAt(householdId, actorId);
        return transactions.countLedger(
                householdId,
                filter.accountId(),
                filter.categoryId(),
                filter.uncategorisedOnly(),
                filter.tagId(),
                filter.fromOrEarliest(),
                filter.toOrLatest(),
                likePattern(filter.search()),
                filter.bankOnly(),
                filter.handOnly(),
                filter.payeeId(),
                filter.newFromBankOnly(),
                newSince);
    }

    /** A payee filter names one of this household's payees, or it is a {@code 404}. */
    private void requirePayeeIfAny(UUID householdId, UUID payeeId) {
        if (payeeId != null && payees.findByIdAndHouseholdId(payeeId, householdId).isEmpty()) {
            throw new NotFoundException("no such payee");
        }
    }

    @Transactional(readOnly = true)
    public TransactionView get(UUID actorId, UUID transactionId) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        UUID householdId = membership.household().id();
        Transaction transaction = require(transactionId, householdId);
        return views(householdId, List.of(transaction)).getFirst();
    }

    /**
     * @throws ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException for an account or category that is not this household's
     * @throws ConflictException {@code account-archived}
     * @throws InvalidRequestException for an unparseable amount, a zero amount, or an amount whose
     *     scale exceeds four decimal places
     */
    @Transactional
    public TransactionView create(UUID actorId, NewTransaction requested) {
        return create(actorId, requested, true);
    }

    /**
     * The same save for a caller that links the new row to its own owner in the same request (an
     * envelope entry): no charge rule may claim it first, or the owner's link would find it taken
     * (#112).
     */
    @Transactional
    public TransactionView createForOwner(UUID actorId, NewTransaction requested) {
        return create(actorId, requested, false);
    }

    private TransactionView create(UUID actorId, NewTransaction requested, boolean mayAutoAttach) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        UUID householdId = household.id();

        Account account = requireAccount(requested.accountId(), householdId);
        if (account.isArchived()) {
            throw new ConflictException(
                    ErrorCode.ACCOUNT_ARCHIVED,
                    "the account is archived; un-archive it to record against it");
        }

        Money amount = money(requested.amount(), account.currency());
        Transaction transaction =
                Transaction.of(account, requested.date(), amount, status(requested.status()));

        transaction.payTo(resolvePayee(household, requested.payeeName()));
        transaction.fileUnder(requireCategoryOrNull(requested.categoryId(), householdId));
        transaction.annotate(requested.note());

        Transaction saved = transactions.saveAndFlush(transaction);
        if (!requested.splits().isEmpty()) {
            splits.split(saved, account.currency(), requested.splits());
        }
        if (!requested.tags().isEmpty()) {
            tags.tag(householdId, saved.id(), requested.tags());
        }
        // A charge rule may settle a bill with it (#112), in this same database transaction.
        if (mayAutoAttach) {
            events.publishEvent(new TransactionsCreated(householdId, actorId, List.of(saved.id())));
        }
        log.info(
                "transaction created householdId={} transactionId={} accountId={} byUserId={}"
                        + " categorised={}",
                householdId,
                saved.id(),
                account.id(),
                actorId,
                saved.categoryId().isPresent());
        return views(householdId, List.of(saved)).getFirst();
    }

    /**
     * @throws ConflictException {@code stale-version}
     */
    @Transactional
    public TransactionView update(UUID actorId, UUID transactionId, TransactionChanges changes) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        UUID householdId = household.id();

        Transaction transaction = require(transactionId, householdId);

        // Half of a transfer is not an editable row. Correcting one leg's amount would leave a
        // same-currency pair that no longer agrees, and nothing downstream would notice: the
        // pair trigger deliberately does NOT compare amounts, because a cross-currency pair must
        // not be forced to match (ADR-0033). So this is the only place the rule can live, and it
        // is a sibling of the same guard in `delete`.
        requireNotHalfOfATransfer(transaction);
        requireOnlyNoteChanges(transaction, changes);
        requireCurrentVersion(transaction, changes.version());
        // Before the account's lock: whoever filed the row takes theirs first (#161).
        events.publishEvent(new LedgerRowChange.Touching(householdId, transactionId));

        // The account cannot change, so its currency is fixed for the life of the row — which is
        // what lets an amount be re-stated without the caller naming a currency.
        Account account = requireAccount(transaction.accountId(), householdId);
        holdIfCard(householdId, account);
        // The row's own lock, after the account's (accounts, then transactions): what owns the row
        // (a debt payment linking it, #170) is read while nobody can link or unlink it.
        transactions.findByIdAndHouseholdIdForUpdate(transactionId, householdId);

        LocalDate previousDate = transaction.date();
        BigDecimal previousAmount = transaction.amount();
        UUID previousPayee = transaction.payeeId().orElse(null);

        if (changes.date() != null) {
            // The payment's month is its interest month and its planned extra's (#170).
            splits.requireMonthKept(transaction, changes.date());
            transaction.on(changes.date());
        }
        if (changes.amount() != null) {
            Money amount = money(changes.amount(), account.currency());
            if (amount.amount().compareTo(transaction.amount()) != 0) {
                requireNotPaidCardItem(householdId, transaction);
                splits.requireNotADebtPaymentsMoney(transaction);
            }
            // Cash back is money arriving (#148): a cash back's row stays above zero, or it
            // would be earned spending. V76's trigger is the backstop.
            if (amount.amount().signum() <= 0
                    && cashBacks.existsByHouseholdIdAndTransactionId(
                            householdId, transaction.id())) {
                throw new InvalidRequestException(
                        ErrorCode.VALIDATION_FAILED,
                        "cash back is money arriving; undo the cash back to record spending",
                        Map.of("field", "amount", "reason", "cash-back-money-in"));
            }
            transaction.correctAmount(amount, account.currency());
        }
        boolean split = splits.isSplit(transaction);
        requireLinesKept(split, transaction.amount().compareTo(previousAmount) != 0, changes);
        switch (changes.payeeName()) {
            case Change.Unchanged<String> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<String> ignored -> transaction.payTo(null);
            case Change.SetTo<String> named ->
                    transaction.payTo(resolvePayee(household, named.value()));
        }
        if (changes.splits() instanceof Change.Cleared<List<SplitLine>> && split) {
            splits.unsplit(transaction);
        }
        switch (changes.categoryId()) {
            case Change.Unchanged<UUID> ignored -> {
                // Not mentioned.
            }
            // Back into "Needs a category" — a state the user can choose, not only arrive at.
            case Change.Cleared<UUID> ignored -> transaction.fileUnder(null);
            case Change.SetTo<UUID> filed ->
                    transaction.fileUnder(requireCategory(filed.value(), householdId).id());
        }
        if (changes.splits() instanceof Change.SetTo<List<SplitLine>> lines) {
            splits.split(transaction, account.currency(), lines.value());
        }
        switch (changes.tags()) {
            case Change.Unchanged<List<String>> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<List<String>> ignored ->
                    tags.tag(householdId, transaction.id(), List.of());
            case Change.SetTo<List<String>> named ->
                    tags.tag(householdId, transaction.id(), named.value());
        }
        if (!(changes.splits() instanceof Change.Unchanged<List<SplitLine>>)
                || !(changes.tags() instanceof Change.Unchanged<List<String>>)) {
            // Lines and tags live in their own tables; the row's version still has to move, or a
            // second person's stale edit of them would land silently.
            transaction.touch();
        }
        switch (changes.note()) {
            case Change.Unchanged<String> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<String> ignored -> transaction.annotate(null);
            case Change.SetTo<String> written -> transaction.annotate(written.value());
        }
        if (changes.status() != null) {
            TransactionStatus requested = status(changes.status());
            // A closed statement period is reconciliation's to reopen, and a caller can never set
            // RECONCILED itself, so neither end of that move is available here.
            if (transaction.status() == TransactionStatus.RECONCILED
                    || requested == TransactionStatus.RECONCILED) {
                throw new ConflictException(
                        ErrorCode.CONFLICT, "a reconciled transaction's status cannot be changed");
            }
            transaction.markAs(requested);
        }
        keepEntryInStep(
                householdId, transaction, account, previousDate, previousAmount, previousPayee);
        events.publishEvent(
                new LedgerRowChange.Amended(
                        householdId, transactionId, transaction, previousDate, previousAmount));

        Transaction saved = transactions.saveAndFlush(transaction);
        log.info(
                "transaction updated householdId={} transactionId={} byUserId={}",
                householdId,
                transactionId,
                actorId);
        return views(householdId, List.of(saved)).getFirst();
    }

    /**
     * Files one row under a category, and changes nothing else about it.
     *
     * <p><b>The only transaction write the weekly check-in may make</b> (docs/features/
     * weekly-check-in.md, "What a check-in never does"; {@code CheckInArchitectureTest}). It takes
     * the row lock, refuses a transfer leg, refuses a row whose version is not the one the answer
     * was given against, and refuses an archived category, which the check-in's picker never
     * offers. Amount, date, account, payee, note and status are not parameters, so they cannot
     * move.
     *
     * @param expectedVersion the version the person saw when they answered
     * @throws ConflictException {@code stale-version} if the row moved since; {@code
     *     transfer-leg-not-separate} for a transfer leg
     * @throws NotFoundException if the row or the category is not this household's
     */
    @Transactional
    public void recategorise(
            UUID actorId, UUID transactionId, UUID categoryId, long expectedVersion) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        Transaction transaction =
                transactions
                        .findByIdAndHouseholdIdForUpdate(transactionId, householdId)
                        .orElseThrow(() -> new NotFoundException("no such transaction"));
        requireNotHalfOfATransfer(transaction);
        requireNotBalanceCorrection(transaction);
        requireCurrentVersion(transaction, expectedVersion);
        splits.requireNotSplit(transaction);
        Category category = requireCategory(categoryId, householdId);
        if (category.isArchived()) {
            throw new ConflictException(
                    ErrorCode.CONFLICT, "an archived category takes no new transactions");
        }
        transaction.fileUnder(category.id());
        transactions.saveAndFlush(transaction);
        log.info(
                "transaction recategorised householdId={} transactionId={} byUserId={}",
                householdId,
                transactionId,
                actorId);
    }

    /**
     * Deletes a transaction outright.
     *
     * <p>A real delete, not a tombstone: a household that typed the wrong amount needs the wrong
     * figure gone, and every later sum would otherwise have to remember to exclude it. Corrections
     * keep their trail through {@code updated_at} and the version counter, which is what
     * "append-mostly" means in {@code docs/domain/model.md}.
     *
     * <p>Half of a transfer cannot be deleted on its own — that would leave money that left one
     * account and arrived nowhere. Slice 8 deletes the pair; until transfers exist, no row has a
     * {@code transferGroupId} and the guard is unreachable by construction, so it is written now
     * rather than discovered later.
     */
    @Transactional
    public void delete(UUID actorId, UUID transactionId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        Transaction transaction = require(transactionId, householdId);

        requireNotHalfOfATransfer(transaction);
        // Before the account's lock: whoever filed the row takes theirs first (#161).
        events.publishEvent(new LedgerRowChange.Touching(householdId, transactionId));
        holdIfCard(householdId, requireAccount(transaction.accountId(), householdId));
        requireNotPaidCardItem(householdId, transaction);
        // A saving-up bill's payment with a move back from savings (ADR-0093): the move's other
        // account is locked with the accounts, before the row and the bill (L3).
        List<Transaction> moveLegs = fundMoveLegs(householdId, transactionId);
        for (Transaction leg : moveLegs) {
            accounts.findByIdAndHouseholdIdForUpdate(leg.accountId(), householdId);
        }
        // The app's lock order (accounts above): this row, then the bill of the occurrence it
        // pays, before that occurrence is read or touched.
        transactions.findByIdAndHouseholdIdForUpdate(transactionId, householdId);
        // A charge a bill's "Mark paid" recorded takes the debt payment that names it with it
        // (#127, ADR-0045); debts are locked before the bill. A charge only linked keeps what was
        // logged against it.
        billOccurrences
                .findByTransaction(householdId, transactionId)
                .filter(BillOccurrence::recordedTransaction)
                .ifPresent(
                        owner ->
                                ownedChargeDeletion
                                        .orderedStream()
                                        .forEach(
                                                step ->
                                                        step.beforeDelete(
                                                                actorId,
                                                                owner.id(),
                                                                transactionId)));
        billOccurrences
                .findBillIdByTransaction(householdId, transactionId)
                .ifPresent(billId -> bills.findByIdAndHouseholdIdForUpdate(billId, householdId));

        // A purchase logged with "Paid with" is one record in two places, so it goes from both. An
        // entry merely put in an envelope is detached by fk_envelope_entries_transaction and keeps
        // its amount, as a bill payment does: what the household recorded about its plan stands.
        envelopeEntries
                .findByTransaction(householdId, transactionId)
                .filter(EnvelopeEntry::recordedTransaction)
                .ifPresent(envelopeEntries::delete);
        billOccurrences
                .findByTransaction(householdId, transactionId)
                .ifPresent(
                        occurrence -> {
                            if (occurrence.fundCovered().isPresent()) {
                                // Deleting a saving-up bill's payment row is un-paying it: the
                                // move back it recorded goes with it through the transfer
                                // service, as every other un-pay path takes it; a linked one is
                                // unlinked (ADR-0093, N1; the review of 93a31058, M2).
                                saveUps.getObject().undoMove(actorId, householdId, occurrence);
                                occurrence.markDue();
                                billOccurrences.saveAndFlush(occurrence);
                                return;
                            }
                            occurrence.transactionRemoved();
                            billOccurrences.saveAndFlush(occurrence);
                        });
        events.publishEvent(new LedgerRowChange.Deleting(householdId, transactionId));

        transactions.delete(transaction);
        log.info(
                "transaction deleted householdId={} transactionId={} byUserId={}",
                householdId,
                transactionId,
                actorId);
    }

    /**
     * The legs of the move back from savings that the bill payment on this row recorded (ADR-0093),
     * or none.
     */
    private List<Transaction> fundMoveLegs(UUID householdId, UUID transactionId) {
        return billOccurrences
                .findByTransaction(householdId, transactionId)
                .filter(BillOccurrence::fundMoveRecorded)
                .flatMap(BillOccurrence::fundMoveTransactionId)
                .flatMap(leg -> transactions.findByIdAndHouseholdId(leg, householdId))
                .flatMap(Transaction::transferGroupId)
                .map(group -> transactions.findTransferLegs(householdId, group))
                .orElse(List.of());
    }

    /** Payee suggestions for the entry form, scoped to the caller's household. */
    @Transactional(readOnly = true)
    public List<String> suggestPayees(UUID actorId, String typed) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        return payeeService.suggest(membership.household().id(), typed).stream()
                .map(Payee::name)
                .toList();
    }

    /**
     * The same suggestions with each payee's id (0.9.0), for a choice that opens the ledger on one
     * payee by id ({@code ?payeeId=}) rather than by name. Scoped to the caller's household.
     */
    @Transactional(readOnly = true)
    public List<Payee> payeeChoices(UUID actorId, String typed) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        return payeeService.suggest(membership.household().id(), typed);
    }

    /**
     * Ledger rows for transactions a caller in this service layer has <b>already resolved through a
     * household-scoped lookup</b> — splitting a transfer answers with its two rows in the ledger
     * shape (file-import.md rule 12). Names are resolved in one query per kind, as for a page.
     *
     * <p>Not a lookup: it takes entities, never ids, so it cannot be used to read a row the caller
     * has not already been allowed to hold.
     */
    @Transactional(readOnly = true)
    public List<TransactionView> rowsOf(UUID householdId, List<Transaction> resolved) {
        return views(householdId, resolved);
    }

    // ------------------------------------------------------------------ recorded by a plan item

    /**
     * Records the spending transaction an envelope entry or a bill payment writes in its own save
     * ("Paid with", "Paid from" — docs/features/money-flow.md).
     *
     * <p>The caller has already resolved write access to {@code household}, and this joins the
     * caller's own transaction, so the plan item and its transaction are written together or not at
     * all. The account is resolved here, through the household: an id from a request is never
     * evidence of ownership.
     *
     * @param field the request field that named the account, for the error
     * @throws NotFoundException for an account that is not this household's
     * @throws ConflictException {@code account-archived}
     * @throws InvalidRequestException {@code validation-failed} with reason {@code
     *     currency-mismatch}, when the account is not in the plan item's currency — relabelling one
     *     as the other would be a conversion at a rate nobody agreed to (ADR-0022)
     */
    @Transactional
    public Transaction recordSpending(Household household, PlannedSpending spending, String field) {
        Account account =
                requireOpenAccountIn(household, spending.accountId(), spending.spent(), field);
        Transaction transaction =
                Transaction.of(
                        account,
                        spending.date(),
                        spending.spent().negated(),
                        TransactionStatus.CLEARED);
        transaction.payTo(spending.payeeId());
        transaction.fileUnder(spending.categoryId());

        Transaction saved = transactions.saveAndFlush(transaction);
        log.info(
                "transaction recorded by a plan item householdId={} transactionId={} accountId={}",
                household.id(),
                saved.id(),
                account.id());
        return saved;
    }

    /**
     * Records the money-in transaction a paycheck marked received writes in its own save (#87),
     * under the same rules as {@link #recordSpending}: the account is re-read through the
     * household, open, and in the amount's currency.
     *
     * @param field the request field that asked for it, for the error
     */
    @Transactional
    public Transaction recordDeposit(Household household, PlannedDeposit deposit, String field) {
        Account account =
                requireOpenAccountIn(household, deposit.accountId(), deposit.received(), field);
        Transaction transaction =
                Transaction.of(
                        account, deposit.date(), deposit.received(), TransactionStatus.CLEARED);
        transaction.payTo(deposit.payeeId());

        Transaction saved = transactions.saveAndFlush(transaction);
        log.info(
                "deposit recorded by a paycheck householdId={} transactionId={} accountId={}",
                household.id(),
                saved.id(),
                account.id());
        return saved;
    }

    /**
     * Records the money-out transaction a debt payment writes in its own save (#88): {@link
     * #recordSpending}'s rules, with the account <b>re-read under its row lock</b>, so a payment
     * and the account's archiving, deletion or another write queue instead of racing.
     */
    @Transactional
    public Transaction recordSpendingLocked(
            Household household, PlannedSpending spending, String field) {
        Account account =
                requireOpenAccountIn(
                        household, spending.accountId(), spending.spent(), field, true);
        Transaction transaction =
                Transaction.of(
                        account,
                        spending.date(),
                        spending.spent().negated(),
                        TransactionStatus.CLEARED);
        transaction.payTo(spending.payeeId());
        transaction.fileUnder(spending.categoryId());
        Transaction saved = transactions.saveAndFlush(transaction);
        log.info(
                "spending recorded by a debt payment householdId={} transactionId={}"
                        + " accountId={}",
                household.id(),
                saved.id(),
                account.id());
        return saved;
    }

    /**
     * Records the money-in transaction a goal withdrawal writes in its own save (#89), with the
     * account re-read under its row lock.
     */
    @Transactional
    public Transaction recordDepositLocked(
            Household household, PlannedDeposit deposit, String field) {
        Account account =
                requireOpenAccountIn(
                        household, deposit.accountId(), deposit.received(), field, true);
        Transaction transaction =
                Transaction.of(
                        account, deposit.date(), deposit.received(), TransactionStatus.CLEARED);
        transaction.payTo(deposit.payeeId());
        Transaction saved = transactions.saveAndFlush(transaction);
        log.info(
                "deposit recorded by a goal withdrawal householdId={} transactionId={}"
                        + " accountId={}",
                household.id(),
                saved.id(),
                account.id());
        return saved;
    }

    /**
     * Keeps a transaction a plan item recorded in step with the plan item, <b>conservatively</b>:
     * the bank's or a statement close's word on a row is not the plan item's to rewrite.
     *
     * <p>Nothing is written when the amount and date already match. An amount that would change on
     * a {@code RECONCILED} row or one with an {@code external_id} (an import's bank identity, e.g.
     * after <i>Same one</i>) is refused with {@code refusal}; an unchanged amount on such a row is
     * left alone, date included.
     *
     * @param signed negative for money out, positive for money in, in the account's currency
     * @throws ConflictException {@code refusal}, or {@code transfer-leg-not-separate} for half of a
     *     transfer
     */
    @Transactional
    public void amendRecordedConservatively(
            UUID householdId,
            UUID transactionId,
            LocalDate date,
            Money signed,
            UUID payeeId,
            ErrorCode refusal) {
        Transaction transaction = require(transactionId, householdId);
        requireNotHalfOfATransfer(transaction);
        Account account = requireAccount(transaction.accountId(), householdId);
        Money corrected = Money.of(signed.amount(), account.currency());
        boolean sameAmount = transaction.amount().compareTo(corrected.amount()) == 0;
        boolean settled =
                transaction.status() == TransactionStatus.RECONCILED
                        || transaction.externalId().isPresent();
        if (sameAmount && (settled || transaction.date().equals(date))) {
            return;
        }
        splits.requireAmountKept(transaction, corrected);
        if (!sameAmount && settled) {
            throw new ConflictException(
                    refusal,
                    "this transaction is reconciled or matched to a statement; undo the record"
                            + " that wrote it first");
        }
        transaction.on(date);
        transaction.correctAmount(corrected, account.currency());
        transaction.payTo(payeeId);
        transactions.saveAndFlush(transaction);
    }

    /** The account must be the household's, not archived, and in the plan item's currency. */
    private Account requireOpenAccountIn(
            Household household, UUID accountId, Money amount, String field) {
        return requireOpenAccountIn(household, accountId, amount, field, false);
    }

    private Account requireOpenAccountIn(
            Household household, UUID accountId, Money amount, String field, boolean lock) {
        Account account =
                (lock
                                ? accounts.findByIdAndHouseholdIdForUpdate(
                                        accountId, household.id())
                                : accounts.findByIdAndHouseholdId(accountId, household.id()))
                        .orElseThrow(() -> new NotFoundException("no such account"));
        if (account.isArchived()) {
            throw new ConflictException(
                    ErrorCode.ACCOUNT_ARCHIVED,
                    "the account is archived; un-archive it to record against it");
        }
        if (!account.currency().equals(amount.currency())) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "this account is in a different currency",
                    Map.of("field", field, "reason", "currency-mismatch"));
        }
        return account;
    }

    /**
     * Keeps a deposit a paycheck recorded in step with the paycheck after it changed.
     *
     * @throws ConflictException {@code transfer-leg-not-separate} for half of a transfer
     */
    @Transactional
    public void amendRecordedDeposit(
            UUID householdId, UUID transactionId, LocalDate date, Money received, UUID payeeId) {
        Transaction transaction = require(transactionId, householdId);
        requireNotHalfOfATransfer(transaction);
        Account account = requireAccount(transaction.accountId(), householdId);
        Money corrected = Money.of(received.amount(), account.currency());
        boolean sameAmount = transaction.amount().compareTo(corrected.amount()) == 0;
        // The bank's or a statement close's word on a row is not the paycheck's to rewrite.
        boolean settled =
                transaction.status() == TransactionStatus.RECONCILED
                        || transaction.externalId().isPresent();
        if (sameAmount && (settled || transaction.date().equals(date))) {
            return;
        }
        splits.requireAmountKept(transaction, corrected);
        if (!sameAmount && settled) {
            throw new ConflictException(
                    ErrorCode.INCOME_DEPOSIT_LINKED,
                    "this deposit is reconciled or matched to a statement; undo the paycheck first");
        }
        transaction.on(date);
        transaction.correctAmount(corrected, account.currency());
        transaction.payTo(payeeId);
        transactions.saveAndFlush(transaction);
    }

    /**
     * "Same one?" with a changed amount (docs/features/bank-connections.md rule 22a): the recorded
     * row takes the bank's amount, as an edit of it would, and an envelope entry it is in follows.
     * The caller holds the row's lock and has already found nothing else holding the amount (a
     * bill, a debt payment, a goal, a paycheck, a card or a reconciled statement); these checks are
     * the same an edit makes, kept here so no caller can skip them.
     *
     * @param bankAmount signed, in the account's currency
     * @throws ConflictException {@code transfer-leg-not-separate} or {@code card-item-paid}
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void takeBankAmount(UUID householdId, Transaction transaction, Money bankAmount) {
        requireNotHalfOfATransfer(transaction);
        requireNotBalanceCorrection(transaction);
        Account account = requireAccount(transaction.accountId(), householdId);
        Money corrected = Money.of(bankAmount.amount(), account.currency());
        BigDecimal previousAmount = transaction.amount();
        if (corrected.amount().compareTo(previousAmount) == 0) {
            return;
        }
        if (corrected.amount().signum() != previousAmount.signum()) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "the bank's amount goes the other way",
                    Map.of("field", "answer"));
        }
        requireNotPaidCardItem(householdId, transaction);
        splits.requireNotADebtPaymentsMoney(transaction);
        transaction.correctAmount(corrected, account.currency());
        keepEntryInStep(
                householdId,
                transaction,
                account,
                transaction.date(),
                previousAmount,
                transaction.payeeId().orElse(null));
    }

    /**
     * Takes the transaction's row lock for the rest of the caller's database transaction, when the
     * row is this household's; an absent one is left for the caller's own answer. For a writer that
     * is about to lock a bill or an income source and must hold the transaction first, so it agrees
     * with attach and detach on the order (docs/features/bills-and-income.md, "Lock order").
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void lockRow(UUID householdId, UUID transactionId) {
        transactions.findByIdAndHouseholdIdForUpdate(transactionId, householdId);
    }

    /**
     * Whether this transaction is half of a transfer. A plan item that recorded it no longer owns
     * it alone, so it treats it as merely linked: never amended, moved or deleted from the plan.
     */
    @Transactional(readOnly = true)
    public boolean isTransferHalf(UUID householdId, UUID transactionId) {
        return require(transactionId, householdId).isTransfer();
    }

    /**
     * Keeps a transaction a plan item recorded in step with the plan item after it changed.
     *
     * @throws ConflictException {@code transfer-leg-not-separate} for half of a transfer, which the
     *     caller should have treated as merely linked ({@link #isTransferHalf}); {@code
     *     transaction-split} for a new amount on a split row, whose lines would no longer add up
     */
    @Transactional
    public void amendRecorded(
            UUID householdId, UUID transactionId, LocalDate date, Money spent, UUID payeeId) {
        Transaction transaction = require(transactionId, householdId);
        requireNotHalfOfATransfer(transaction);
        Account account = requireAccount(transaction.accountId(), householdId);
        Money corrected = Money.of(spent.amount().negate(), account.currency());
        if (transaction.isFromBank()
                && (!transaction.date().equals(date)
                        || transaction.amount().compareTo(corrected.amount()) != 0)) {
            throw new ConflictException(
                    ErrorCode.BANK_ROW_FIXED,
                    "this transaction came from the bank; its amount and date are fixed");
        }
        splits.requireAmountKept(transaction, corrected);
        transaction.on(date);
        transaction.correctAmount(corrected, account.currency());
        transaction.payTo(payeeId);
        transactions.saveAndFlush(transaction);
    }

    /**
     * Deletes a transaction a plan item recorded, because the plan item was removed or undone.
     *
     * <p>Only ever called for a link the plan item made itself.
     *
     * @throws ConflictException {@code transfer-leg-not-separate} for half of a transfer: deleting
     *     one leg would leave money that left one account and arrived nowhere
     */
    @Transactional
    public void deleteRecorded(UUID householdId, UUID transactionId) {
        Transaction transaction = require(transactionId, householdId);
        requireNotHalfOfATransfer(transaction);
        transactions.delete(transaction);
        log.info(
                "transaction deleted with its plan item householdId={} transactionId={}",
                householdId,
                transactionId);
    }

    /**
     * Deletes a transaction a plan item recorded, <b>consistently with {@link
     * #amendRecordedConservatively}</b>: a row that is {@code RECONCILED} or matched to a bank line
     * (an {@code external_id}, e.g. after <i>Same one</i>) carries the bank's word, so it is not
     * the plan item's to delete either. Undoing the plan item is refused with {@code refusal}; the
     * person deletes the transaction themselves, which says what they mean.
     *
     * @throws ConflictException {@code refusal}, or {@code transfer-leg-not-separate} for half of a
     *     transfer
     */
    @Transactional
    public void deleteRecordedUnlessSettled(
            UUID householdId, UUID transactionId, ErrorCode refusal) {
        Transaction transaction = require(transactionId, householdId);
        settledGuard.lockAndRequireNotSettled(transaction, refusal);
        deleteRecorded(householdId, transactionId);
    }

    /** The account each of these transactions is in, keyed by transaction id. One query. */
    @Transactional(readOnly = true)
    public Map<UUID, TransactionAccount> accountsOf(
            UUID householdId, Collection<UUID> transactionIds) {
        Map<UUID, TransactionAccount> byTransaction = new HashMap<>();
        if (transactionIds.isEmpty()) {
            return byTransaction;
        }
        for (TransactionAccount row : transactions.accountsOf(householdId, transactionIds)) {
            byTransaction.put(row.transactionId(), row);
        }
        return byTransaction;
    }

    // ------------------------------------------------------------------------------- internals

    /**
     * The envelope entry a transaction is in follows what changed on it, whether the transaction
     * recorded the entry ("Paid with") or was put in the envelope: the two are one purchase, and an
     * envelope that disagreed with its account would be wrong in one of them.
     *
     * <ul>
     *   <li>The date follows. Into another month, the entry moves to that month's copy of its
     *       envelope ({@link EntryPlacement#followDate}), or the save is refused.
     *   <li>The amount follows, in any month.
     *   <li>The payee follows when it changed.
     * </ul>
     *
     * @throws InvalidRequestException for an amount that is no longer money leaving the account —
     *     an envelope entry is spending, and quietly flipping it would empty the envelope
     * @throws ConflictException {@code envelope-missing-in-month}
     */
    private void keepEntryInStep(
            UUID householdId,
            Transaction transaction,
            Account account,
            LocalDate previousDate,
            BigDecimal previousAmount,
            UUID previousPayee) {
        envelopeEntries
                .findByTransaction(householdId, transaction.id())
                .ifPresent(
                        entry -> {
                            boolean amountChanged =
                                    transaction.amount().compareTo(previousAmount) != 0;
                            if (amountChanged && transaction.amount().signum() > 0) {
                                throw new InvalidRequestException(
                                        ErrorCode.VALIDATION_FAILED,
                                        "this transaction is spending from an envelope",
                                        Map.of("field", "amount"));
                            }
                            if (!transaction.date().equals(previousDate)) {
                                placement.followDate(entry, previousDate, transaction.date());
                            }
                            if (amountChanged) {
                                entry.correctAmount(
                                        Money.of(transaction.amount().negate(), account.currency()),
                                        account.currency());
                            }
                            if (!transaction.payeeId().equals(Optional.ofNullable(previousPayee))) {
                                entry.payTo(transaction.payeeId().orElse(null));
                            }
                            envelopeEntries.saveAndFlush(entry);
                        });
    }

    /**
     * Resolves a typed payee name to an id, creating the payee if the household has not used it
     * before. Blank or null is no payee at all, which is ordinary — cash out of a machine has none.
     */
    private UUID resolvePayee(Household household, String typedName) {
        if (typedName == null || typedName.isBlank()) {
            return null;
        }
        return payeeService.getOrCreate(household, typedName).id();
    }

    private Transaction require(UUID transactionId, UUID householdId) {
        return transactions
                .findByIdAndHouseholdId(transactionId, householdId)
                .orElseThrow(() -> new NotFoundException("no such transaction"));
    }

    private Account requireAccount(UUID accountId, UUID householdId) {
        if (accountId == null) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "an account is required",
                    Map.of("field", "accountId"));
        }
        return accounts.findByIdAndHouseholdId(accountId, householdId)
                .orElseThrow(() -> new NotFoundException("no such account"));
    }

    private Category requireCategory(UUID categoryId, UUID householdId) {
        return categories
                .findByIdAndHouseholdId(categoryId, householdId)
                .orElseThrow(() -> new NotFoundException("no such category"));
    }

    private UUID requireCategoryOrNull(UUID categoryId, UUID householdId) {
        return categoryId == null ? null : requireCategory(categoryId, householdId).id();
    }

    /**
     * Takes the card's row lock when the row is on a card, before anything about what paid it is
     * read. <b>Pay from</b> takes the same lock first, so an edit or a delete of an item and a
     * payment of it queue: whichever goes second sees what the first committed, rather than each
     * deciding against a picture the other is about to change. {@code V25}'s trigger holds the item
     * row as well, the backstop for any path that does not come through here.
     */
    private void holdIfCard(UUID householdId, Account account) {
        if (account.isCard()) {
            accounts.findByIdAndHouseholdIdForUpdate(account.id(), householdId);
        }
    }

    /**
     * A card item a payment paid any of keeps the amount it was paid at and stays. Undoing the
     * payment is the way back. {@code V25}'s trigger and foreign key say the same for every other
     * path.
     */
    private void requireNotPaidCardItem(UUID householdId, Transaction transaction) {
        if (!cardItems.paymentsOf(householdId, List.of(transaction.id())).isEmpty()) {
            throw new ConflictException(
                    ErrorCode.CARD_ITEM_PAID,
                    "a payment has paid this card item; undo the payment first");
        }
    }

    /**
     * Refuses a row that is one leg of a transfer.
     *
     * <p>A transfer is a pair and is edited and removed as one (ADR-0033). Acting on a single leg
     * would leave money that left one account and arrived nowhere, or a same-currency pair whose
     * two halves disagree — and the latter is invisible to every later sum.
     */
    private static void requireNotHalfOfATransfer(Transaction transaction) {
        if (transaction.isTransfer()) {
            throw new ConflictException(
                    ErrorCode.TRANSFER_LEG_NOT_SEPARATE,
                    "this is one half of a transfer; change the transfer instead");
        }
    }

    /**
     * A balance correction keeps its amount, date, payee, category and status (#133): only its note
     * can be edited, and any other field named in the request is refused, whether or not it
     * differs, so a client that sends one learns it at once. Clearing a payee or category it does
     * not have is not a change.
     */
    private static void requireOnlyNoteChanges(
            Transaction transaction, TransactionChanges changes) {
        if (!transaction.isBalanceCorrection()) {
            return;
        }
        boolean otherField =
                changes.date() != null
                        || changes.amount() != null
                        || changes.status() != null
                        || !(changes.payeeName() instanceof Change.Unchanged<String>
                                || changes.payeeName() instanceof Change.Cleared<String>)
                        || !(changes.categoryId() instanceof Change.Unchanged<UUID>
                                || changes.categoryId() instanceof Change.Cleared<UUID>)
                        || changes.splits() instanceof Change.SetTo<List<SplitLine>>
                        || changes.tags() instanceof Change.SetTo<List<String>>;
        if (otherField) {
            throw new ConflictException(
                    ErrorCode.BALANCE_CORRECTION_FIXED,
                    "a balance correction can only have its note changed; delete it and correct"
                            + " again");
        }
    }

    /**
     * On a split row the lines say where the money went (#96, rule 16): a single category, or a new
     * amount the lines no longer add up to, is refused unless the same request replaces or removes
     * the lines. {@code categoryId: null} is what the row already says, so an older client that
     * sends it with an edit of the date or the note is not refused. A request that sends lines and
     * a category together contradicts itself.
     */
    private static void requireLinesKept(
            boolean split, boolean newAmount, TransactionChanges changes) {
        boolean newLines = changes.splits() instanceof Change.SetTo<List<SplitLine>>;
        if (newLines && changes.categoryId() instanceof Change.SetTo<UUID>) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "a split transaction has no category of its own",
                    Map.of("field", "categoryId", "reason", "split"));
        }
        if (!split || newLines || changes.splits() instanceof Change.Cleared<List<SplitLine>>) {
            return;
        }
        if (changes.categoryId() instanceof Change.SetTo<UUID> || newAmount) {
            throw new ConflictException(
                    ErrorCode.TRANSACTION_SPLIT,
                    "this transaction is split; send its lines, or unsplit it, with this change");
        }
    }

    /** A correction is neither income nor spending, so no category is ever filed under it. */
    private static void requireNotBalanceCorrection(Transaction transaction) {
        if (transaction.isBalanceCorrection()) {
            throw new ConflictException(
                    ErrorCode.BALANCE_CORRECTION_FIXED,
                    "a balance correction can only have its note changed");
        }
    }

    /** See {@code AccountService.requireCurrentVersion} — the clear message, not the control. */
    private static void requireCurrentVersion(Transaction transaction, long expected) {
        if (transaction.version() != expected) {
            throw new ConflictException(
                    ErrorCode.STALE_VERSION, "the transaction changed since it was read");
        }
    }

    /**
     * Builds the views for a page, resolving account, category and payee names in <b>three queries
     * for the whole page</b> rather than three per row.
     *
     * <p>A ledger is the most-looked-at screen in the product; per-row lookups here would be the
     * N+1 that makes it feel slow with a year of history, which is exactly when somebody starts
     * relying on it.
     */
    private List<TransactionView> views(UUID householdId, List<Transaction> found) {
        if (found.isEmpty()) {
            return List.of();
        }

        Set<UUID> accountIds = new HashSet<>();
        Set<UUID> categoryIds = new HashSet<>();
        Set<UUID> payeeIds = new HashSet<>();
        for (Transaction transaction : found) {
            accountIds.add(transaction.accountId());
            transaction.categoryId().ifPresent(categoryIds::add);
            transaction.payeeId().ifPresent(payeeIds::add);
        }

        Map<UUID, Account> accountsById = new HashMap<>();
        for (Account account : accounts.findAllByHouseholdIdAndIdIn(householdId, accountIds)) {
            accountsById.put(account.id(), account);
        }
        Map<UUID, CardItemLink> cardItemsById = cardItemLinks(householdId, found, accountsById);

        Map<UUID, Category> categoriesById = new HashMap<>();
        if (!categoryIds.isEmpty()) {
            for (Category category :
                    categories.findAllByHouseholdIdAndIdIn(householdId, categoryIds)) {
                categoriesById.put(category.id(), category);
            }
            // The parents, for rendering "Bills → Utilities". One more query, not one per row.
            Set<UUID> parentIds = new HashSet<>();
            for (Category category : categoriesById.values()) {
                category.parentId()
                        .filter(id -> !categoriesById.containsKey(id))
                        .ifPresent(parentIds::add);
            }
            if (!parentIds.isEmpty()) {
                for (Category parent :
                        categories.findAllByHouseholdIdAndIdIn(householdId, parentIds)) {
                    categoriesById.put(parent.id(), parent);
                }
            }
        }

        Map<UUID, String> payeeNames = new HashMap<>();
        if (!payeeIds.isEmpty()) {
            for (Payee payee : payees.findAllByHouseholdIdAndIdIn(householdId, payeeIds)) {
                payeeNames.put(payee.id(), payee.name());
            }
        }

        // What each row fulfils: two more queries for the page, never one per row.
        List<UUID> ids = found.stream().map(Transaction::id).toList();
        Map<UUID, EnvelopeLink> envelopesById = new HashMap<>();
        for (FiledEntry filed : envelopeEntries.findFiled(householdId, ids)) {
            envelopesById.put(
                    filed.transactionId(),
                    new EnvelopeLink(
                            filed.envelopeId(),
                            filed.entryId(),
                            filed.envelopeName(),
                            YearMonth.from(filed.period())));
        }
        Map<UUID, BillLink> billsById = new HashMap<>();
        for (PayingOccurrence paying : billOccurrences.findPaying(householdId, ids)) {
            billsById.put(
                    paying.transactionId(),
                    new BillLink(paying.billId(), paying.billName(), paying.dueDate()));
        }
        Map<UUID, IncomeLink> incomeById = new HashMap<>();
        for (PayingReceipt paying : incomeReceipts.findPaying(householdId, ids)) {
            incomeById.put(
                    paying.transactionId(),
                    new IncomeLink(
                            paying.incomeSourceId(), paying.incomeSourceName(), paying.payDate()));
        }
        Map<UUID, GoalLink> goalsById = new HashMap<>();
        for (FundingContribution funding : goalContributions.findFunding(householdId, ids)) {
            goalsById.put(
                    funding.transactionId(),
                    new GoalLink(
                            funding.goalId(),
                            funding.goalName(),
                            funding.contributionId(),
                            funding.billId()));
        }

        Map<UUID, List<SplitLineRow>> linesById = splits.linesOf(householdId, ids);
        Map<UUID, List<TagView>> tagsById = tags.tagsOf(householdId, ids);
        Map<UUID, InvestmentLink> movesById = new HashMap<>();
        for (MoveLink moved : investmentMoves.findLinks(householdId, ids)) {
            movesById.put(
                    moved.transactionId(),
                    new InvestmentLink(
                            moved.assetId(),
                            moved.assetName(),
                            moved.moveId(),
                            moved.kind() == MoveKind.CONTRIBUTION,
                            moved.recordedTransaction()));
        }

        Map<UUID, TransactionView.DebtLink> debtsById = new HashMap<>();
        for (SettlingPayment settling : debtPayments.findSettling(householdId, ids)) {
            debtsById.put(
                    settling.transactionId(),
                    new TransactionView.DebtLink(
                            settling.debtId(),
                            settling.debtName(),
                            settling.paymentId(),
                            settling.recordedTransaction()));
        }

        List<TransactionView> views = new ArrayList<>(found.size());
        for (Transaction transaction : found) {
            UUID id = transaction.id();
            views.add(
                    view(
                            transaction,
                            accountsById,
                            categoriesById,
                            payeeNames,
                            new Links(
                                    envelopesById.get(id),
                                    billsById.get(id),
                                    cardItemsById.get(id),
                                    goalsById.get(id),
                                    incomeById.get(id),
                                    linesById.getOrDefault(id, List.of()),
                                    tagsById.getOrDefault(id, List.of()),
                                    movesById.get(id),
                                    debtsById.get(id))));
        }
        return views;
    }

    /**
     * Each card item among {@code found}, with what is still owed and the latest payment that paid
     * any of it: one query for the allocations and at most one for the accounts they came from.
     * {@code accountsById} gains those accounts.
     */
    private Map<UUID, CardItemLink> cardItemLinks(
            UUID householdId, List<Transaction> found, Map<UUID, Account> accountsById) {
        Map<UUID, Transaction> items = new HashMap<>();
        for (Transaction transaction : found) {
            Account account = accountsById.get(transaction.accountId());
            if (account != null && CardItems.isItem(account, transaction)) {
                items.put(transaction.id(), transaction);
            }
        }
        if (items.isEmpty()) {
            return Map.of();
        }
        Map<UUID, BigDecimal> paid = new HashMap<>();
        Map<UUID, ItemPayment> latest = new HashMap<>();
        Set<UUID> sources = new HashSet<>();
        for (ItemPayment payment : cardItems.paymentsOf(householdId, items.keySet())) {
            paid.merge(payment.itemId(), payment.amount(), BigDecimal::add);
            latest.merge(
                    payment.itemId(),
                    payment,
                    (one, other) -> other.paymentDate().isAfter(one.paymentDate()) ? other : one);
            if (!accountsById.containsKey(payment.fromAccountId())) {
                sources.add(payment.fromAccountId());
            }
        }
        if (!sources.isEmpty()) {
            for (Account source : accounts.findAllByHouseholdIdAndIdIn(householdId, sources)) {
                accountsById.put(source.id(), source);
            }
        }
        Map<UUID, CardItemLink> links = new HashMap<>();
        for (Transaction item : items.values()) {
            Account card = accountsById.get(item.accountId());
            BigDecimal owed =
                    item.amount().negate().subtract(paid.getOrDefault(item.id(), BigDecimal.ZERO));
            ItemPayment last = latest.get(item.id());
            Account source = last == null ? null : accountsById.get(last.fromAccountId());
            links.put(
                    item.id(),
                    new CardItemLink(
                            Money.of(owed, card.currency()),
                            last == null ? null : last.paymentDate(),
                            source == null ? null : source.id(),
                            source == null ? null : source.name(),
                            last == null ? null : last.transferGroupId()));
        }
        return links;
    }

    private static TransactionView view(
            Transaction transaction,
            Map<UUID, Account> accountsById,
            Map<UUID, Category> categoriesById,
            Map<UUID, String> payeeNames,
            Links links) {

        Account account = accountsById.get(transaction.accountId());
        // Unreachable through the API — fk_transactions_account guarantees the row exists and
        // belongs to this household — but this is load-bearing rather than defensive padding.
        // Deliberately breaking findLedger's household predicate makes this throw instead of
        // leaking: a transaction whose account this household cannot read is not rendered at all.
        // MoneyCrossHouseholdIT demonstrates exactly that, so do not downgrade it to a null check
        // that returns a blank row.
        if (account == null) {
            throw new IllegalStateException(
                    "transaction " + transaction.id() + " references an unreadable account");
        }

        Category category = transaction.categoryId().map(categoriesById::get).orElse(null);
        String parentName =
                category == null
                        ? null
                        : category.parentId()
                                .map(categoriesById::get)
                                .map(Category::name)
                                .orElse(null);

        return new TransactionView(
                transaction.id(),
                account.id(),
                account.name(),
                transaction.date(),
                Money.of(transaction.amount(), account.currency()),
                transaction.payeeId().orElse(null),
                transaction.payeeId().map(payeeNames::get).orElse(null),
                category == null ? null : category.id(),
                category == null ? null : category.name(),
                parentName,
                transaction.note().orElse(null),
                transaction.status(),
                transaction.transferGroupId().orElse(null),
                transaction.isTransfer(),
                links.envelope(),
                links.bill(),
                links.cardItem(),
                transaction.cardCharge().orElse(null),
                transaction.createdAt(),
                transaction.updatedAt(),
                transaction.version(),
                links.goal(),
                links.income(),
                transaction.isBalanceCorrection(),
                transaction.externalId().filter(id -> id.startsWith("sfin1:")).isPresent(),
                links.splits().stream()
                        .map(
                                line ->
                                        new TransactionView.SplitLine(
                                                line.id(),
                                                line.categoryId(),
                                                line.categoryName(),
                                                line.categoryParentName(),
                                                Money.of(line.amount(), account.currency())))
                        .toList(),
                links.tags(),
                links.investment(),
                links.debt());
    }

    /** What one row is attached to, divided into and labelled with, read in a batch per page. */
    private record Links(
            EnvelopeLink envelope,
            BillLink bill,
            CardItemLink cardItem,
            GoalLink goal,
            IncomeLink income,
            List<SplitLineRow> splits,
            List<TagView> tags,
            InvestmentLink investment,
            TransactionView.DebtLink debt) {}

    /** Every row the filter matches, on any page, when they are all in one currency. */
    private Money tagTotal(UUID householdId, LedgerFilter filter, UUID tagId, Instant newSince) {
        List<CurrencyTotal> totals =
                transactions.ledgerTotals(
                        householdId,
                        filter.accountId(),
                        filter.categoryId(),
                        filter.uncategorisedOnly(),
                        tagId,
                        filter.fromOrEarliest(),
                        filter.toOrLatest(),
                        likePattern(filter.search()),
                        filter.bankOnly(),
                        filter.handOnly(),
                        filter.payeeId(),
                        filter.newFromBankOnly(),
                        newSince);
        if (totals.size() != 1) {
            return null;
        }
        CurrencyTotal only = totals.getFirst();
        return Money.of(only.total(), Currency.getInstance(only.currency()));
    }

    /**
     * Each day on this page with every row the filter matches on that day summed, on whichever page
     * those rows fall (0.9.0): one grouped query over the page's own days, so a page costs one more
     * query however many days it spans, and a day split across two pages shows the same total on
     * both. Newest day first, as the page is. A day whose rows mix currencies has a null total.
     */
    private List<DayTotal> dayTotals(
            UUID householdId, LedgerFilter filter, List<TransactionView> views, Instant newSince) {
        if (views.isEmpty()) {
            return List.of();
        }
        Set<LocalDate> days = new TreeSet<>(Comparator.reverseOrder());
        views.forEach(view -> days.add(view.date()));
        Map<LocalDate, List<DayCurrencyTotal>> byDay = new HashMap<>();
        for (DayCurrencyTotal row :
                transactions.ledgerDayTotals(
                        householdId,
                        filter.accountId(),
                        filter.categoryId(),
                        filter.uncategorisedOnly(),
                        filter.tagId(),
                        filter.fromOrEarliest(),
                        filter.toOrLatest(),
                        likePattern(filter.search()),
                        filter.bankOnly(),
                        filter.handOnly(),
                        filter.payeeId(),
                        filter.newFromBankOnly(),
                        newSince,
                        days)) {
            byDay.computeIfAbsent(row.date(), day -> new ArrayList<>()).add(row);
        }
        List<DayTotal> totals = new ArrayList<>(days.size());
        for (LocalDate day : days) {
            List<DayCurrencyTotal> rows = byDay.getOrDefault(day, List.of());
            if (rows.size() == 1) {
                DayCurrencyTotal only = rows.getFirst();
                totals.add(
                        new DayTotal(
                                day,
                                Money.of(only.total(), Currency.getInstance(only.currency()))));
            } else {
                totals.add(new DayTotal(day, null));
            }
        }
        return List.copyOf(totals);
    }

    /**
     * The sum of this page, or null when the page mixes currencies.
     *
     * <p>Null rather than a converted figure: conversion is display-only (ADR-0022) and a
     * server-side cross-currency total would be a number the user could not check against anything.
     * A single-account ledger — the case the figure is actually for — always has one currency.
     */
    private static Money pageTotal(List<TransactionView> views) {
        if (views.isEmpty()) {
            return null;
        }
        Currency currency = views.getFirst().amount().currency();
        Money total = Money.zero(currency);
        for (TransactionView view : views) {
            if (!view.amount().currency().equals(currency)) {
                return null;
            }
            total = total.plus(view.amount());
        }
        return total;
    }

    /**
     * Turns a search term into a {@code like} pattern: escaped, lowercased, wrapped for a {@code
     * contains} match. <b>Never returns null</b> — no search at all is {@code "%"}, which matches
     * every row.
     *
     * <p>Both halves of that are forced by the database rather than chosen. The lowercasing is here
     * because {@code lower(:search)} in JPQL made PostgreSQL resolve {@code lower(bytea)} on a null
     * bind; the match-all is here because a null parameter appearing only inside a {@code like} has
     * no type at all and the server refuses the statement outright. {@code TransactionRepository}
     * carries the full account. The query lowercases the column, this lowercases the pattern, and
     * the two have to stay in step.
     */
    private static String likePattern(String search) {
        if (search == null || search.isBlank()) {
            return "%";
        }
        String escaped =
                search.strip().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return ("%" + escaped + "%").toLowerCase(Locale.ROOT);
    }

    private static TransactionStatus status(String name) {
        if (name == null) {
            // Somebody typing a transaction watched it happen; they are the authority on that.
            return TransactionStatus.CLEARED;
        }
        try {
            return TransactionStatus.valueOf(name.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "unknown transaction status",
                    Map.of("field", "status"));
        }
    }

    /** See {@link AmountText}: the shape and precision rules live there, once. */
    private static Money money(String text, Currency currency) {
        return AmountText.parse(text, currency, AmountText.Sign.NON_ZERO, "amount");
    }
}
