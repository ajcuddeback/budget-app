package com.budgetowl.transaction.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.common.AmountText;
import com.budgetowl.common.CalendarRange;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.payee.domain.Payee;
import com.budgetowl.payee.persistence.PayeeRepository;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionRepository;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * "Already recorded?" (#115): the rows a client should ask about before it saves one.
 *
 * <p><b>The definition</b> is the file import's resemblance (docs/features/file-import.md rule 9,
 * tier 2) with one more condition. Import judges a statement line against hand-typed rows by
 * account, amount and {@link #WINDOW_DAYS} days, and has no payee to compare, because a bank's text
 * is not what a person typed. Here both sides were typed by the household, so the payee must be the
 * same too (or both absent). {@code ImportClassifier} reads {@link #WINDOW_DAYS} for its window, so
 * the two cannot drift apart.
 *
 * <p>Read-only and open to any member; the account is looked up through the caller's household
 * ({@code 404} otherwise) and every query names it. A payee that has never been recorded cannot
 * match anything, and asking does not create it. Nothing is logged but ids.
 */
@Service
public class DuplicateCheckService {

    /** Days either side of the date. Shared with the import's tier-2 resemblance. */
    public static final int WINDOW_DAYS = 3;

    /** The most rows returned; more are summarised by {@code truncated}. */
    public static final int MAXIMUM = 10;

    /** Rows read from the window before ordering; far above any real ledger. */
    private static final int WINDOW_BOUND = 1000;

    private static final UUID NO_ROW = new UUID(0L, 0L);

    private final MembershipService memberships;
    private final AccountRepository accounts;
    private final PayeeRepository payees;
    private final TransactionRepository transactions;

    public DuplicateCheckService(
            MembershipService memberships,
            AccountRepository accounts,
            PayeeRepository payees,
            TransactionRepository transactions) {
        this.memberships = memberships;
        this.accounts = accounts;
        this.payees = payees;
        this.transactions = transactions;
    }

    /**
     * @param amount signed, as the form would save it (the sign is part of the match: a $65 refund
     *     is not a $65 payment)
     * @param payeeName as typed; null or blank for none
     * @param excludeId a row to leave out, for the edit form (the row itself); null for none
     * @throws NotFoundException for an account that is not this household's
     */
    @Transactional(readOnly = true)
    public DuplicateCheck check(
            UUID actorId,
            UUID accountId,
            String amount,
            LocalDate date,
            String payeeName,
            UUID excludeId) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        CalendarRange.within(date, "date");
        Account account =
                accounts.findByIdAndHouseholdId(accountId, householdId)
                        .orElseThrow(() -> new NotFoundException("no such account"));
        Money money =
                AmountText.parse(amount, account.currency(), AmountText.Sign.NON_ZERO, "amount");
        LocalDate from = date.minusDays(WINDOW_DAYS);
        LocalDate to = date.plusDays(WINDOW_DAYS);
        // The whole window, ordered and capped below; the bound only guards a pathological ledger.
        PageRequest page = PageRequest.of(0, WINDOW_BOUND);
        UUID excluded = excludeId == null ? NO_ROW : excludeId;

        List<Transaction> found;
        if (payeeName == null || payeeName.isBlank()) {
            found =
                    transactions.likelyDuplicatesWithoutPayee(
                            householdId, account.id(), money.amount(), from, to, excluded, page);
        } else {
            Payee payee = payees.findByName(householdId, payeeName.trim()).orElse(null);
            // A payee nobody has recorded cannot be on any row.
            found =
                    payee == null
                            ? List.of()
                            : transactions.likelyDuplicatesWithPayee(
                                    householdId,
                                    account.id(),
                                    money.amount(),
                                    from,
                                    to,
                                    payee.id(),
                                    excluded,
                                    page);
        }
        List<Transaction> rows = new ArrayList<>(found);
        rows.sort(
                java.util.Comparator.comparingLong(
                                (Transaction each) ->
                                        Math.abs(ChronoUnit.DAYS.between(each.date(), date)))
                        .thenComparing(Transaction::date)
                        .thenComparing(Transaction::id));
        boolean truncated = rows.size() > MAXIMUM;
        List<Transaction> shown = truncated ? rows.subList(0, MAXIMUM) : rows;

        Set<UUID> payeeIds = new HashSet<>();
        for (Transaction each : shown) {
            each.payeeId().ifPresent(payeeIds::add);
        }
        Map<UUID, String> names = new HashMap<>();
        if (!payeeIds.isEmpty()) {
            payees.findAllByHouseholdIdAndIdIn(householdId, payeeIds)
                    .forEach(each -> names.put(each.id(), each.name()));
        }
        List<DuplicateCheck.Likely> likely = new ArrayList<>(shown.size());
        for (Transaction each : shown) {
            likely.add(
                    new DuplicateCheck.Likely(
                            each.id(),
                            account.id(),
                            account.name(),
                            each.date(),
                            Money.of(each.amount(), account.currency()),
                            each.payeeId().map(names::get).orElse(null),
                            each.status().name(),
                            each.isTransfer(),
                            (int) ChronoUnit.DAYS.between(date, each.date())));
        }
        return new DuplicateCheck(WINDOW_DAYS, likely, truncated);
    }
}
