package com.budgetowl.bankmatch.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bankmatch.persistence.BankRowRepository;
import com.budgetowl.common.AmountText;
import com.budgetowl.common.CalendarRange;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transaction.service.TransactionService;
import com.budgetowl.transaction.service.TransactionView;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * "Use the bank's row" (rule 30 of docs/features/bank-connections.md): what an action that records
 * money may use instead of recording a second row, and the claim that uses it.
 *
 * <p>Claiming only locks and verifies. Linking the row stays with the action, which stores it as
 * linked, not recorded, so undoing the action detaches and never deletes (ADR-0045).
 */
@Service
public class BankRows {

    /** How far a bank row's date may be from the action's. */
    static final int DAYS = 3;

    private static final int MAXIMUM_PER_LEG = 10;

    private final MembershipService memberships;
    private final AccountRepository accounts;
    private final TransactionRepository transactions;
    private final BankRowRepository rows;
    private final TransactionService ledger;
    private final BankMatchTokens tokens;

    public BankRows(
            MembershipService memberships,
            AccountRepository accounts,
            TransactionRepository transactions,
            BankRowRepository rows,
            TransactionService ledger,
            BankMatchTokens tokens) {
        this.memberships = memberships;
        this.accounts = accounts;
        this.transactions = transactions;
        this.rows = rows;
        this.ledger = ledger;
        this.tokens = tokens;
    }

    /** One account's side of an action the person is about to take. */
    public record Leg(UUID accountId, String amount, LocalDate date) {

        @Override
        public String toString() {
            return "Leg[accountId=" + accountId + ", date=" + date + "]";
        }
    }

    /** A row that could be used, and the token that asks for it. */
    public record Candidate(String token, TransactionView row) {

        @Override
        public String toString() {
            return "Candidate[transactionId=" + row.id() + "]";
        }
    }

    /** The candidates for one leg, closest date first. */
    public record LegCandidates(UUID accountId, List<Candidate> candidates) {}

