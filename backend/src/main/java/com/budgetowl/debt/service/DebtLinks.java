package com.budgetowl.debt.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bill.domain.Bill;
import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.bill.persistence.BillRepository;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.debt.persistence.DebtLinkableRows;
import com.budgetowl.income.persistence.IncomeReceiptRepository;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transaction.service.RecordedTransactionGuard;
import java.util.Currency;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * The four ids a debt or a payment may name, each resolved through the household that owns it.
 *
 * <p>One class, because they are one control. The threat model's first two live attacks are a
 * foreign {@code accountId} on {@code POST /api/debts} and a foreign {@code transactionId} on
 * {@code POST /api/debts/{id}/payments} — both of which leak a row's existence, and one its
 * currency, through the caller's own screen. The answer in every case is the same: <b>an id in a
 * request body is a lookup key and never evidence of ownership</b>, so it is resolved by a
 * membership-scoped query before anything is written, and another household's is a {@code 404}.
 *
 * <p>The composite foreign keys on {@code (id, household_id)} make the row physically unwritable
 * otherwise (ADR-0017). That is the layer a future caller cannot forget; this is the layer that
 * produces an answer a person can read instead of a constraint violation.
 *
 * <p>Nothing here is {@code @Transactional}: every method is called from inside a service method
 * that already owns a transaction, exactly as {@code MembershipService} is.
 */
@Service
public class DebtLinks {

    private final AccountRepository accounts;
    private final BillRepository bills;
    private final TransactionRepository transactions;
    private final BillOccurrenceRepository occurrences;
    private final IncomeReceiptRepository incomeReceipts;
    private final RecordedTransactionGuard recorded;
    private final DebtLinkableRows linkable;

    public DebtLinks(
            AccountRepository accounts,
            BillRepository bills,
            TransactionRepository transactions,
            BillOccurrenceRepository occurrences,
            IncomeReceiptRepository incomeReceipts,
            RecordedTransactionGuard recorded,
            DebtLinkableRows linkable) {
        this.linkable = linkable;
        this.accounts = accounts;
        this.bills = bills;
        this.transactions = transactions;
        this.occurrences = occurrences;
        this.incomeReceipts = incomeReceipts;
        this.recorded = recorded;
    }

    /**
     * The account a debt is held at.
     *
     * <p>Returned rather than merely checked, because the debt's currency <b>is</b> the account's
     * and is not independently settable — the account owns that fact, exactly as it does for a
     * transaction. {@code account_currency_immutable} (slice 3) is what keeps it true afterwards.
     *
     * <p>An <b>archived</b> account is accepted: a retired container is not a settled debt, and the
     * debt is deliberately untouched when one is archived underneath it. Nothing is written to the
     * account either way — a debt payment is not a ledger row (ADR-0035).
     */
    public Account requireAccount(UUID accountId, UUID householdId) {
        return accounts.findByIdAndHouseholdId(accountId, householdId)
                .orElseThrow(() -> new NotFoundException("no such account"));
    }

    /**
     * The card accounts among [accountIds] that are this household's, by id, in one query: what the
     * revolving debts of one request are held at (#64).
     */
    public Map<UUID, Account> cardsAmong(UUID householdId, java.util.Collection<UUID> accountIds) {
        Map<UUID, Account> cards = new java.util.HashMap<>();
        if (accountIds.isEmpty()) {
            return cards;
        }
        for (Account account : accounts.findAllByHouseholdIdAndIdIn(householdId, accountIds)) {
            if (account.isCard()) {
                cards.put(account.id(), account);
            }
        }
        return cards;
    }

    /**
     * The category a debt's recorded payments are filed under (#88): the category of the bill that
     * pays the debt, when it has one. A debt has no category of its own, so a debt with no bill
     * files nothing, and nothing is invented.
     */
    public UUID categoryOf(com.budgetowl.debt.domain.Debt debt) {
        return debt.billId()
                .flatMap(billId -> bills.findByIdAndHouseholdId(billId, debt.householdId()))
                .flatMap(Bill::categoryId)
                .orElse(null);
    }

