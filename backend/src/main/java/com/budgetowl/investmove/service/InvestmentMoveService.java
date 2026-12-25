package com.budgetowl.investmove.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.domain.AssetValue;
import com.budgetowl.asset.domain.InvestmentBook;
import com.budgetowl.asset.persistence.AssetRepository;
import com.budgetowl.asset.persistence.AssetValueRepository;
import com.budgetowl.asset.service.AssetValuer;
import com.budgetowl.asset.service.AssetValuesChanged;
import com.budgetowl.asset.service.InvestmentBooks;
import com.budgetowl.asset.service.MetalHistoryRange;
import com.budgetowl.bankmatch.service.BankRows;
import com.budgetowl.common.AmountText;
import com.budgetowl.common.CalendarRange;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.HouseholdDay;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.investmove.domain.FiledBy;
import com.budgetowl.investmove.domain.InvestmentMove;
import com.budgetowl.investmove.domain.MoneyMoved;
import com.budgetowl.investmove.domain.MoveKind;
import com.budgetowl.investmove.domain.ValueRule;
import com.budgetowl.investmove.persistence.InvestmentMoveRepository;
import com.budgetowl.investmove.persistence.MoveLocks;
import com.budgetowl.investmove.persistence.MoveRow;
import com.budgetowl.investmove.persistence.MovedAmount;
import com.budgetowl.payee.service.PayeeService;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transaction.service.LedgerRowChange;
import com.budgetowl.transaction.service.PlannedDeposit;
import com.budgetowl.transaction.service.PlannedSpending;
import com.budgetowl.transaction.service.SettledTransactionGuard;
import com.budgetowl.transaction.service.TransactionService;
import com.budgetowl.transaction.service.TransactionSplits;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Money moved between an account and an investment, both ways (#161, ADR-0079,
 * docs/features/assets.md "Money in and out").
 *
 * <p><b>From a row</b>: "This went to an investment" on money that left an account, or "This came
 * from an investment" on money that arrived, files the row. It is then neither spending nor income
 * and needs no category. <b>From the investment</b>: Add money and Take money out write the
 * account's row as well, in the same save, and own it (CLAUDE.md rule 13, ADR-0045): undo deletes
 * that row, and only that. With a bank match token the bank's row is used instead (rule 30) and
 * undo leaves it.
 *
 * <p><b>The value stays honest</b> ({@link ValueRule}): a bank-valued investment's value is the
 * bank's, so a move changes nothing; one typed by hand gets a value entry; one valued from its
 * holdings moves its cash line.
 *
 * <p><b>Lock order</b>: the investment, then the account, then the row; the order a sale already
 * uses (ADR-0071). The ledger tells this service before it takes an edit's locks ({@link
 * LedgerRowChange}). A rule on sync or import already holds its accounts, so it only takes an
 * investment that is free at once ({@link MoveLocks}) and otherwise leaves the row for a person.
 *
 * <p>The household comes from the caller's verified membership and every id is resolved through it;
 * the role is checked before anything is looked up. <b>Nothing here logs an amount, a name or a
 * date</b>; audit lines carry ids.
 */
@Service
public class InvestmentMoveService {

    /** How far apart, in days, a typed movement and the bank's row of it may be (rule 30's). */
    static final int BANK_DAYS = 3;

    /** How many moves the investment lists. */
    public static final int LISTED = 50;

    private static final Logger log = LoggerFactory.getLogger(InvestmentMoveService.class);

    private final MembershipService memberships;
    private final AssetRepository assets;
    private final AccountRepository accounts;
    private final TransactionRepository transactions;
    private final TransactionService ledger;
    private final InvestmentMoveRepository moves;
    private final MoveValues values;
    private final MoveLocks locks;
    private final BankRows bankRows;
    private final PayeeService payees;
    private final AssetValueRepository assetValues;
    private final InvestmentBooks books;
    private final TransactionSplits splits;
    private final Clock clock;

