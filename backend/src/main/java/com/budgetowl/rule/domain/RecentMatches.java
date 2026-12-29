package com.budgetowl.rule.domain;

import com.budgetowl.rule.domain.RuleMatcher.Candidate;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * What each rule matched lately, for the Rules page (docs/features/rules.md, rule 4): how many of
 * the recent rows it meets, and the newest of them.
 *
 * <p>Plain Java with no database and no clock: the caller reads the rows once, newest first, and
 * this matches them in memory with {@link RuleMatcher}, so no rule costs a query of its own.
 */
public final class RecentMatches {

    private RecentMatches() {}

    /**
     * One recent row as the ledger holds it.
     *
     * @param amount signed: money out is negative
     * @param payeeName the payee the row has now, after any rule renamed it
     */
    public record Row(
            LocalDate date, BigDecimal amount, String currency, UUID accountId, String payeeName) {

        public Row {
            Objects.requireNonNull(date, "date");
            Objects.requireNonNull(amount, "amount");
            Objects.requireNonNull(currency, "currency");
        }

        /** Ids only: the payee and amount are somebody's spending. */
        @Override
        public String toString() {
            return "Row[" + date + "]";
        }
    }

    /**
     * How many rows a rule met, and the newest one, or none.
     *
     * @param latest the newest row it met; empty when {@code count} is zero
     */
    public record Recent(int count, Optional<Row> latest) {

        public static final Recent NONE = new Recent(0, Optional.empty());

        public Recent {
            Objects.requireNonNull(latest, "latest");
            boolean none = count == 0;
            if (count < 0 || none != latest.isEmpty()) {
                throw new IllegalArgumentException("a count needs its latest row");
            }
        }

        Recent plus(Row row) {
            return new Recent(count + 1, latest.isPresent() ? latest : Optional.of(row));
        }
    }

    /**
     * The categorise rules: each row counts for the <b>first</b> rule it meets, in the order they
     * are tried (transaction-rules.md rule 3), so a rule another one shadows meets none. The ledger
     * keeps a row's payee after a rule renamed it, so a row whose payee is exactly a rule's new
     * name counts for the first rule that renames to it, when no rule meets it as it is.
     *
     * @param ordered the rules in the order they are tried
     * @param rows newest first
     * @return every rule's figure, in {@code ordered}'s order; a rule that met nothing has {@link
     *     Recent#NONE}
     */
    public static Map<UUID, Recent> firstMatch(List<Candidate> ordered, List<Row> rows) {
        Map<UUID, Recent> found = new LinkedHashMap<>();
        Map<String, UUID> renamedTo = new HashMap<>();
        for (Candidate rule : ordered) {
            found.put(rule.id(), Recent.NONE);
            if (rule.renameTo() != null && !rule.renameTo().isBlank()) {
                renamedTo.putIfAbsent(RuleMatcher.fold(rule.renameTo()), rule.id());
            }
        }
        if (ordered.isEmpty()) {
            return found;
        }
        RuleMatcher matcher = RuleMatcher.of(ordered);
        for (Row row : rows) {
            UUID met =
                    matcher.first(row.payeeName(), row.accountId(), row.amount())
                            .map(Candidate::id)
                            .orElseGet(() -> renamed(renamedTo, row.payeeName()));
            if (met != null) {
                found.merge(met, Recent.NONE, (was, none) -> was.plus(row));
            }
        }
        return found;
    }

    /**
     * A bill's statement names: money out only, and every name a row meets counts it, never just
     * the first, so a name two bills share is seen by both (ADR-0083).
     *
     * @param names each a {@link Candidate} with only its match, its text and its account
     * @param rows newest first
     */
    public static Map<UUID, Recent> everyMatch(List<Candidate> names, List<Row> rows) {
        Map<UUID, Recent> found = new LinkedHashMap<>();
        names.forEach(name -> found.put(name.id(), Recent.NONE));
        if (names.isEmpty()) {
            return found;
        }
        RuleMatcher matcher = RuleMatcher.of(names);
        for (Row row : rows) {
            if (row.amount().signum() >= 0) {
                continue;
            }
            for (Candidate name : matcher.all(row.payeeName(), row.accountId(), row.amount())) {
                found.merge(name.id(), Recent.NONE, (was, none) -> was.plus(row));
            }
        }
        return found;
    }

    private static UUID renamed(Map<String, UUID> renamedTo, String payee) {
        if (payee == null || payee.isBlank() || renamedTo.isEmpty()) {
            return null;
        }
        return renamedTo.get(RuleMatcher.fold(payee));
    }
}