    /**
     * The account, read through the household <b>and held</b> until the transaction ends. Taken
     * before a debt's lock by every writer that records a payment (accounts, debts, bills).
     */
    public Account lockAccount(UUID accountId, UUID householdId) {
        return accounts.findByIdAndHouseholdIdForUpdate(accountId, householdId)
                .orElseThrow(() -> new NotFoundException("no such account"));
    }

    /**
     * Holds the card a ledger row is on, when it is on one (#176 review, L1): an edit or a delete
     * of the row takes it before the debts that follow the row, the order Log a payment and every
     * card path use (cards and accounts, then debts). Unlocked rows, and rows on any other account,
     * take nothing here.
     */
    public void holdCardOf(UUID transactionId, UUID householdId) {
        transactions
                .findByIdAndHouseholdId(transactionId, householdId)
                .flatMap(row -> accounts.findByIdAndHouseholdId(row.accountId(), householdId))
                .filter(Account::isCard)
                .ifPresent(card -> lockAccount(card.id(), householdId));
    }

    /**
     * Takes a transaction's row lock for the rest of the database transaction, when it is this
     * household's; one that is not is answered where it is used. Called before the debt's lock, as
     * attaching a charge to a bill takes the transaction first (the lock order in
     * docs/features/bills-and-income.md).
     */
    public void lockTransaction(UUID transactionId, UUID householdId) {
        transactions.findByIdAndHouseholdIdForUpdate(transactionId, householdId);
    }

    /** Locks these rows of the household's, in the one order rows are locked in; the ones held. */
    public java.util.Set<UUID> lockTransactionsInOrder(
            java.util.Collection<UUID> transactionIds, UUID householdId) {
        return com.budgetowl.transaction.service.TransactionLocks.lockInOrder(
                transactions, householdId, transactionIds);
    }

    /** The names of these accounts, for the ones that are this household's. */
    public Map<UUID, String> accountNames(UUID householdId, java.util.Collection<UUID> accountIds) {
        Map<UUID, String> names = new java.util.HashMap<>();
        if (!accountIds.isEmpty()) {
            for (Account account : accounts.findAllByHouseholdIdAndIdIn(householdId, accountIds)) {
                names.put(account.id(), account.name());
            }
        }
        return names;
    }

    /**
     * The bill whose occurrence pays a debt's minimum.
     *
     * <p>Named by the household and <b>never inferred</b> from a name, an amount or a category:
     * matching them would be guessing, which is precisely what bills refuse to do with envelopes.
     * It is also what keeps a minimum from being counted in both places.
     */
    public UUID requireBill(UUID billId, UUID householdId) {
        // Locked, as switching Save up for it on locks it, so neither slips past the other (D4).
        UUID found =
                bills.findByIdAndHouseholdIdForUpdate(billId, householdId)
                        .orElseThrow(() -> new NotFoundException("no such bill"))
                        .id();
        // Switched off this month still counts its share this month, so it still refuses (L6).
        if (bills.isSavingUp(
                found, householdId, java.time.YearMonth.now(java.time.ZoneOffset.UTC).atDay(1))) {
            throw new ConflictException(
                    ErrorCode.SAVE_UP_PAYS_A_DEBT, "a bill that saves up cannot pay off a debt");
        }
        return found;
    }

    /** Where the linked bill is paid, for a debt that has no address of its own. */
    public Optional<String> billPayUrl(UUID billId, UUID householdId) {
        return bills.findByIdAndHouseholdId(billId, householdId).flatMap(Bill::payUrl);
    }

