package com.budgetowl.rule.domain;

import com.budgetowl.checkin.domain.RuleMatchKind;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Which rule a row meets: the first, in order (docs/features/transaction-rules.md, rules 1 and 3).
 *
 * <p>Plain Java with no database and no clock. Text is compared lower-cased in {@link Locale#ROOT}
 * with {@code contains}, {@code startsWith} or {@code equals}, never as a pattern, so the cost is
 * linear in the text and no rule can be made to take long.
 */
public final class RuleMatcher {

    private final List<Candidate> ordered;

    private RuleMatcher(List<Candidate> ordered) {
        this.ordered = List.copyOf(ordered);
    }

    /**
     * @param ordered in the order they are tried
     */
    public static RuleMatcher of(List<Candidate> ordered) {
        return new RuleMatcher(ordered);
    }

    public boolean isEmpty() {
        return ordered.isEmpty();
    }

    /**
     * The first rule the row meets, or empty. A row with no payee meets none.
     *
     * @param amount signed; the range is on its size
     */
    public Optional<Candidate> first(String payee, UUID accountId, BigDecimal amount) {
        if (payee == null || payee.isBlank()) {
            return Optional.empty();
        }
        String text = fold(payee);
        BigDecimal size = amount == null ? null : amount.abs();
        for (Candidate rule : ordered) {
            if (rule.meets(text, accountId, size)) {
                return Optional.of(rule);
            }
        }
        return Optional.empty();
    }

    /**
     * Every rule the row meets, in order. A bill's statement names ask this rather than {@link
     * #first}: a name two bills share must be seen as two, never settled by order (ADR-0083).
     *
     * @param amount signed; the range is on its size
     */
    public List<Candidate> all(String payee, UUID accountId, BigDecimal amount) {
        if (payee == null || payee.isBlank()) {
            return List.of();
        }
        String text = fold(payee);
        BigDecimal size = amount == null ? null : amount.abs();
        return ordered.stream().filter(rule -> rule.meets(text, accountId, size)).toList();
    }

    /** How text is compared: trimmed and lower-cased, the same for a rule and a row. */
    public static String fold(String text) {
        return text.strip().toLowerCase(Locale.ROOT);
    }

    /**
     * One rule, ready to match.
     *
     * @param text already {@linkplain #fold folded}
     * @param categoryId what it files under when it may: null for a rename-only rule, or one whose
     *     category is archived
     * @param investmentId the investment a matching row is filed to as money moved, or null (#161):
     *     a contribution when money left the account, a withdrawal when it arrived
     */
    public record Candidate(
            UUID id,
            RuleMatchKind kind,
            String text,
            UUID accountId,
            BigDecimal amountMin,
            BigDecimal amountMax,
            UUID categoryId,
            String renameTo,
            UUID investmentId) {

        public Candidate {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(text, "text");
        }

        /** A rule that moves no money to an investment. */
        public Candidate(
                UUID id,
                RuleMatchKind kind,
                String text,
                UUID accountId,
                BigDecimal amountMin,
                BigDecimal amountMax,
                UUID categoryId,
                String renameTo) {
            this(id, kind, text, accountId, amountMin, amountMax, categoryId, renameTo, null);
        }

        boolean meets(String folded, UUID rowAccount, BigDecimal size) {
            if (accountId != null && !accountId.equals(rowAccount)) {
                return false;
            }
            if (amountMin != null && (size == null || size.compareTo(amountMin) < 0)) {
                return false;
            }
            if (amountMax != null && (size == null || size.compareTo(amountMax) > 0)) {
                return false;
            }
            return switch (kind) {
                case CONTAINS -> folded.contains(text);
                case STARTS_WITH -> folded.startsWith(text);
                case EXACT -> folded.equals(text);
            };
        }

        /** Whether meeting this rule changes anything. */
        public boolean acts() {
            return categoryId != null || renameTo != null || investmentId != null;
        }

        /** Ids only: the text is somebody's payee. */
        @Override
        public String toString() {
            return "Candidate[id=" + id + "]";
        }
    }
}