    public InvestmentMoveService(
            MembershipService memberships,
            AssetRepository assets,
            AccountRepository accounts,
            TransactionRepository transactions,
            TransactionService ledger,
            InvestmentMoveRepository moves,
            MoveValues values,
            MoveLocks locks,
            BankRows bankRows,
            PayeeService payees,
            AssetValueRepository assetValues,
            InvestmentBooks books,
            TransactionSplits splits,
            Clock clock) {
        this.memberships = memberships;
        this.assets = assets;
        this.accounts = accounts;
        this.transactions = transactions;
        this.ledger = ledger;
        this.moves = moves;
        this.values = values;
        this.locks = locks;
        this.bankRows = bankRows;
        this.payees = payees;
        this.assetValues = assetValues;
        this.books = books;
        this.splits = splits;
        this.clock = clock;
    }

    /**
     * Add money or Take money out, as a request states it. The amount is the wire's string.
     *
     * @param bankMatchToken the bank's row of this money, from {@code POST /api/bank-candidates}
     */
    public record NewMove(
            MoveKind kind,
            UUID accountId,
            String amount,
            LocalDate date,
            String note,
            String bankMatchToken) {

        @Override
        public String toString() {
            return "NewMove[" + kind + "]";
        }
    }

    /**
     * One move.
     *
     * @param amount the money, positive, in the investment's currency
     * @param valueRule what it did to the value
     * @param valueChanged whether it changed the value (it owns a value or cash entry)
     */
    public record MoveView(
            UUID id,
            UUID assetId,
            UUID transactionId,
            MoveKind kind,
            LocalDate date,
            Money amount,
            UUID accountId,
            String accountName,
            boolean recordedTransaction,
            FiledBy filedBy,
            boolean fromBank,
            ValueRule valueRule,
            boolean valueChanged) {

        @Override
        public String toString() {
            return "MoveView[id=" + id + "]";
        }
    }

    /**
     * What an investment shows for a range: the money moved, and what it grew by, worked out.
     *
     * @param from the range's first day; money moved on it is inside {@code valueAtStart}
     * @param to the last day counted: the value's own day for an investment valued by an entry
     * @param growth null when there is no value at one end
     */
    public record MovesView(
            UUID assetId,
            String range,
            LocalDate from,
            LocalDate to,
            Money putIn,
            Money takenOut,
            Money valueAtStart,
            Money valueAtEnd,
            Money growth,
            ValueRule valueRule,
            List<MoveView> moves,
            long count) {

        @Override
        public String toString() {
            return "MovesView[assetId=" + assetId + "]";
        }
    }

    // ------------------------------------------------------------------------------ from a row

    /**
     * Files a row already in the ledger as money moved to (money out) or from (money in) an
     * investment. Filing it again to the same investment answers as the first time did.
     *
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException for a row or investment that is not this household's
     * @throws ConflictException {@code transaction-already-planned} when something else owns the
     *     row or it is filed elsewhere; {@code transfer-leg-not-separate} for half of a transfer;
     *     {@code balance-correction-fixed}; {@code asset-already-sold}
     * @throws InvalidRequestException {@code validation-failed} with reason {@code
     *     currency-mismatch}, or the cash line's {@code investment-quantity-negative}
     */
    @Transactional
    public MoveView file(UUID actorId, UUID transactionId, UUID assetId) {
        Household household = memberships.requireWriteAccess(actorId).household();
        UUID householdId = household.id();
        Asset investment = lockInvestment(householdId, assetId);
        Transaction row =
                transactions
                        .findByIdAndHouseholdIdForUpdate(transactionId, householdId)
                        .orElseThrow(() -> new NotFoundException("no such transaction"));
        Optional<InvestmentMove> existing =
                moves.findByHouseholdIdAndTransactionId(householdId, row.id());
        if (existing.isPresent()) {
            if (existing.get().assetId().equals(investment.id())) {
                return view(investment, existing.get(), row);
            }
            throw alreadyPlanned("this row is already money moved to another investment");
        }
        requireFileable(householdId, investment, row, "assetId");
        InvestmentMove move =
                moves.saveAndFlush(
                        InvestmentMove.filed(
                                householdId,
                                investment.id(),
                                row.id(),
                                MoveKind.of(row.amount()),
                                actorId));
        values.apply(investment, move, row);
        log.info(
                "row filed as money moved householdId={} assetId={} moveId={} transactionId={}"
                        + " byUserId={}",
                householdId,
                investment.id(),
                move.id(),
                row.id(),
                actorId);
        return view(investment, move, row);
    }