    /**
     * The real movement a payment points at.
     *
     * <p>Resolved by the same path a plain transaction read uses, and <b>never taken on trust
     * because the debt happens to reference the account</b>: that is the shape of the second live
     * attack in the feature doc's threat model.
     */
    public UUID requireTransaction(UUID transactionId, UUID householdId) {
        UUID resolved =
                transactions
                        // Locked, so an attach to a bill or paycheck racing this link waits (#112).
                        .findByIdAndHouseholdIdForUpdate(transactionId, householdId)
                        .orElseThrow(() -> new NotFoundException("no such transaction"))
                        .id();
        if (incomeReceipts.existsRecordedBy(householdId, resolved)) {
            throw new ConflictException(
                    ErrorCode.TRANSACTION_RECORDED_BY_INCOME,
                    "a paycheck recorded this transaction");
        }
        // A goal's withdrawal or transfer is its own; a debt payment's recorded spending is
        // refused by the one-payment-per-transaction look-up in DebtPaymentService.link, with the
        // sharper code there.
        recorded.requireNotRecordedByGoal(householdId, resolved);
        recorded.requireNotLinkedToBillOrPaycheck(householdId, resolved);
        return resolved;
    }

    /**
     * The row a payment names as its own movement, when it can be one (#170): resolved and checked
     * as {@link #requireTransaction} does, and then money out, in the debt's currency, not half of
     * a transfer or a card payment, not a card's interest or fee, not split, and owned by nothing
     * else in the plan. The caller holds the row's lock (taken before the debt's).
     *
     * <p>Any row the household recorded passes: typed, imported or synced alike. What it may not be
     * is money something else already accounts for, because then the loan would be counted down by
     * money the plan counts somewhere else too.
     *
     * @throws NotFoundException for a row that is not this household's
     * @throws InvalidRequestException {@code plan-link-not-applicable} with {@code params.reason}
     *     {@code WRONG_DIRECTION}, {@code TRANSFER}, {@code CARD_PAYMENT}, {@code CARD_CHARGE} or
     *     {@code FOREIGN_CURRENCY}
     * @throws ConflictException {@code transaction-already-planned}, {@code transaction-split}, or
     *     the codes {@link #requireTransaction} answers
     */
    public Transaction requireSpendingRow(
            UUID transactionId, UUID householdId, Currency debtCurrency) {
        UUID resolved = requireTransaction(transactionId, householdId);
        Transaction row =
                transactions
                        .findByIdAndHouseholdId(resolved, householdId)
                        .orElseThrow(() -> new NotFoundException("no such transaction"));
        if (row.isTransfer()) {
            throw notApplicable("TRANSFER");
        }
        if (row.cardPaymentGroupId().isPresent()) {
            throw notApplicable("CARD_PAYMENT");
        }
        if (row.cardCharge().isPresent()) {
            throw notApplicable("CARD_CHARGE");
        }
        if (row.amount().signum() >= 0) {
            throw notApplicable("WRONG_DIRECTION");
        }
        if (!requireAccount(row.accountId(), householdId).currency().equals(debtCurrency)) {
            throw notApplicable("FOREIGN_CURRENCY");
        }
        if (linkable.isSplit(householdId, resolved)) {
            throw new ConflictException(
                    ErrorCode.TRANSACTION_SPLIT,
                    "a split row is several categories' spending; unsplit it first",
                    Map.of("reason", "split"));
        }
        if (linkable.isOwnedElsewhere(householdId, resolved)) {
            throw new ConflictException(
                    ErrorCode.TRANSACTION_ALREADY_PLANNED,
                    "something in the plan already owns this transaction");
        }
        return row;
    }

    /** A row of this household, read without a new check (the payment already names it). */
    public Transaction requireTransactionRow(UUID transactionId, UUID householdId) {
        return transactions
                .findByIdAndHouseholdId(transactionId, householdId)
                .orElseThrow(() -> new NotFoundException("no such transaction"));
    }

    private static InvalidRequestException notApplicable(String reason) {
        return new InvalidRequestException(
                ErrorCode.PLAN_LINK_NOT_APPLICABLE,
                "this transaction cannot be a debt payment",
                Map.of("field", "transactionId", "reason", reason));
    }

    /** The bill occurrence a payment was recorded from. Same resolution, same reason. */
    public BillOccurrence requireOccurrence(UUID occurrenceId, UUID householdId) {
        return occurrences
                .findByIdAndHouseholdId(occurrenceId, householdId)
                .orElseThrow(() -> new NotFoundException("no such bill occurrence"));
    }
}
