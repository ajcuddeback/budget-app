package com.budgetowl.goal.service;

import com.budgetowl.common.Change;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.UUID;

/**
 * What the web layer hands {@link GoalService}: plain values, amounts still as the strings the
 * client sent, so that parsing and the scale check against the goal's currency happen in one place.
 *
 * <p>Every {@code toString} is redacted. These carry names, amounts and notes, and a record prints
 * every component.
 */
public final class GoalCommands {

    private GoalCommands() {}

    /**
     * A goal to create.
     *
     * @param currency only without {@code accountId}: when an account is named, it owns the
     *     currency
     * @param monthlyContribution creates the plan's first step at the current period
     */
    public record NewGoal(
            String name,
            String targetAmount,
            YearMonth targetMonth,
            String startingAmount,
            String monthlyContribution,
            String currency,
            UUID accountId) {

        @Override
        public String toString() {
            return "NewGoal[targetMonth=" + targetMonth + "]";
        }
    }

    /**
     * A partial update. A {@code null} string is "not mentioned"; the two {@link Change} fields
     * also distinguish "clear it".
     *
     * @param monthlyContribution the plan from {@code fromPeriod} on, or null to leave the plan
     * @param fromPeriod the month the plan changes from; null is the current month
     */
    public record GoalChanges(
            String name,
            String targetAmount,
            Change<YearMonth> targetMonth,
            String startingAmount,
            Change<UUID> accountId,
            String monthlyContribution,
            YearMonth fromPeriod,
            long version) {

        @Override
        public String toString() {
            return "GoalChanges[version=" + version + "]";
        }
    }

    /**
     * A contribution to record. Signed: negative is a withdrawal.
     *
     * @param fromAccountId optional, positive amounts only: the account the money came from. A
     *     transfer into the account the goal is kept in is recorded with it, or nothing more when
     *     it is that account (docs/features/money-flow.md, step 3)
     * @param intoAccountId optional (#89), withdrawals only: the account the money went into. The
     *     mirror of {@code fromAccountId}: a transfer out of the account the goal is kept in, or,
     *     for a goal kept in no account, a money-in transaction in this one; nothing more when it
     *     is the account the goal is kept in. Absent records the withdrawal alone, as before
     */
    public record NewContribution(
            String amount,
            LocalDate date,
            String note,
            UUID transactionId,
            UUID fromAccountId,
            UUID intoAccountId,
            java.util.List<String> bankMatchTokens) {

        /** A contribution that uses no bank row. */
        public NewContribution(
                String amount,
                LocalDate date,
                String note,
                UUID transactionId,
                UUID fromAccountId,
                UUID intoAccountId) {
            this(amount, date, note, transactionId, fromAccountId, intoAccountId, null);
        }

        /** A contribution that names no destination: every caller before #89. */
        public NewContribution(
                String amount,
                LocalDate date,
                String note,
                UUID transactionId,
                UUID fromAccountId) {
            this(amount, date, note, transactionId, fromAccountId, null);
        }

        @Override
        public String toString() {
            return "NewContribution[date="
                    + date
                    + ", linked="
                    + (transactionId != null)
                    + ", fromAccountId="
                    + fromAccountId
                    + ", intoAccountId="
                    + intoAccountId
                    + "]";
        }
    }

    /** A correction to a contribution. */
    public record ContributionChanges(
            String amount,
            LocalDate date,
            Change<String> note,
            Change<UUID> transactionId,
            long version) {

        @Override
        public String toString() {
            return "ContributionChanges[version=" + version + "]";
        }
    }

    /**
     * What the goal-bound preview substitutes before projecting. Each absent field keeps the goal's
     * own value, so the edit dialog and the plan dialog share one preview.
     *
     * @param monthlyAmount the plan from the current period on, or null to keep the plan
     */
    public record GoalPreview(
            String monthlyAmount,
            String targetAmount,
            String startingAmount,
            Change<YearMonth> targetMonth) {

        @Override
        public String toString() {
            return "GoalPreview[]";
        }
    }

    /** A goal that does not exist yet, for the add form's preview. Reads no household data. */
    public record DraftGoal(
            String currency,
            String targetAmount,
            String startingAmount,
            YearMonth targetMonth,
            String monthlyAmount) {

        @Override
        public String toString() {
            return "DraftGoal[currency=" + currency + ", targetMonth=" + targetMonth + "]";
        }
    }
}