    /**
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException for an account that is not this household's
     */
    @Transactional(readOnly = true)
    public List<LegCandidates> candidates(UUID actorId, List<Leg> legs) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        List<LegCandidates> found = new ArrayList<>(legs.size());
        for (int i = 0; i < legs.size(); i++) {
            Leg leg = legs.get(i);
            Account account =
                    accounts.findByIdAndHouseholdId(leg.accountId(), householdId)
                            .orElseThrow(() -> new NotFoundException("no such account"));
            LocalDate date = CalendarRange.within(leg.date(), "legs[" + i + "].date");
            BigDecimal amount =
                    AmountText.parse(
                                    leg.amount(),
                                    account.currency(),
                                    AmountText.Sign.NON_ZERO,
                                    "legs[" + i + "].amount")
                            .amount();
            List<Transaction> matches =
                    rows
                            .unattached(
                                    householdId,
                                    account.id(),
                                    amount,
                                    date.minusDays(DAYS),
                                    date.plusDays(DAYS))
                            .stream()
                            .sorted(
                                    Comparator.comparingLong(
                                            (Transaction row) -> daysApart(row.date(), date)))
                            .limit(MAXIMUM_PER_LEG)
                            .toList();
            found.add(new LegCandidates(account.id(), offers(householdId, matches)));
        }
        return found;
    }

    private List<Candidate> offers(UUID householdId, List<Transaction> matches) {
        Map<UUID, Transaction> byId = new LinkedHashMap<>();
        matches.forEach(row -> byId.put(row.id(), row));
        return ledger.rowsOf(householdId, matches).stream()
                .map(
                        view ->
                                new Candidate(
                                        tokens.issue(
                                                householdId,
                                                view.id(),
                                                byId.get(view.id()).version()),
                                        view))
                .toList();
    }

    /**
     * Locks every row the tokens name, in id order, and checks each is still what was offered: the
     * same version, still unattached and within 3 days of {@code date}. Account and amount are
     * checked as each leg takes its row. Call it after the account locks and before any debt or
     * bill lock.
     *
     * @param householdId the caller's verified household
     * @param offered the tokens; null or empty claims nothing
     * @throws com.budgetowl.common.ConflictException {@code bank-match-stale}
     * @throws NotFoundException for a token of another household
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public ClaimedRows claim(UUID householdId, List<String> offered, LocalDate date) {
        if (offered == null || offered.isEmpty()) {
            return ClaimedRows.none();
        }
        if (date == null) {
            throw new InvalidRequestException(
                    com.budgetowl.common.ErrorCode.VALIDATION_FAILED,
                    "a date is required",
                    Map.of("field", "date"));
        }
        List<BankMatchTokens.Offer> offers =
                offered.stream()
                        .map(token -> tokens.read(householdId, token))
                        .sorted(Comparator.comparing(BankMatchTokens.Offer::transactionId))
                        .toList();
        Set<UUID> seen = new HashSet<>();
        List<Transaction> claimed = new ArrayList<>(offers.size());
        for (BankMatchTokens.Offer offer : offers) {
            if (!seen.add(offer.transactionId())) {
                throw BankMatchTokens.stale();
            }
            Transaction row =
                    transactions
                            .findByIdAndHouseholdIdForUpdate(offer.transactionId(), householdId)
                            .orElseThrow(BankMatchTokens::stale);
            // A query after the lock: whoever held it has committed, so its link is visible.
            boolean unattached =
                    rows
                            .unattached(
                                    householdId,
                                    row.accountId(),
                                    row.amount(),
                                    date.minusDays(DAYS),
                                    date.plusDays(DAYS))
                            .stream()
                            .anyMatch(other -> other.id().equals(row.id()));
            if (row.version() != offer.version() || !unattached) {
                throw BankMatchTokens.stale();
            }
            claimed.add(row);
        }
        return new ClaimedRows(claimed);
    }

    /**
     * The rows these tokens name, locked in id order, whatever their state now. For telling a
     * repeat of a request that already used them from a stale offer, before claiming.
     *
     * @throws com.budgetowl.common.ConflictException {@code bank-match-stale}
     * @throws NotFoundException for a token of another household
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Transaction> lockNamed(UUID householdId, List<String> offered) {
        return offered.stream()
                .map(token -> tokens.read(householdId, token).transactionId())
                .sorted()
                .distinct()
                .map(
                        id ->
                                transactions
                                        .findByIdAndHouseholdIdForUpdate(id, householdId)
                                        .orElseThrow(BankMatchTokens::stale))
                .toList();
    }

    /**
     * Whether a leg is what a request with this date and note would have left: either a row its
     * tokens name, which keeps its own, or one the action recorded, never another bank row.
     */
    public static boolean writtenAs(Transaction leg, Set<UUID> named, LocalDate date, String note) {
        return named.contains(leg.id())
                || (!leg.isFromBank()
                        && leg.date().equals(date)
                        && sameNote(leg.note().orElse(null), note));
    }

    /** Whether two notes are stored alike: trimmed, and blank as none. */
    public static boolean sameNote(String stored, String sent) {
        String asStored = sent == null || sent.isBlank() ? null : sent.strip();
        return java.util.Objects.equals(stored, asStored);
    }

    /**
     * A single-leg action's row: it must be in {@code accountId} with exactly {@code signed}.
     *
     * @throws com.budgetowl.common.ConflictException {@code bank-match-stale}
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Transaction claimOne(
            UUID householdId, String token, UUID accountId, BigDecimal signed, LocalDate date) {
        return claim(householdId, List.of(token), date)
                .take(accountId, signed)
                .orElseThrow(BankMatchTokens::stale);
    }

    private static long daysApart(LocalDate one, LocalDate other) {
        return Math.abs(ChronoUnit.DAYS.between(one, other));
    }
}
