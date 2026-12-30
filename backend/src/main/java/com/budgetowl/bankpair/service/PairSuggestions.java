package com.budgetowl.bankpair.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bankpair.domain.BankAutoPair;
import com.budgetowl.bankpair.domain.PairMatcher;
import com.budgetowl.bankpair.domain.PairMatcher.RowPair;
import com.budgetowl.bankpair.persistence.BankAutoPairRepository;
import com.budgetowl.bankpair.persistence.BankPairRowRepository;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transaction.service.TransactionService;
import com.budgetowl.transaction.service.TransactionView;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The likely other half of a synced row, for the hand pairing's list (<em>"This is a
 * transfer…"</em>, file-import.md rule 12 as amended by ADR-0082's 2026-12-30 amendment).
 * Read-only: it suggests and never pairs, and the person still taps a row and the button.
 *
 * <p><b>Only for a row a bank sync wrote, and only synced rows are suggested</b>: a typed or
 * imported row keeps rule 12 (nothing suggests a partner for it), because it is often the same
 * money a bank row records again.
 *
 * <p>A suggestion is a row the pair would accept and the matcher would take: synced, unattached
 * ({@link BankPairRowRepository#CANDIDATES}), in another open account of the same currency, equal
 * and opposite ({@code compareTo}), dated at most {@link #DAYS_EITHER_WAY} days either way, and
 * never a pair somebody undid or split ({@code bank_auto_pairs}, the refusal memory). Nearest date
 * first, so the ones within {@link PairMatcher#WINDOW_DAYS} lead. Every read names the caller's
 * verified household: another household's row is {@code 404}. Any member may read.
 */
@Service
public class PairSuggestions {

    /** How far either way an equal and opposite row is still suggested, after the near ones. */
    static final int DAYS_EITHER_WAY = 31;

    /** The most suggested. */
    static final int MAXIMUM = 10;

    private final MembershipService memberships;
    private final TransactionRepository transactions;
    private final AccountRepository accounts;
    private final BankPairRowRepository rows;
    private final BankAutoPairRepository pairs;
    private final TransactionService ledger;

    public PairSuggestions(
            MembershipService memberships,
            TransactionRepository transactions,
            AccountRepository accounts,
            BankPairRowRepository rows,
            BankAutoPairRepository pairs,
            TransactionService ledger) {
        this.memberships = memberships;
        this.transactions = transactions;
        this.accounts = accounts;
        this.rows = rows;
        this.pairs = pairs;
        this.ledger = ledger;
    }

    /**
     * @throws NotFoundException for a row that is not this household's
     */
    @Transactional(readOnly = true)
    public List<TransactionView> suggestions(UUID actorId, UUID transactionId) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        Transaction row =
                transactions
                        .findByIdAndHouseholdId(transactionId, householdId)
                        .orElseThrow(() -> new NotFoundException("no such transaction"));
        if (!row.isFromBank() || row.isTransfer() || row.isBalanceCorrection()) {
            return List.of();
        }
        Map<UUID, Account> open =
                accounts.findEveryByHouseholdId(householdId).stream()
                        .filter(account -> !account.isArchived())
                        .collect(Collectors.toMap(Account::id, Function.identity()));
        Account own = open.get(row.accountId());
        if (own == null) {
            return List.of();
        }
        LocalDate from = row.date().minusDays(DAYS_EITHER_WAY);
        LocalDate to = row.date().plusDays(DAYS_EITHER_WAY);
        // The row itself must be one the pair would take: unattached, as the matcher reads it.
        if (rows.stillCandidates(householdId, open.keySet(), from, List.of(row.id())).isEmpty()) {
            return List.of();
        }
        List<Transaction> found =
                rows.candidates(householdId, open.keySet(), from).stream()
                        .filter(other -> !other.id().equals(row.id()))
                        .filter(other -> !other.accountId().equals(row.accountId()))
                        .filter(
                                other ->
                                        open.get(other.accountId())
                                                .currency()
                                                .equals(own.currency()))
                        .filter(other -> other.amount().compareTo(row.amount().negate()) == 0)
                        .filter(other -> !other.date().isAfter(to))
                        .toList();
        if (found.isEmpty()) {
            return List.of();
        }
        Set<RowPair> refused = new HashSet<>();
        List<UUID> named = new java.util.ArrayList<>();
        named.add(row.id());
        found.forEach(other -> named.add(other.id()));
        for (BankAutoPair pair : pairs.naming(householdId, named)) {
            refused.add(RowPair.of(pair.outTransactionId(), pair.inTransactionId()));
        }
        List<Transaction> kept =
                found.stream()
                        .filter(other -> !refused.contains(RowPair.of(row.id(), other.id())))
                        .sorted(
                                Comparator.comparingLong(
                                                (Transaction other) ->
                                                        Math.abs(
                                                                ChronoUnit.DAYS.between(
                                                                        row.date(), other.date())))
                                        .thenComparing(Transaction::date)
                                        .thenComparing(Transaction::id))
                        .limit(MAXIMUM)
                        .toList();
        if (kept.isEmpty()) {
            return List.of();
        }
        Map<UUID, TransactionView> views = new HashMap<>();
        ledger.rowsOf(householdId, kept).forEach(view -> views.put(view.id(), view));
        return kept.stream().map(other -> views.get(other.id())).filter(v -> v != null).toList();
    }
}
