package com.budgetowl.account.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.domain.AccountType;
import com.budgetowl.account.domain.CardTerms;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.common.AmountText;
import com.budgetowl.common.Change;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.ForbiddenException;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.RateText;
import com.budgetowl.common.web.PageResponse;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Accounts: the household's places money sits, and the first service over genuinely financial data.
 *
 * <p>Three rules are enforced here and nowhere else, because here is the only place that can see
 * all three at once:
 *
 * <ul>
 *   <li><b>Which household.</b> Every call starts by resolving the caller's membership ({@link
 *       MembershipService}) and every repository call is given that household's id. An account id
 *       from the path is a lookup key and never evidence of ownership, so another household's
 *       account — or one that never existed — is an empty {@code Optional} and then a {@code 404}.
 *       Never a {@code 403}: that would confirm the row exists (ADR-0008, amended by ADR-0017).
 *   <li><b>What the role permits.</b> A {@code VIEWER} reads and never writes. Every write below
 *       begins with {@link MembershipService#requireWriteAccess}, which is one line and is the
 *       single highest-value authorization control in the codebase since ADR-0026 removed the
 *       second household (docs/guides/testing-style.md).
 *   <li><b>What the stored money means.</b> Balance is derived, the opening balance is denominated
 *       in the account's own currency, and the currency cannot be reinterpreted once there is
 *       anything to reinterpret.
 * </ul>
 *
 * <p><b>Nothing here logs a value.</b> Audit lines name the account by id and the actor by user id.
 * A name is whatever the user typed, {@code lastFour} is a partial financial identifier (ADR-0028)
 * and an opening balance is somebody's money — all three belong in the database and none of them
 * belongs in the log stream.
 */
@Service
public class AccountService {

    private static final Logger log = LoggerFactory.getLogger(AccountService.class);

    private final AccountRepository accounts;
    private final MembershipService memberships;
    private final AccountTransactions transactions;
    private final AccountBankFeed bankFeed;
    private final Clock clock;

    public AccountService(
            AccountRepository accounts,
            MembershipService memberships,
            AccountTransactions transactions,
            AccountBankFeed bankFeed,
            Clock clock) {
        this.bankFeed = bankFeed;
        this.clock = clock;
        this.accounts = accounts;
        this.memberships = memberships;
        this.transactions = transactions;
    }

    /**
     * The household's accounts, ordered by name case-insensitively with a stable tiebreak on id.
     *
     * @param includeArchived false — the default — hides retired accounts, which is what every
     *     picker and the default list want
     */
    @Transactional(readOnly = true)
    public AccountPage list(UUID actorId, boolean includeArchived, int page, int size) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        UUID householdId = membership.household().id();

        Pageable pageable = pageable(page, size);
        Page<Account> found =
                includeArchived
                        ? accounts.findAllByHouseholdId(householdId, pageable)
                        : accounts.findUnarchivedByHouseholdId(householdId, pageable);

        return new AccountPage(
                views(householdId, actorId, found.getContent()),
                found.getNumber(),
                found.getSize(),
                found.getTotalElements(),
                found.getTotalPages());
    }

    @Transactional(readOnly = true)
    public AccountView get(UUID actorId, UUID accountId) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        UUID householdId = membership.household().id();
        return view(householdId, actorId, require(accountId, householdId));
    }

    /**
     * @throws ForbiddenException for a {@code VIEWER}
     * @throws InvalidRequestException for an unknown currency or an unrecognised type
     */
    @Transactional
    public AccountView create(UUID actorId, NewAccount requested) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();

        Currency currency = currency(requested.currency());
        Account account =
                Account.of(
                        membership.household(),
                        requested.name(),
                        type(requested.type()),
                        Money.of(amount(requested.openingBalance()), currency));
        account.identifyBy(requested.lastFour());
        setCardTerms(
                account,
                new CardTerms(
                        limit(requested.creditLimit(), currency),
                        requested.statementDay(),
                        requested.dueDay(),
                        requested.apr() == null ? null : RateText.parse(requested.apr(), "apr")));

        Account saved = accounts.saveAndFlush(account);
        log.info(
                "account created householdId={} accountId={} byUserId={} type={}",
                householdId,
                saved.id(),
                actorId,
                saved.type());
        return view(householdId, actorId, saved);
    }

    /**
     * Applies whatever the caller named and leaves the rest alone.
     *
     * <p>Order matters in one place: the currency is re-denominated before the opening balance is
     * corrected, so a {@code PATCH} that changes both reads the new amount as being in the new
     * currency rather than being rejected for disagreeing with the old one.
     *
     * @throws ConflictException {@code stale-version} when somebody else saved first, and {@code
     *     account-currency-immutable} when the account already has a transaction
     */
    @Transactional
    public AccountView update(UUID actorId, UUID accountId, AccountChanges changes) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        Account account = require(accountId, householdId);

        requireCurrentVersion(account, changes.version());

        if (changes.name() != null) {
            account.rename(changes.name());
        }
        switch (changes.lastFour()) {
            case LastFourChange.Unchanged ignored -> {
                // The caller did not mention the digits, so the account keeps whatever it has.
            }
            case LastFourChange.Cleared ignored -> account.identifyBy(null);
            case LastFourChange.SetTo digits -> account.identifyBy(digits.digits());
        }
        if (changes.type() != null) {
            AccountType newType = type(changes.type());
            // Locked, as Record cash back locks the card: a cash back recorded meanwhile is seen.
            accounts.findByIdAndHouseholdIdForUpdate(account.id(), householdId);
            if (account.isCard()
                    && newType != AccountType.CREDIT_CARD
                    && transactions.hasCashBack(householdId, account.id())) {
                throw new ConflictException(
                        ErrorCode.ACCOUNT_HAS_CASH_BACK,
                        "this card has cash back recorded; undo it before changing the type");
            }
            account.changeTypeTo(newType);
        }
        if (changes.currency() != null) {
            redenominate(householdId, account, currency(changes.currency()));
        }
        if (changes.openingBalance() != null) {
            account.correctOpeningBalance(
                    Money.of(amount(changes.openingBalance()), account.currency()));
        }
        // After the type, so a PATCH that makes an account a card can give its terms too, and after
        // the currency, which the limit is denominated in.
        CardTerms current = account.cardTerms();
        setCardTerms(
                account,
                new CardTerms(
                        changed(
                                changes.creditLimit(),
                                current.creditLimit(),
                                text -> limit(text, account.currency())),
                        changed(changes.statementDay(), current.statementDay(), day -> day),
                        changed(changes.dueDay(), current.dueDay(), day -> day),
                        changed(
                                changes.apr(),
                                current.apr(),
                                text -> RateText.parse(text, "apr"))));

        // Flushed before the view is built: @Version is incremented at flush, so a response
        // assembled before it would hand the caller back the version they already had and their
        // next PATCH would be refused as stale.
        Account saved = accounts.saveAndFlush(account);
        log.info(
                "account updated householdId={} accountId={} byUserId={}",
                householdId,
                accountId,
                actorId);
        return view(householdId, actorId, saved);
    }

    /** Idempotent: archiving an archived account is the state the caller asked for. */
    @Transactional
    public AccountView archive(UUID actorId, UUID accountId) {
        return setArchived(actorId, accountId, true);
    }

    @Transactional
    public AccountView unarchive(UUID actorId, UUID accountId) {
        return setArchived(actorId, accountId, false);
    }

    /**
     * A hard delete, and only while the account has no transactions.
     *
     * <p>With transactions it is a {@code 409} naming archiving as the alternative: deleting would
     * orphan or silently destroy financial history, and a budgeting app that loses your records is
     * not one anybody keeps using. Empty, there is nothing to preserve and a graveyard of
     * tombstoned empties is worse than the row being gone.
     *
     * @throws ConflictException {@code account-not-empty}, or {@code account-bank-linked}: a link
     *     is the owner's to remove, so deleting the account never takes it away
     */
    @Transactional
    public void delete(UUID actorId, UUID accountId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        // Locked, as saving links locks it, so a link made at the same moment is seen.
        Account account =
                accounts.findByIdAndHouseholdIdForUpdate(accountId, householdId)
                        .orElseThrow(() -> new NotFoundException("no such account"));

        if (transactions.existForAccount(householdId, accountId)) {
            throw new ConflictException(
                    ErrorCode.ACCOUNT_NOT_EMPTY,
                    "the account has transactions; archive it instead");
        }

        if (accounts.keepsABillFund(accountId, householdId, thisMonthStart())) {
            // A bill saving up keeps its money here (ADR-0093); point it at another account, or
            // switch it off, first.
            throw new ConflictException(
                    ErrorCode.ACCOUNT_SAVES_FOR_A_BILL,
                    "a bill saves up in this account; point it at another one first");
        }

        if (bankFeed.isLinked(householdId, accountId)) {
            throw new ConflictException(
                    ErrorCode.ACCOUNT_BANK_LINKED, "the account is linked to a bank account");
        }

        accounts.delete(account);
        log.info(
                "account deleted householdId={} accountId={} byUserId={}",
                householdId,
                accountId,
                actorId);
    }

    // ------------------------------------------------------------------------------- internals

    private AccountView setArchived(UUID actorId, UUID accountId, boolean archived) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        Account account = require(accountId, householdId);

        if (archived) {
            account.archive();
        } else {
            account.unarchive();
        }

        Account saved = accounts.saveAndFlush(account);
        log.info(
                "account {} householdId={} accountId={} byUserId={}",
                archived ? "archived" : "unarchived",
                householdId,
                accountId,
                actorId);
        return view(householdId, actorId, saved);
    }

    /**
     * Re-denominates, or refuses.
     *
     * <p>Changing to the currency the account already has is not a change and is never refused: a
     * client that {@code PATCH}es the whole form back, currency included, must not be told the
     * account is immutable because it sent the value it just read.
     */
    private void redenominate(UUID householdId, Account account, Currency wanted) {
        if (wanted.equals(account.currency())) {
            return;
        }
        // Locked, as switching a bill's saving up on locks its savings account before the bill
        // (ADR-0093, L3): a fund opened in this account at the same moment is seen, and one opened
        // after waits for the new currency and is refused it (the review of 843b446d, L3).
        accounts.findByIdAndHouseholdIdForUpdate(account.id(), householdId);
        if (transactions.existForAccount(householdId, account.id())) {
            // The stored figures do not move, so £100 would become €100 with nothing in the UI
            // admitting it happened. Refused, never applied and never a silent no-op.
            throw new ConflictException(
                    ErrorCode.ACCOUNT_CURRENCY_IMMUTABLE,
                    "the account has transactions; its currency can no longer be changed");
        }
        if (accounts.keepsABillFund(account.id(), householdId, thisMonthStart())) {
            // A bill saving up keeps its money here in the household's currency (ADR-0093, D5):
            // the fund would then be in another one. Point the bill at another account first.
            throw new ConflictException(
                    ErrorCode.ACCOUNT_SAVES_FOR_A_BILL,
                    "a bill saves up in this account; its currency cannot change");
        }
        account.changeCurrencyTo(wanted);
    }

    /**
     * A card's terms, or a {@code 400} naming the first one given to an account that is not a card.
     * The days are checked at the edge; {@link CardTerms} is the backstop.
     */
    private static void setCardTerms(Account account, CardTerms terms) {
        if (!terms.isEmpty() && !account.isCard()) {
            String field =
                    terms.creditLimit() != null
                            ? "creditLimit"
                            : terms.statementDay() != null
                                    ? "statementDay"
                                    : terms.dueDay() != null ? "dueDay" : "apr";
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "only a credit card has card terms",
                    Map.of("field", field, "reason", "not-a-card"));
        }
        account.setCardTerms(terms);
    }

    private static <T, R> R changed(
            Change<T> change, R current, java.util.function.Function<T, R> parse) {
        return switch (change) {
            case Change.Unchanged<T> ignored -> current;
            case Change.Cleared<T> ignored -> null;
            case Change.SetTo<T> set -> parse.apply(set.value());
        };
    }

    private static BigDecimal limit(String text, Currency currency) {
        return text == null
                ? null
                : AmountText.parse(text, currency, AmountText.Sign.POSITIVE, "creditLimit")
                        .amount();
    }

    /**
     * The first of this month, as a bill's fund counts it (BillSaveUpService, on the same clock).
     */
    private LocalDate thisMonthStart() {
        return YearMonth.now(clock).atDay(1);
    }

    private Account require(UUID accountId, UUID householdId) {
        return accounts.findByIdAndHouseholdId(accountId, householdId)
                .orElseThrow(() -> new NotFoundException("no such account"));
    }

    /**
     * The optimistic lock, checked before anything is applied.
     *
     * <p>This is the clear message, not the control. Hibernate's {@code @Version} is the control:
     * it re-checks at flush, which is the only place a conflict opened after this read can be seen,
     * and the handler answers {@code 409 stale-version} for it as well. A guard that could be the
     * whole story would be one that has to hold a lock for the length of a user's edit.
     */
    private static void requireCurrentVersion(Account account, long expected) {
        if (account.version() != expected) {
            throw new ConflictException(
                    ErrorCode.STALE_VERSION, "the account changed since it was read");
        }
    }

    private List<AccountView> views(UUID householdId, UUID viewerId, List<Account> found) {
        List<UUID> ids = found.stream().map(Account::id).toList();
        Map<UUID, Money> totals = transactions.totalsByAccount(householdId, ids);
        Set<UUID> withHistory = transactions.withHistory(householdId, ids);
        Map<UUID, LocalDate> newest = transactions.lastActivityByAccount(householdId, ids);
        Map<UUID, AccountBank> banks = bankFeed.linked(householdId, viewerId, found);
        List<AccountView> views = new ArrayList<>(found.size());
        for (Account account : found) {
            views.add(view(account, totals, withHistory, newest, banks.get(account.id())));
        }
        return views;
    }

    private AccountView view(UUID householdId, UUID viewerId, Account account) {
        List<UUID> id = List.of(account.id());
        return view(
                account,
                transactions.totalsByAccount(householdId, id),
                transactions.withHistory(householdId, id),
                transactions.lastActivityByAccount(householdId, id),
                bankFeed.linked(householdId, viewerId, List.of(account)).get(account.id()));
    }

    /**
     * <b>Balance is computed here, from two terms, and is never read from a column.</b>
     *
     * <p>Today the second term is zero for every account, because there is no transactions table
     * yet — so {@code balance} equals {@code openingBalance}, and that is a fact about the data
     * rather than about the code. Slice 5 supplies a non-empty {@link AccountTransactions} and this
     * line starts producing different numbers without being edited, which is the point: a {@code
     * balance()} that returned the opening balance would keep compiling and start lying
     * (docs/features/accounts.md, and the Javadoc on {@code Account} explaining why the entity
     * deliberately has no such method).
     */
    private static AccountView view(
            Account account,
            Map<UUID, Money> totals,
            Set<UUID> withHistory,
            Map<UUID, LocalDate> newest,
            AccountBank bank) {
        Money opening = account.openingBalance();
        Money posted = totals.getOrDefault(account.id(), Money.zero(account.currency()));
        return new AccountView(
                account.id(),
                account.name(),
                account.lastFour().orElse(null),
                account.type(),
                opening,
                opening.plus(posted),
                !withHistory.contains(account.id()),
                account.isArchived(),
                account.cardTerms(),
                account.createdAt(),
                account.updatedAt(),
                account.version(),
                newest.get(account.id()),
                bank);
    }

    private static Pageable pageable(int page, int size) {
        return PageResponse.request(page, size);
    }

    /**
     * ISO-4217, checked against the codes this JVM knows rather than only for shape. {@code "ZZZ"}
     * is three uppercase letters and is not a currency.
     */
    private static Currency currency(String code) {
        try {
            return Currency.getInstance(code.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED, "unknown currency", Map.of("field", "currency"));
        }
    }

    /**
     * A closed set, and an unknown value is a {@code 400} naming the field rather than a {@code
     * malformed-request} naming nothing — which is what accepting the enum at the edge would give.
     */
    private static AccountType type(String name) {
        try {
            return AccountType.valueOf(name.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED, "unknown account type", Map.of("field", "type"));
        }
    }

    /**
     * The edge's {@code @Pattern} is what produces the good message for a malformed amount; this is
     * the backstop for anything that reaches the service without passing it. Never a silent zero
     * (docs/features/accounts.md), and the rejected text is not echoed — it is an amount.
     */
    private static BigDecimal amount(String text) {
        try {
            return new BigDecimal(text.strip());
        } catch (NumberFormatException malformed) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "unparseable amount",
                    Map.of("field", "openingBalance"));
        }
    }
}
