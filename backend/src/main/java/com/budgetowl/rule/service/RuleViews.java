package com.budgetowl.rule.service;

import com.budgetowl.checkin.domain.RuleMatchKind;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** What the Rules screen reads (docs/features/transaction-rules.md, API). Amounts are strings. */
public final class RuleViews {

    private RuleViews() {}

    /**
     * One rule, in its place in the order.
     *
     * @param payeeId set for a rule from the check-in, which follows that payee's name
     * @param matchText the rule's text, or the payee's current name for a payee rule
     * @param lastRun the latest Apply to past rows not undone, or null
     */
    public record RuleView(
            UUID id,
            int position,
            RuleMatchKind matchKind,
            String matchText,
            UUID payeeId,
            UUID accountId,
            String accountName,
            String amountMin,
            String amountMax,
            UUID categoryId,
            String categoryName,
            boolean categoryArchived,
            String renameTo,
            RunView lastRun,
            long version,
            UUID investmentId,
            String investmentName) {

        @Override
        public String toString() {
            return "RuleView[id=" + id + "]";
        }
    }

    /** A run of Apply to past rows. */
    public record RunView(UUID id, int filed, Instant createdAt) {}

    /** What Apply to past rows would do. Writes nothing. */
    public record ApplyPreview(int count, boolean more, int limit, List<PastRowView> rows) {

        @Override
        public String toString() {
            return "ApplyPreview[count=" + count + "]";
        }
    }

    /** A row Apply to past rows would file. */
    public record PastRowView(
            UUID id, UUID accountId, LocalDate date, String amount, String payeeName) {

        @Override
        public String toString() {
            return "PastRowView[id=" + id + "]";
        }
    }

    /** What an undo put back, and what it left because someone had changed it since. */
    public record UndoView(int restored, int leftAlone) {}

    static String plain(BigDecimal amount) {
        return amount == null
                ? null
                : amount.setScale(4, java.math.RoundingMode.UNNECESSARY).toPlainString();
    }
}