    /**
     * Takes a row out of money moved: "Not an investment move" from the row. A row the move wrote
     * goes with it, as from the investment.
     *
     * @throws NotFoundException when the row is not filed
     */
    @Transactional
    public void unfile(UUID actorId, UUID transactionId) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        InvestmentMove move =
                moves.findByHouseholdIdAndTransactionId(householdId, transactionId)
                        .orElseThrow(() -> new NotFoundException("no such move"));
        undo(householdId, move.assetId(), move.id(), actorId);
    }

    // ------------------------------------------------------------------------ from the investment

    /**
     * Add money (a contribution from {@code accountId}) or Take money out (a withdrawal into it):
     * the account's row and the move together, or the bank's row with a token.
     *
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException for an investment or account that is not this household's
     * @throws ConflictException {@code account-archived}, {@code asset-already-sold}, {@code
     *     bank-match-stale}, {@code investment-move-already-filed}
     * @throws InvalidRequestException {@code validation-failed} naming the field (with reason
     *     {@code currency-mismatch} for the account), or {@code investment-quantity-negative}
     */
    @Transactional
    public MoveView record(UUID actorId, UUID assetId, NewMove requested) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        UUID householdId = household.id();
        if (requested.kind() == null) {
            throw invalid("kind is required", "kind");
        }
        if (requested.accountId() == null) {
            throw invalid("accountId is required", "accountId");
        }
        LocalDate date = requireDate(requested.date());
        // The investment, then the account, then the row (ADR-0079).
        Asset investment = lockInvestment(householdId, assetId);
        requireNotSold(investment);
        Account account =
                accounts.findByIdAndHouseholdIdForUpdate(requested.accountId(), householdId)
                        .orElseThrow(() -> new NotFoundException("no such account"));
        if (account.isArchived()) {
            throw new ConflictException(
                    ErrorCode.ACCOUNT_ARCHIVED,
                    "the account is archived; un-archive it to record against it");
        }
        if (!account.currency().equals(investment.currency())) {
            throw currencyMismatch("accountId");
        }
        Money amount =
                AmountText.parse(
                        requested.amount(),
                        investment.currency(),
                        AmountText.Sign.POSITIVE,
                        "amount");
        BigDecimal signed =
                requested.kind() == MoveKind.CONTRIBUTION
                        ? amount.amount().negate()
                        : amount.amount();

        String token = requested.bankMatchToken();
        if (token != null) {
            MoveView repeat = alreadyFiledWith(householdId, investment, account, signed, token);
            if (repeat != null) {
                return repeat;
            }
            Transaction row = bankRows.claimOne(householdId, token, account.id(), signed, date);
            requireFileable(householdId, investment, row, "bankMatchToken");
            InvestmentMove move =
                    moves.saveAndFlush(
                            InvestmentMove.filed(
                                    householdId,
                                    investment.id(),
                                    row.id(),
                                    requested.kind(),
                                    actorId));
            values.apply(investment, move, row);
            logRecorded(householdId, investment, move, actorId);
            return view(investment, move, row);
        }

        // The bank's row of this money, already filed here (by a rule, say), is the same money.
        List<InvestmentMove> filed =
                moves.findBankRowsFiled(
                        householdId,
                        investment.id(),
                        account.id(),
                        signed,
                        date.minusDays(BANK_DAYS),
                        date.plusDays(BANK_DAYS));
        if (!filed.isEmpty()) {
            Transaction bankRow =
                    transactions
                            .findByIdAndHouseholdId(filed.getFirst().transactionId(), householdId)
                            .orElseThrow();
            throw new ConflictException(
                    ErrorCode.INVESTMENT_MOVE_ALREADY_FILED,
                    "the bank's row of this money is already filed to this investment",
                    Map.of("date", bankRow.date().toString()));
        }

        UUID payeeId = payees.getOrCreate(household, investment.name()).id();
        Transaction row =
                requested.kind() == MoveKind.CONTRIBUTION
                        ? ledger.recordSpendingLocked(
                                household,
                                new PlannedSpending(account.id(), date, amount, payeeId, null),
                                "accountId")
                        : ledger.recordDepositLocked(
                                household,
                                new PlannedDeposit(account.id(), date, amount, payeeId),
                                "accountId");
        if (requested.note() != null && !requested.note().isBlank()) {
            row.annotate(requested.note());
            row = transactions.saveAndFlush(row);
        }
        InvestmentMove move =
                moves.saveAndFlush(
                        InvestmentMove.recorded(
                                householdId, investment.id(), row.id(), requested.kind(), actorId));
        values.apply(investment, move, row);
        logRecorded(householdId, investment, move, actorId);
        return view(investment, move, row);
    }

    /**
     * Undoes a move from the investment. A row it wrote is deleted with it, unless the bank or a
     * statement has had its say in that row ({@code investment-move-settled}; nothing changes: the
     * person deletes the row from the ledger). A row it only filed stays, needing a category again.
     * What it did to the value goes with it.
     *
     * @throws NotFoundException for a move that is not this household's investment's
     */
    @Transactional
    public void undo(UUID actorId, UUID assetId, UUID moveId) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        undo(householdId, assetId, moveId, actorId);
    }

    private void undo(UUID householdId, UUID assetId, UUID moveId, UUID actorId) {
        Asset investment = lockInvestment(householdId, assetId);
        InvestmentMove seen =
                moves.findByIdAndHouseholdIdAndAssetId(moveId, householdId, investment.id())
                        .orElseThrow(() -> new NotFoundException("no such move"));
        Transaction peek =
                transactions
                        .findByIdAndHouseholdId(seen.transactionId(), householdId)
                        .orElseThrow(() -> new NotFoundException("no such move"));
        // The account before the row, as every writer of a row takes them.
        accounts.findByIdAndHouseholdIdForUpdate(peek.accountId(), householdId);
        Transaction row =
                transactions
                        .findByIdAndHouseholdIdForUpdate(peek.id(), householdId)
                        .orElseThrow(() -> new NotFoundException("no such move"));
        InvestmentMove move =
                moves.findByIdAndHouseholdIdAndAssetId(moveId, householdId, investment.id())
                        .filter(held -> held.transactionId().equals(row.id()))
                        .orElseThrow(() -> new NotFoundException("no such move"));
        boolean deleteRow = move.recordedTransaction() && !row.isTransfer();
        if (deleteRow && SettledTransactionGuard.isSettled(row)) {
            throw new ConflictException(
                    ErrorCode.INVESTMENT_MOVE_SETTLED,
                    "this move's row is reconciled or matched to a statement; delete it from the"
                            + " ledger yourself");
        }
        values.remove(investment, move);
        if (moves.deleteByIdAndHouseholdId(move.id(), householdId) != 1) {
            throw new NotFoundException("no such move");
        }
        if (deleteRow) {
            ledger.deleteRecorded(householdId, row.id());
        }
        log.info(
                "money moved undone householdId={} assetId={} moveId={} rowDeleted={} byUserId={}",
                householdId,
                investment.id(),
                moveId,
                deleteRow,
                actorId);
    }

    /**
     * The investment's money in and out over a range, and what it grew by. Any member may read it.
     *
     * @param rangeText {@code 1w}, {@code 1m} (the default), {@code 3m}, {@code 1y} or {@code all}
     */
    @Transactional(readOnly = true)
    public MovesView moves(UUID actorId, UUID assetId, String rangeText) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        Asset investment =
                assets.findByIdAndHouseholdId(assetId, householdId)
                        .filter(asset -> asset.kind() == AssetKind.INVESTMENT)
                        .orElseThrow(() -> new NotFoundException("no such investment"));
        MetalHistoryRange range = MetalHistoryRange.parse(rangeText == null ? "1m" : rangeText);
        LocalDate today = LocalDate.now(clock);
        List<AssetValue> entries = assetValues.findAllOrdered(householdId, investment.id());
        Map<UUID, InvestmentBook> bookOf =
                investment.isValuedFromHoldings()
                        ? books.load(householdId, List.of(investment)).books()
                        : Map.of();
        InvestmentBook book = bookOf.get(investment.id());

        // The last day counted: an investment worth a value entry is worth it as of its own day,
        // so money moved after the bank's last figure is not yet in it, and not counted.
        LocalDate to = today;
        if (book == null || !book.startedBy(today.plusDays(1))) {
            LocalDate latest = entries.isEmpty() ? null : entries.getLast().valueAsOf();
            if (latest != null && latest.isBefore(today)) {
                to = latest;
            }
        }
        LocalDate first = firstValued(entries, book);
        LocalDate from;
        if (range == MetalHistoryRange.ALL) {
            from = first == null ? to : first;
        } else {
            from =
                    LocalDate.ofInstant(
                            range.from(clock.instant(), clock.getZone()), clock.getZone());
            if (first != null && first.isAfter(from)) {
                from = first;
            }
        }
        if (from.isAfter(to)) {
            from = to;
        }
        Map<UUID, List<AssetValue>> manual = Map.of(investment.id(), entries);
        Money start = AssetValuer.valueOn(investment, from, manual, Map.of(), Map.of(), bookOf);
        Money end = AssetValuer.valueOn(investment, to, manual, Map.of(), Map.of(), bookOf);

        List<MoneyMoved.Move> moved = new ArrayList<>();
        for (MovedAmount amount : moves.findAmounts(householdId, investment.id(), to)) {
            moved.add(new MoneyMoved.Move(amount.date(), amount.amount()));
        }
        MoneyMoved.Summary summary =
                MoneyMoved.over(
                        from,
                        to,
                        start == null ? null : start.amount(),
                        end == null ? null : end.amount(),
                        moved);
        ValueRule rule = values.ruleFor(investment);
        List<MoveView> listed = new ArrayList<>();
        for (MoveRow row :
                moves.findRows(householdId, investment.id(), PageRequest.of(0, LISTED))) {
            listed.add(view(investment, row, rule));
        }
        return new MovesView(
                investment.id(),
                range.text(),
                from,
                to,
                Money.of(summary.putIn(), investment.currency()),
                Money.of(summary.takenOut(), investment.currency()),
                start,
                end,
                summary.growth() == null ? null : Money.of(summary.growth(), investment.currency()),
                rule,
                List.copyOf(listed),
                moves.countByHouseholdIdAndAssetId(householdId, investment.id()));
    }

    // --------------------------------------------------------------------------------- rules

    /**
     * A rule files a new or past row as money moved (#97's rules, #161). Never refuses: a row it
     * cannot file here (another currency, the investment sold or busy, a withdrawal the cash line
     * cannot cover, something else owns it) is left as it is, for a person.
     *
     * @param ruleRunId the Apply to past rows run; null on import or sync
     * @param wait whether to wait for the investment's lock: only when the caller holds no account
     *     lock (Apply to past rows takes it first)
     * @return whether it filed the row
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean fileByRule(
            UUID householdId, UUID assetId, Transaction row, UUID ruleRunId, boolean wait) {
        if (!wait && !locks.tryLockInvestment(householdId, assetId)) {
            return false;
        }
        Optional<Asset> found = heldForRule(householdId, assetId);
        if (found.isEmpty() || !fileable(householdId, found.get(), row)) {
            return false;
        }
        Asset investment = found.get();
        InvestmentMove move =
                moves.saveAndFlush(
                        InvestmentMove.byRule(
                                householdId,
                                investment.id(),
                                row.id(),
                                MoveKind.of(row.amount()),
                                ruleRunId));
        values.apply(investment, move, row);
        log.info(
                "row filed as money moved by a rule householdId={} assetId={} moveId={}"
                        + " transactionId={}",
                householdId,
                investment.id(),
                move.id(),
                row.id());
        return true;
    }

    /**
     * Apply to past rows: the investment its rule names, locked before any row (ADR-0079's order),
     * or false when it is not one the household can still move money to.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean holdForRule(UUID householdId, UUID assetId) {
        return assets.findByIdAndHouseholdIdForUpdate(assetId, householdId)
                .filter(asset -> asset.kind() == AssetKind.INVESTMENT)
                .filter(asset -> asset.soldOn().isEmpty())
                .isPresent();
    }

    /** Whether a rule could file this row to this investment now. Writes nothing. */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean fileableByRule(UUID householdId, UUID assetId, Transaction row) {
        Optional<Asset> found = heldForRule(householdId, assetId);
        return found.isPresent() && fileable(householdId, found.get(), row);
    }

    /** Whether this row is money moved to or from an investment. */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean isFiled(UUID householdId, UUID transactionId) {
        return moves.existsByHouseholdIdAndTransactionId(householdId, transactionId);
    }

    private Optional<Asset> heldForRule(UUID householdId, UUID assetId) {
        return assets.findByIdAndHouseholdId(assetId, householdId)
                .filter(asset -> asset.kind() == AssetKind.INVESTMENT)
                .filter(asset -> asset.soldOn().isEmpty());
    }

    /** {@link #requireFileable}'s rules, as a question: a rule never forces a row. */
    private boolean fileable(UUID householdId, Asset investment, Transaction row) {
        if (row.amount().signum() == 0
                || row.isTransfer()
                || row.isBalanceCorrection()
                || row.cardPaymentGroupId().isPresent()
                // A split row (#96) is several categories' spending, never one move as a whole.
                || splits.isSplit(row)) {
            return false;
        }
        Optional<Account> account = accounts.findByIdAndHouseholdId(row.accountId(), householdId);
        return account.isPresent()
                && account.get().currency().equals(investment.currency())
                && !moves.existsByHouseholdIdAndTransactionId(householdId, row.id())
                && moves.countOwnedElsewhere(householdId, row.id()) == 0
                && values.canApply(investment, row);
    }

    /**
     * An Apply to past rows run's undo: takes back each move it filed that is still there, with
     * what it did to the value. Rows stay.
     *
     * @return how many it took back
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int undoRuleRun(UUID householdId, UUID runId) {
        List<InvestmentMove> filed = moves.findAllByHouseholdIdAndRuleRunId(householdId, runId);
        int undone = 0;
        for (UUID assetId : new TreeSet<>(filed.stream().map(InvestmentMove::assetId).toList())) {
            Asset investment = lockInvestment(householdId, assetId);
            for (InvestmentMove move : filed) {
                if (move.assetId().equals(assetId)) {
                    values.remove(investment, move);
                    undone += moves.deleteByIdAndHouseholdId(move.id(), householdId);
                }
            }
        }
        return undone;
    }

    /**
     * An import's undo, before it touches any account: the investments its rows are filed to,
     * locked in id order, so the undo takes them in the order every other writer does (ADR-0079).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void holdForImportUndo(UUID householdId, UUID batchId) {
        for (UUID assetId : new TreeSet<>(moves.findAssetIdsFiledFromBatch(householdId, batchId))) {
            lockInvestment(householdId, assetId);
        }
    }

    /**
     * Before rows are removed in bulk (an import's undo), what their moves did to the value goes
     * first; the moves go with the rows. Investments are locked in id order.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void beforeRowsRemoved(UUID householdId, Collection<UUID> transactionIds) {
        if (transactionIds.isEmpty()) {
            return;
        }
        List<InvestmentMove> filed =
                moves.findAllByHouseholdIdAndTransactionIdIn(householdId, transactionIds);
        for (UUID assetId : new TreeSet<>(filed.stream().map(InvestmentMove::assetId).toList())) {
            Asset investment = lockInvestment(householdId, assetId);
            for (InvestmentMove move : filed) {
                if (move.assetId().equals(assetId)) {
                    values.remove(investment, move);
                }
            }
        }
    }

    // ----------------------------------------------------------------------- the ledger's edits
    /**
     * "Same one?" answered for a recorded row: its investment, if the row is filed, before the
     * answer takes the account (ADR-0079).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void holdForRow(UUID householdId, UUID transactionId) {
        moves.findByHouseholdIdAndTransactionId(householdId, transactionId)
                .ifPresent(move -> lockInvestment(householdId, move.assetId()));
    }

    /**
     * A filed row took the bank's date ("Same one"): what its move did to the value is written
     * again on the row's new day. The caller took the investment with {@link #holdForRow}.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void followBankDate(UUID householdId, Transaction row) {
        Optional<InvestmentMove> filed =
                moves.findByHouseholdIdAndTransactionId(householdId, row.id());
        if (filed.isEmpty()
                || (filed.get().valueEntryId().isEmpty() && filed.get().cashEntryId().isEmpty())) {
            return;
        }
        InvestmentMove move = filed.get();
        Asset investment = holdWithoutWaiting(householdId, move.assetId());
        values.remove(investment, move);
        values.apply(investment, move, row);
    }

    /** An edit or delete of a filed row: the investment first, before the row's account. */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void on(LedgerRowChange.Touching touching) {
        moves.findByHouseholdIdAndTransactionId(touching.householdId(), touching.transactionId())
                .ifPresent(move -> lockInvestment(touching.householdId(), move.assetId()));
    }

    /**
     * A filed row keeps its direction (it would otherwise be spending filed as a contribution), and
     * what its move did to the value follows its new amount and date.
     *
     * @throws InvalidRequestException {@code validation-failed}, reason {@code
     *     investment-move-direction}
     */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void on(LedgerRowChange.Amended amended) {
        Optional<InvestmentMove> filed =
                moves.findByHouseholdIdAndTransactionId(
                        amended.householdId(), amended.transactionId());
        if (filed.isEmpty()) {
            return;
        }
        InvestmentMove move = filed.get();
        Transaction row = amended.row();
        if (!move.kind().fits(row.amount())) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "this row is money moved to or from an investment; take it out of that first",
                    Map.of("field", "amount", "reason", "investment-move-direction"));
        }
        boolean moved =
                row.amount().compareTo(amended.previousAmount()) != 0
                        || !row.date().equals(amended.previousDate());
        if (!moved || (move.valueEntryId().isEmpty() && move.cashEntryId().isEmpty())) {
            return;
        }
        Asset investment = holdWithoutWaiting(amended.householdId(), move.assetId());
        values.remove(investment, move);
        values.apply(investment, move, row);
    }

    /** A filed row deleted from the ledger takes its move, and what the move did to the value. */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void on(LedgerRowChange.Deleting deleting) {
        moves.findByHouseholdIdAndTransactionId(deleting.householdId(), deleting.transactionId())
                .ifPresent(
                        move -> {
                            Asset investment =
                                    holdWithoutWaiting(deleting.householdId(), move.assetId());
                            values.remove(investment, move);
                            moves.deleteByIdAndHouseholdId(move.id(), deleting.householdId());
                        });
    }

    /**
     * A typed value added, replaced or deleted before a move's entry: the move entries after it
     * build on it, so they are worked out again (a backdated typed value is not masked by them).
     * The writer holds the asset's row lock.
     */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void on(AssetValuesChanged changed) {
        if (moves.findValueEntries(changed.householdId(), changed.assetId()).isEmpty()) {
            return;
        }
        values.rebuild(lockInvestment(changed.householdId(), changed.assetId()), Map.of());
    }

    // ------------------------------------------------------------------------------ internals

    /**
     * The investment of a row the ledger is editing or deleting, while the ledger may already hold
     * the row's account. {@link #on(LedgerRowChange.Touching)} took it before the account when the
     * row was filed then, so this is normally the caller's own lock again. A row filed since, by a
     * move whose writer holds the investment and waits for the account, must not be waited for:
     * that is the two locks in the other order. So no waiting, and the edit is asked again.
     *
     * @throws ConflictException {@code stale-version} when another writer holds the investment
     */
    private Asset holdWithoutWaiting(UUID householdId, UUID assetId) {
        if (!locks.tryLockInvestment(householdId, assetId)) {
            throw new ConflictException(
                    ErrorCode.STALE_VERSION,
                    "this row was just filed as money moved; read it again and retry");
        }
        return lockInvestment(householdId, assetId);
    }

    private Asset lockInvestment(UUID householdId, UUID assetId) {
        return assets.findByIdAndHouseholdIdForUpdate(assetId, householdId)
                .filter(asset -> asset.kind() == AssetKind.INVESTMENT)
                .orElseThrow(() -> new NotFoundException("no such investment"));
    }

    /** Everything a row must be to be filed here, checked with the row's lock held. */
    private void requireFileable(
            UUID householdId, Asset investment, Transaction row, String field) {
        requireNotSold(investment);
        if (row.isTransfer()) {
            throw new ConflictException(
                    ErrorCode.TRANSFER_LEG_NOT_SEPARATE,
                    "half of a transfer is already money moved between two accounts");
        }
        if (row.isBalanceCorrection()) {
            throw new ConflictException(
                    ErrorCode.BALANCE_CORRECTION_FIXED,
                    "a balance correction is neither income nor spending");
        }
        if (row.amount().signum() == 0) {
            throw invalid("a row of nothing moved nothing", "transactionId");
        }
        // A split row (#96) is several categories' spending; filed whole it would count twice.
        splits.requireNotSplit(row);
        Account account =
                accounts.findByIdAndHouseholdId(row.accountId(), householdId)
                        .orElseThrow(() -> new NotFoundException("no such transaction"));
        if (!account.currency().equals(investment.currency())) {
            throw currencyMismatch(field);
        }
        if (moves.existsByHouseholdIdAndTransactionId(householdId, row.id())
                || moves.countOwnedElsewhere(householdId, row.id()) > 0) {
            throw alreadyPlanned("something in the plan already owns this row");
        }
    }

    private static void requireNotSold(Asset investment) {
        if (investment.soldOn().isPresent()) {
            throw new ConflictException(
                    ErrorCode.ASSET_ALREADY_SOLD, "this investment is sold; money moves no more");
        }
    }

    /**
     * A repeat of a request that already used this token's row (a lost response): the move that
     * holds it, here, for this account and amount, answered as before. Null otherwise.
     */
    private MoveView alreadyFiledWith(
            UUID householdId, Asset investment, Account account, BigDecimal signed, String token) {
        Transaction named = bankRows.lockNamed(householdId, List.of(token)).getFirst();
        return moves.findByHouseholdIdAndTransactionId(householdId, named.id())
                .filter(held -> held.assetId().equals(investment.id()))
                .filter(held -> !held.recordedTransaction())
                .filter(held -> named.accountId().equals(account.id()))
                .filter(held -> named.amount().compareTo(signed) == 0)
                .map(held -> view(investment, held, named))
                .orElse(null);
    }

    /** No later than today, the latest date anywhere on Earth now, as a sale; not before 1900. */
    private LocalDate requireDate(LocalDate date) {
        if (date == null) {
            throw invalid("date is required", "date");
        }
        if (date.isAfter(HouseholdDay.latestToday(clock.instant()))) {
            throw invalid("money moved is recorded once it has moved", "date");
        }
        return CalendarRange.within(date, "date");
    }

    /** The first day the investment had a value: its first entry, or its first holding. */
    private static LocalDate firstValued(List<AssetValue> entries, InvestmentBook book) {
        LocalDate first = entries.isEmpty() ? null : entries.getFirst().valueAsOf();
        if (book != null) {
            Optional<LocalDate> held = book.firstEntryDate();
            if (held.isPresent() && (first == null || held.get().isBefore(first))) {
                first = held.get();
            }
        }
        return first;
    }

    private MoveView view(Asset investment, InvestmentMove move, Transaction row) {
        Account account =
                accounts.findByIdAndHouseholdId(row.accountId(), move.householdId()).orElseThrow();
        return new MoveView(
                move.id(),
                investment.id(),
                row.id(),
                move.kind(),
                row.date(),
                Money.of(row.amount().abs(), investment.currency()),
                account.id(),
                account.name(),
                move.recordedTransaction(),
                move.filedBy(),
                row.isFromBank(),
                values.ruleFor(investment),
                move.valueEntryId().isPresent() || move.cashEntryId().isPresent());
    }

    private static MoveView view(Asset investment, MoveRow row, ValueRule rule) {
        return new MoveView(
                row.id(),
                investment.id(),
                row.transactionId(),
                row.kind(),
                row.date(),
                Money.of(row.amount().abs(), investment.currency()),
                row.accountId(),
                row.accountName(),
                row.recordedTransaction(),
                row.filedBy(),
                row.externalId() != null && row.externalId().startsWith("sfin1:"),
                rule,
                row.valueEntryId() != null || row.cashEntryId() != null);
    }

    private static void logRecorded(
            UUID householdId, Asset investment, InvestmentMove move, UUID actorId) {
        log.info(
                "money moved recorded householdId={} assetId={} moveId={} transactionId={}"
                        + " recordedRow={} byUserId={}",
                householdId,
                investment.id(),
                move.id(),
                move.transactionId(),
                move.recordedTransaction(),
                actorId);
    }

    private static ConflictException alreadyPlanned(String detail) {
        return new ConflictException(ErrorCode.TRANSACTION_ALREADY_PLANNED, detail);
    }

    private static InvalidRequestException currencyMismatch(String field) {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED,
                "the investment is in another currency",
                Map.of("field", field, "reason", "currency-mismatch"));
    }

    private static InvalidRequestException invalid(String detail, String field) {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED, detail, Map.of("field", field));
    }
}
