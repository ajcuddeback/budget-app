package com.budgetowl.card.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bankmatch.service.BankRows;
import com.budgetowl.card.domain.CardCashBack;
import com.budgetowl.card.persistence.CardCashBackRepository;
import com.budgetowl.card.persistence.CashBackRow;
import com.budgetowl.card.persistence.CashBackTotal;
import com.budgetowl.category.domain.Category;
import com.budgetowl.category.domain.CategoryKind;
import com.budgetowl.category.persistence.CategoryRepository;
import com.budgetowl.category.service.CategoryService;
import com.budgetowl.common.AmountText;
import com.budgetowl.common.CalendarRange;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.domain.TransactionStatus;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transaction.service.SettledTransactionGuard;
import com.budgetowl.transaction.service.TransactionService;
import com.budgetowl.transaction.service.TransactionSplits;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Currency;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * <b>Record cash back</b> on a credit card (docs/features/money-flow.md, "Cash back", #148).
 *
 * <p>Cash back is money in: a credit on the card (it owes less) or a deposit into another account.
 * Either way it is a positive ledger row filed under the household's <em>Cash back</em> category
 * (an income category, made the first time it is needed), and a {@link CardCashBack} that owns it
 * (ADR-0045). It is never spending reversed, so no category's spending falls, and never planned
 * income, so What's left does not move; it is an owned row, so nothing counts it as unplanned.
 *
 * <p>Scoped and role-checked as everywhere: the household comes from the caller's membership, every
 * id is resolved through it, and an account that is not this household's card is a {@code 404}
 * whether or not it exists. A {@code VIEWER} reads and writes nothing. Nothing here logs an amount,
 * a name or a note.
 */
@Service
public class CardCashBackService {

    /** The category cash back is filed under. Stored in English, as Interest &amp; fees is. */
    static final String CASH_BACK = "Cash back";

    /** How many recent cash backs the card page lists. */
    public static final int RECENT = 20;

    /** A cash back dated after tomorrow has not arrived: a typo, not money. */
    private static final int DAYS_AHEAD = 1;

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private static final Logger log = LoggerFactory.getLogger(CardCashBackService.class);

    private final MembershipService memberships;
    private final AccountRepository accounts;
    private final CardCashBackRepository cashBacks;
    private final TransactionRepository transactions;
    private final TransactionService ledger;
    private final CategoryRepository categories;
    private final BankRows bankRows;
    private final Clock clock;
    private final TransactionSplits splits;

    public CardCashBackService(
            MembershipService memberships,
            AccountRepository accounts,
            CardCashBackRepository cashBacks,
            TransactionRepository transactions,
            TransactionService ledger,
            CategoryRepository categories,
            BankRows bankRows,
            Clock clock,
            TransactionSplits splits) {
        this.memberships = memberships;
        this.accounts = accounts;
        this.cashBacks = cashBacks;
        this.transactions = transactions;
        this.ledger = ledger;
        this.categories = categories;
        this.bankRows = bankRows;
        this.clock = clock;
        this.splits = splits;
    }

    /** A card's cash back section. Any member may read it. */
    @Transactional(readOnly = true)
    public CashBackSummary summary(UUID actorId, UUID cardId) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        Account card = requireCard(cardId, householdId);
        return summaryOf(householdId, card);
    }

    /**
     * Records cash back: a credit on the card, or a deposit into {@code depositAccountId}, filed
     * under Cash back. With a bank token, the row the bank brought in is used instead (rule 30):
     * linked, not recorded, so undo leaves it.
     *
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException for a card or account that is not this household's
     * @throws ConflictException {@code account-archived}, {@code bank-match-stale}
     * @throws InvalidRequestException {@code validation-failed} for an amount that is not above
     *     zero, a date out of range or in the future, or an account in another currency
     */
    @Transactional
    public CashBackView record(UUID actorId, UUID cardId, NewCashBack requested) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        UUID householdId = household.id();
        LocalDate date = requireSaneDate(requested.date());
        // The card and the account it was paid into are locked in id order, as Pay a card locks
        // its accounts, before any bank row is claimed; each is checked open under its lock.
        UUID intoId = requested.depositAccountId() == null ? cardId : requested.depositAccountId();
        Map<UUID, Account> locked = new HashMap<>();
        for (UUID id : new TreeSet<>(List.of(cardId, intoId))) {
            Optional<Account> found = accounts.findByIdAndHouseholdIdForUpdate(id, householdId);
            if (id.equals(cardId)) {
                found = found.filter(Account::isCard);
            }
            locked.put(
                    id,
                    found.orElseThrow(
                            () ->
                                    new NotFoundException(
                                            id.equals(cardId)
                                                    ? "no such card"
                                                    : "no such account")));
        }
        Account card = locked.get(cardId);
        requireOpen(card);
        Account into = destination(card, locked.get(intoId));
        Money amount =
                AmountText.parse(
                        requested.amount(), card.currency(), AmountText.Sign.POSITIVE, "amount");

        String token = requested.bankMatchToken();
        if (token != null) {
            CashBackView repeat = alreadyRecorded(householdId, card, into, amount, token);
            if (repeat != null) {
                return repeat;
            }
            Transaction row =
                    bankRows.claimOne(householdId, token, into.id(), amount.amount(), date);
            // Cash back is the whole of its row; a split's lines already divide it (#96).
            splits.requireNotSplit(row);
            boolean filed = false;
            if (row.categoryId().isEmpty()) {
                UUID category = cashBackCategory(household);
                if (category != null) {
                    row.fileUnder(category);
                    transactions.saveAndFlush(row);
                    filed = true;
                }
            }
            CardCashBack saved =
                    cashBacks.saveAndFlush(
                            CardCashBack.linked(householdId, card.id(), row.id(), filed));
            logRecorded(householdId, card, saved, actorId);
            return view(saved, row, into);
        }

        Transaction transaction = Transaction.of(into, date, amount, TransactionStatus.CLEARED);
        transaction.fileUnder(cashBackCategory(household));
        if (requested.note() != null && !requested.note().isBlank()) {
            transaction.annotate(requested.note());
        }
        Transaction row = transactions.saveAndFlush(transaction);
        CardCashBack saved =
                cashBacks.saveAndFlush(CardCashBack.recorded(householdId, card.id(), row.id()));
        logRecorded(householdId, card, saved, actorId);
        return view(saved, row, into);
    }

    /**
     * Undoes a cash back. A row it wrote is deleted with it (ADR-0045). One since matched to a
     * statement or reconciled carries the bank's word and is not this cash back's to delete, so the
     * undo is refused, as a bill payment's or an envelope entry's is: the person deletes the row
     * from the ledger, which takes the cash back with it. A row the bank brought in and this cash
     * back used stays, an ordinary row again, with the Cash back category this put on it taken off.
     *
     * <p>The row is locked first and the cash back read again under the lock, so two undos of one
     * cash back, or an undo racing a newer cash back on the same row, cannot both act: the second
     * finds nothing and changes nothing.
     *
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException for a card or cash back that is not this household's, or one
     *     already undone
     * @throws ConflictException {@code cash-back-transaction-linked}
     */
    @Transactional
    public void remove(UUID actorId, UUID cardId, UUID cashBackId) {
        Household household = memberships.requireWriteAccess(actorId).household();
        UUID householdId = household.id();
        Account card = requireCard(cardId, householdId);
        UUID rowId =
                cashBacks
                        .findByIdAndHouseholdIdAndCardAccountId(cashBackId, householdId, card.id())
                        .map(CardCashBack::transactionId)
                        .orElseThrow(() -> new NotFoundException("no such cash back"));
        Transaction row =
                transactions
                        .findByIdAndHouseholdIdForUpdate(rowId, householdId)
                        .orElseThrow(() -> new NotFoundException("no such cash back"));
        CardCashBack cashBack =
                cashBacks
                        .findByIdAndHouseholdIdAndCardAccountId(cashBackId, householdId, card.id())
                        .filter(held -> held.transactionId().equals(row.id()))
                        .orElseThrow(() -> new NotFoundException("no such cash back"));
        boolean recorded = cashBack.recordedTransaction();
        if (recorded && SettledTransactionGuard.isSettled(row)) {
            throw new ConflictException(
                    ErrorCode.CASH_BACK_TRANSACTION_LINKED,
                    "this cash back's row is reconciled or matched to a statement; delete it from"
                            + " the ledger yourself");
        }
        if (cashBacks.deleteByIdAndHouseholdId(cashBack.id(), householdId) != 1) {
            throw new NotFoundException("no such cash back");
        }
        if (recorded) {
            ledger.deleteRecorded(householdId, row.id());
        } else if (cashBack.filedBankRow()) {
            UUID category = existingCashBackCategory(householdId);
            if (category != null && row.categoryId().equals(Optional.of(category))) {
                row.fileUnder(null);
                transactions.saveAndFlush(row);
            }
        }
        log.info(
                "cash back removed householdId={} accountId={} cashBackId={} rowDeleted={}"
                        + " byUserId={}",
                householdId,
                card.id(),
                cashBackId,
                recorded,
                actorId);
    }

    /**
     * Sets or clears a card's reward rate. Moves no money.
     *
     * @param rateText percent, {@code "1.5"}; null clears it
     * @throws InvalidRequestException {@code validation-failed} naming {@code rate}
     */
    @Transactional
    public CashBackSummary rate(UUID actorId, UUID cardId, String rateText) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        Account card =
                accounts.findByIdAndHouseholdIdForUpdate(cardId, householdId)
                        .filter(Account::isCard)
                        .orElseThrow(() -> new NotFoundException("no such card"));
        BigDecimal rate = rateText == null ? null : new BigDecimal(rateText.strip());
        if (rate != null && (rate.signum() <= 0 || rate.compareTo(HUNDRED) > 0)) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "a cash back rate is above 0% and at most 100%",
                    Map.of("field", "rate", "reason", "out-of-range"));
        }
        card.earnCashBackAt(rate == null ? null : rate.setScale(3, RoundingMode.HALF_EVEN));
        accounts.saveAndFlush(card);
        log.info(
                "cash back rate set householdId={} accountId={} cleared={} byUserId={}",
                householdId,
                card.id(),
                rate == null,
                actorId);
        return summaryOf(householdId, card);
    }

    /** Every card's cash back, this year and last, for Insights. Any member may read it. */
    @Transactional(readOnly = true)
    public CashBackReport report(UUID actorId) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        int year = LocalDate.now(clock).getYear();
        List<CashBackTotal> totals = totalsOf(householdId, year);
        Map<UUID, Account> cards = new HashMap<>();
        if (!totals.isEmpty()) {
            for (Account account :
                    accounts.findAllByHouseholdIdAndIdIn(
                            householdId,
                            totals.stream().map(CashBackTotal::cardAccountId).toList())) {
                cards.put(account.id(), account);
            }
        }
        List<CashBackReport.Card> rows = new ArrayList<>(totals.size());
        Map<Currency, CashBackReport.Total> byCurrency = new LinkedHashMap<>();
        for (CashBackTotal total : totals) {
            Account card = cards.get(total.cardAccountId());
            if (card == null) {
                continue;
            }
            Money thisYear = Money.of(orZero(total.thisYear()), card.currency());
            Money lastYear = Money.of(orZero(total.lastYear()), card.currency());
            rows.add(
                    new CashBackReport.Card(
                            card.id(),
                            card.name(),
                            card.lastFour().orElse(null),
                            card.isArchived(),
                            thisYear,
                            lastYear));
            byCurrency.merge(
                    card.currency(),
                    new CashBackReport.Total(thisYear, lastYear),
                    (one, other) ->
                            new CashBackReport.Total(
                                    one.thisYear().plus(other.thisYear()),
                                    one.lastYear().plus(other.lastYear())));
        }
        rows.sort(
                Comparator.comparing((CashBackReport.Card row) -> row.thisYear().amount())
                        .reversed()
                        .thenComparing(CashBackReport.Card::name)
                        .thenComparing(CashBackReport.Card::accountId));
        return new CashBackReport(year, List.copyOf(rows), List.copyOf(byCurrency.values()));
    }

    // ------------------------------------------------------------------------------- internals

    private CashBackSummary summaryOf(UUID householdId, Account card) {
        LocalDate today = LocalDate.now(clock);
        Currency currency = card.currency();
        CashBackTotal total =
                totalsOf(householdId, today.getYear()).stream()
                        .filter(one -> one.cardAccountId().equals(card.id()))
                        .findFirst()
                        .orElse(new CashBackTotal(card.id(), BigDecimal.ZERO, BigDecimal.ZERO));
        YearMonth month = YearMonth.from(today);
        Money purchases =
                Money.of(
                        orZero(
                                        cashBacks.purchases(
                                                householdId,
                                                card.id(),
                                                month.atDay(1),
                                                month.atEndOfMonth()))
                                .negate(),
                        currency);
        BigDecimal rate = card.cashBackRate().orElse(null);
        Money estimate =
                rate == null
                        ? null
                        : Money.of(
                                purchases
                                        .amount()
                                        .multiply(rate)
                                        .divide(HUNDRED)
                                        .setScale(
                                                Math.max(0, currency.getDefaultFractionDigits()),
                                                RoundingMode.HALF_EVEN),
                                currency);
        List<CashBackView> recent = new ArrayList<>();
        for (CashBackRow row :
                cashBacks.recent(householdId, card.id(), PageRequest.of(0, RECENT))) {
            recent.add(
                    new CashBackView(
                            row.id(),
                            card.id(),
                            row.transactionId(),
                            row.date(),
                            Money.of(row.amount(), currency),
                            row.accountId(),
                            row.accountName(),
                            row.accountId().equals(card.id()),
                            row.recordedTransaction(),
                            row.externalId() != null));
        }
        return new CashBackSummary(
                card.id(),
                today.getYear(),
                Money.of(orZero(total.thisYear()), currency),
                Money.of(orZero(total.lastYear()), currency),
                rate,
                month,
                purchases,
                estimate,
                List.copyOf(recent));
    }

    private List<CashBackTotal> totalsOf(UUID householdId, int year) {
        return cashBacks.totals(
                householdId,
                LocalDate.of(year - 1, 1, 1),
                LocalDate.of(year, 1, 1),
                LocalDate.of(year + 1, 1, 1));
    }

    /**
     * A repeat of a request that already used this token's row (a lost response): the cash back
     * that holds it, on this card, for this account and amount, answered as before. Null when it is
     * anything else, which the claim then judges.
     */
    private CashBackView alreadyRecorded(
            UUID householdId, Account card, Account into, Money amount, String token) {
        Transaction named = bankRows.lockNamed(householdId, List.of(token)).getFirst();
        return cashBacks
                .findByHouseholdIdAndTransactionId(householdId, named.id())
                .filter(held -> held.cardAccountId().equals(card.id()))
                .filter(held -> !held.recordedTransaction())
                .filter(held -> named.accountId().equals(into.id()))
                .filter(held -> named.amount().compareTo(amount.amount()) == 0)
                .map(held -> view(held, named, into))
                .orElse(null);
    }

    /** The card itself for a statement credit, else an open account in the card's currency. */
    private static Account destination(Account card, Account into) {
        if (into.id().equals(card.id())) {
            return card;
        }
        requireOpen(into);
        if (!into.currency().equals(card.currency())) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "cash back is paid into an account in the card's currency",
                    Map.of("field", "depositAccountId", "reason", "currency-mismatch"));
        }
        return into;
    }

    private LocalDate requireSaneDate(LocalDate date) {
        CalendarRange.within(date, "date");
        if (date.isAfter(LocalDate.now(clock).plusDays(DAYS_AHEAD))) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "cash back is recorded once it has arrived",
                    Map.of("field", "date", "reason", "in-the-future"));
        }
        return date;
    }

    /**
     * The household's <em>Cash back</em> category, made on first use. Null — the row is left
     * uncategorised — when a category of that name is not an open income one, or the household is
     * at its category limit: cash back is never refused for want of a label.
     */
    private UUID cashBackCategory(Household household) {
        var existing = categories.findTopLevelByName(household.id(), CASH_BACK);
        if (existing.isPresent()) {
            Category category = existing.get();
            return category.kind() == CategoryKind.INCOME && !category.isArchived()
                    ? category.id()
                    : null;
        }
        if (categories.countByHouseholdId(household.id())
                >= CategoryService.MAXIMUM_PER_HOUSEHOLD) {
            return null;
        }
        return categories
                .saveAndFlush(Category.topLevel(household, CASH_BACK, CategoryKind.INCOME))
                .id();
    }

    /** The Cash back category if there is one of the income kind; never made here. */
    private UUID existingCashBackCategory(UUID householdId) {
        return categories
                .findTopLevelByName(householdId, CASH_BACK)
                .filter(category -> category.kind() == CategoryKind.INCOME)
                .map(Category::id)
                .orElse(null);
    }

    private static CashBackView view(CardCashBack cashBack, Transaction row, Account into) {
        return new CashBackView(
                cashBack.id(),
                cashBack.cardAccountId(),
                row.id(),
                row.date(),
                Money.of(row.amount(), into.currency()),
                into.id(),
                into.name(),
                into.id().equals(cashBack.cardAccountId()),
                cashBack.recordedTransaction(),
                row.externalId().isPresent());
    }

    private static void logRecorded(
            UUID householdId, Account card, CardCashBack saved, UUID actorId) {
        log.info(
                "cash back recorded householdId={} accountId={} cashBackId={} transactionId={}"
                        + " recorded={} byUserId={}",
                householdId,
                card.id(),
                saved.id(),
                saved.transactionId(),
                saved.recordedTransaction(),
                actorId);
    }

    private Account requireCard(UUID cardId, UUID householdId) {
        return accounts.findByIdAndHouseholdId(cardId, householdId)
                .filter(Account::isCard)
                .orElseThrow(() -> new NotFoundException("no such card"));
    }

    private static void requireOpen(Account account) {
        if (account.isArchived()) {
            throw new ConflictException(
                    ErrorCode.ACCOUNT_ARCHIVED,
                    "the account is archived; un-archive it to record against it");
        }
    }

    private static BigDecimal orZero(BigDecimal amount) {
        return Objects.requireNonNullElse(amount, BigDecimal.ZERO);
    }
}
