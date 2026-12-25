package com.budgetowl.bank.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.bank.domain.ChangedAmount;
import com.budgetowl.bank.persistence.BankFeedStore;
import com.budgetowl.bank.persistence.RecordedRows;
import com.budgetowl.rule.domain.RuleMatcher.Candidate;
import com.budgetowl.rule.service.RuleBook;
import com.budgetowl.transaction.domain.Transaction;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Rule 22a: "Same one?" for a bank row whose amount is not the one typed, after tier 2's exact
 * match has had first pick. Only a recorded row with no bank line of its own (nothing synced,
 * adopted or imported) qualifies, and only with a matching payee ({@link ChangedAmount}).
 *
 * <p>It asks; it never writes a row or changes one. What an answer does is {@link
 * BankMatchService}'s.
 */
@Component
class ChangedAmountQuestions {

    private final RecordedRows recorded;
    private final RuleBook rules;

    ChangedAmountQuestions(RecordedRows recorded, RuleBook rules) {
        this.recorded = recorded;
        this.rules = rules;
    }

    /**
     * A sync's rows that tier 2 left unmatched, each to the recorded row it most likely is.
     *
     * @param rest the rows by their position in the sync's list
     * @param taken recorded rows already spoken for: tier 1, tier 2 or an open question
     */
    Map<Integer, UUID> resembling(
            Account account, Map<Integer, BankRowWriter.Line> rest, Set<UUID> taken) {
        if (rest.isEmpty()) {
            return Map.of();
        }
        LocalDate from = null;
        LocalDate to = null;
        for (BankRowWriter.Line line : rest.values()) {
            from = from == null || line.date().isBefore(from) ? line.date() : from;
            to = to == null || line.date().isAfter(to) ? line.date() : to;
        }
        List<RecordedRows.Row> candidates =
                recorded
                        .near(
                                account.householdId(),
                                account.id(),
                                from.minusDays(ChangedAmount.WINDOW_DAYS),
                                to.plusDays(ChangedAmount.WINDOW_DAYS))
                        .stream()
                        .filter(row -> !taken.contains(row.id()))
                        .toList();
        if (candidates.isEmpty()) {
            return Map.of();
        }
        RuleBook.Book book = rules.load(account.householdId());
        List<ChangedAmount.Bank> rows = new ArrayList<>(rest.size());
        rest.forEach(
                (position, line) ->
                        rows.add(
                                new ChangedAmount.Bank(
                                        position,
                                        line.date(),
                                        line.amount(),
                                        names(book, line.payee(), account.id(), line.amount()))));
        rows.sort(java.util.Comparator.comparingInt(ChangedAmount.Bank::position));
        Map<Integer, UUID> matched = new HashMap<>();
        ChangedAmount.match(rows, recordedItems(candidates))
                .forEach((row, candidate) -> matched.put(row, candidates.get(candidate).id()));
        return matched;
    }

    /**
     * Rule 28a's other way round: rows just recorded that tier 2 left unmatched, each to the synced
     * row it most likely is.
     *
     * @return each recorded row's position in {@code typed} to its synced row's in {@code synced}
     */
    Map<Integer, Integer> recordedAfter(
            UUID householdId, List<Transaction> typed, List<BankFeedStore.Unasked> synced) {
        if (typed.isEmpty() || synced.isEmpty()) {
            return Map.of();
        }
        Map<UUID, RecordedRows.Row> unmatched = new HashMap<>();
        recorded.unmatched(householdId, typed.stream().map(Transaction::id).toList())
                .forEach(row -> unmatched.put(row.id(), row));
        List<ChangedAmount.Recorded> mine = new ArrayList<>();
        for (int index = 0; index < typed.size(); index++) {
            RecordedRows.Row row = unmatched.get(typed.get(index).id());
            if (row != null) {
                mine.add(
                        new ChangedAmount.Recorded(
                                index, row.date(), row.amount(), row.payeeName()));
            }
        }
        if (mine.isEmpty()) {
            return Map.of();
        }
        List<ChangedAmount.Bank> theirs = new ArrayList<>(synced.size());
        for (int index = 0; index < synced.size(); index++) {
            BankFeedStore.Unasked row = synced.get(index);
            // A synced row's payee is already the one the household's rules gave it.
            theirs.add(
                    new ChangedAmount.Bank(
                            index,
                            row.date(),
                            row.amount(),
                            row.payee() == null ? List.of() : List.of(row.payee())));
        }
        Map<Integer, Integer> matched = new HashMap<>();
        ChangedAmount.match(theirs, mine).forEach((bank, row) -> matched.put(row, bank));
        return matched;
    }

    /**
     * Whether a question's two rows are still close and the payee still matches, read as they are
     * now. The caller has already found the amounts are not simply equal within tier 2's days.
     */
    boolean stillClose(
            UUID householdId,
            UUID accountId,
            LocalDate bankDate,
            BigDecimal bankAmount,
            String bankPayee,
            LocalDate recordedDate,
            BigDecimal recordedAmount,
            String recordedPayee) {
        if (!ChangedAmount.close(bankDate, bankAmount, recordedDate, recordedAmount)) {
            return false;
        }
        return ChangedAmount.payeeMatches(
                names(rules.load(householdId), bankPayee, accountId, bankAmount), recordedPayee);
    }

    /** What keeps the row's amount where it is, or null when Same one may change it. */
    String amountHeldBy(UUID householdId, UUID transactionId) {
        return recorded.amountHolds(householdId, List.of(transactionId)).get(transactionId);
    }

    /** The bank's payee text, and the name a household rule gives it if one renames it. */
    private static List<String> names(
            RuleBook.Book book, String payee, UUID accountId, BigDecimal amount) {
        if (payee == null) {
            return List.of();
        }
        String renamed = book.place(payee, accountId, amount).map(Candidate::renameTo).orElse(null);
        return renamed == null ? List.of(payee) : List.of(payee, renamed);
    }

    private static List<ChangedAmount.Recorded> recordedItems(List<RecordedRows.Row> rows) {
        List<ChangedAmount.Recorded> items = new ArrayList<>(rows.size());
        for (int index = 0; index < rows.size(); index++) {
            RecordedRows.Row row = rows.get(index);
            items.add(new ChangedAmount.Recorded(index, row.date(), row.amount(), row.payeeName()));
        }
        return items;
    }
}
