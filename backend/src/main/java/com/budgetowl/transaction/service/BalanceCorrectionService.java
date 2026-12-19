package com.budgetowl.transaction.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.common.AmountText;
import com.budgetowl.common.CalendarRange;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.domain.TransactionStatus;
import com.budgetowl.transaction.persistence.TransactionRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Correct balance: makes an account match what the bank says, in one step, and leaves a trail
 * (docs/features/accounts.md, "Correct balance"; ADR-0065).
 *
 * <p>The server, never the client, works out the difference: it is the stated balance minus the
 * account's own balance at the end of {@code asOf}. One ledger row is written for it, {@code
 * CLEARED}, dated {@code asOf}, with no payee and no category and marked as a balance correction,
 * so every query that means real income or spending can leave it out.
 *
 * <p><b>It does not go through {@link TransactionService#create}.</b> That path resolves payees and
 * categories and publishes {@code TransactionsCreated}, which lets a bill's charge rule claim the
 * row. A correction is not a payment and must never settle anything.
 *
 * <p><b>The write locks the account row and nothing else</b>, so it sits at the top of the
 * documented lock order, and two corrections to the same figure at once record one row: the second
 * finds the balance already matching.
 *
 * <p><b>Nothing here logs an amount or a note.</b> The audit line carries ids only.
 */
@Service
public class BalanceCorrectionService {

    private static final Logger log = LoggerFactory.getLogger(BalanceCorrectionService.class);

    /** The stored amount is {@code NUMERIC(19,4)}: strictly less than this in magnitude. */
    private static final BigDecimal LIMIT = BigDecimal.TEN.pow(15);

    /** The last day a transaction may be dated ({@link CalendarRange}); "every row" ends here. */
    private static final LocalDate END_OF_TIME = LocalDate.of(9999, 12, 31);

    private final TransactionRepository transactions;
    private final AccountRepository accounts;
    private final MembershipService memberships;
    private final TransactionService views;
    private final Clock clock;

    public BalanceCorrectionService(
            TransactionRepository transactions,
            AccountRepository accounts,
            MembershipService memberships,
            TransactionService views,
            Clock clock) {
        this.transactions = transactions;
        this.accounts = accounts;
        this.memberships = memberships;
        this.views = views;
        this.clock = clock;
    }

    /**
     * The figures a correction would have, writing nothing. Any member may ask, a {@code VIEWER}
     * included.
     *
     * @throws NotFoundException for an account that is not this household's
     * @throws ConflictException {@code account-archived}
     * @throws InvalidRequestException {@code validation-failed} naming {@code statedBalance} or
     *     {@code asOf}; {@code balance-out-of-range}
     */
    @Transactional(readOnly = true)
    public BalanceCorrection preview(UUID actorId, NewBalanceCorrection requested) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        UUID householdId = membership.household().id();
        Account account =
                accounts.findByIdAndHouseholdId(requested.accountId(), householdId)
                        .orElseThrow(() -> new NotFoundException("no such account"));
        return work(householdId, account, requested, false, actorId);
    }

    /**
     * Records the correction.
     *
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException for an account that is not this household's
     * @throws ConflictException {@code account-archived}
     * @throws InvalidRequestException {@code balance-already-matches}, {@code
     *     balance-out-of-range}, or {@code validation-failed}
     */
    @Transactional
    public BalanceCorrection record(UUID actorId, NewBalanceCorrection requested) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        // The lock is taken before the balance is read: a second correction waits here, then finds
        // the balance already matching.
        Account account =
                accounts.findByIdAndHouseholdIdForUpdate(requested.accountId(), householdId)
                        .orElseThrow(() -> new NotFoundException("no such account"));
        return work(householdId, account, requested, true, actorId);
    }

    private BalanceCorrection work(
            UUID householdId,
            Account account,
            NewBalanceCorrection requested,
            boolean write,
            UUID actorId) {
        if (account.isArchived()) {
            throw new ConflictException(
                    ErrorCode.ACCOUNT_ARCHIVED,
                    "the account is archived; un-archive it to correct its balance");
        }
        LocalDate asOf = asOf(requested.asOf());
        Money stated =
                AmountText.parse(
                        requested.statedBalance(),
                        account.currency(),
                        AmountText.Sign.SIGNED,
                        "statedBalance");
        if (stated.amount().abs().compareTo(LIMIT) >= 0) {
            throw invalid("a balance may have at most 15 integer digits", "statedBalance");
        }

        Money opening = account.openingBalance();
        UUID accountId = account.id();
        Money balanceAsOf = opening.plus(sumUpTo(householdId, accountId, asOf, account));
        Money difference = stated.minus(balanceAsOf);
        if (difference.amount().abs().compareTo(LIMIT) >= 0) {
            throw new InvalidRequestException(
                    ErrorCode.BALANCE_OUT_OF_RANGE,
                    "the correction is too large to store",
                    Map.of("field", "statedBalance"));
        }
        if (write && difference.isZero()) {
            throw new InvalidRequestException(
                    ErrorCode.BALANCE_ALREADY_MATCHES,
                    "the account already holds that balance at the end of that day",
                    Map.of());
        }

        boolean later = transactions.existsAfter(householdId, accountId, asOf);
        Money current =
                opening.plus(sumUpTo(householdId, accountId, END_OF_TIME, account))
                        .plus(difference);

        if (!write) {
            return new BalanceCorrection(
                    account.currency(),
                    asOf,
                    balanceAsOf,
                    stated,
                    difference,
                    current,
                    later,
                    null);
        }

        Transaction row = Transaction.of(account, asOf, difference, TransactionStatus.CLEARED);
        row.annotate(requested.note());
        row.correctedBalance();
        Transaction saved = transactions.saveAndFlush(row);
        log.info(
                "balance correction recorded householdId={} accountId={} transactionId={}"
                        + " byUserId={}",
                householdId,
                accountId,
                saved.id(),
                actorId);
        TransactionView view = views.rowsOf(householdId, List.of(saved)).getFirst();
        return new BalanceCorrection(
                account.currency(), asOf, balanceAsOf, stated, difference, current, later, view);
    }

    private Money sumUpTo(UUID householdId, UUID accountId, LocalDate asOf, Account account) {
        return Money.of(transactions.sumUpTo(householdId, accountId, asOf), account.currency());
    }

    /** Today by default; no later than tomorrow, the one day of slack for a household east. */
    private LocalDate asOf(LocalDate requested) {
        LocalDate today = LocalDate.now(clock);
        if (requested == null) {
            return today;
        }
        if (requested.isAfter(today.plusDays(1))) {
            throw invalid("a balance cannot be stated for a date in the future", "asOf");
        }
        return CalendarRange.within(requested, "asOf");
    }

    private static InvalidRequestException invalid(String detail, String field) {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED, detail, Map.of("field", field));
    }
}
