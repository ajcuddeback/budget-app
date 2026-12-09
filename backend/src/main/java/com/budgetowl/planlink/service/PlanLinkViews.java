package com.budgetowl.planlink.service;

import com.budgetowl.bill.domain.StatusSource;
import com.budgetowl.common.Money;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** What the plan-link service answers with. Redacted: every one carries amounts or names. */
public final class PlanLinkViews {

    private PlanLinkViews() {}

    /** Which kind of plan item a transaction can settle. */
    public enum Kind {
        /** Money out: an unpaid bill occurrence. */
        BILL,
        /** Money in: an expected paycheck. */
        INCOME,
        /** Neither; {@link Candidates#reason()} says why. */
        NONE
    }

    /** Why a transaction is offered nothing. */
    public enum Reason {
        TRANSFER,
        FOREIGN_CURRENCY,
        ALREADY_PLANNED
    }

    /** What put a candidate forward as the likely one. */
    public enum SuggestedBy {
        /** A charge rule for this payee and account maps to the bill, and the amount fits. */
        RULE_MATCH,
        /** The only unpaid bill (or paycheck) whose expected amount fits. */
        AMOUNT_MATCH
    }

    /**
     * @param reason set only when {@code kind} is {@code NONE}
     * @param truncated more candidates exist than were returned; the nearest are first
     */
    public record Candidates(
            UUID transactionId,
            Kind kind,
            Reason reason,
            String currency,
            List<BillCandidate> bills,
            List<IncomeCandidate> income,
            boolean truncated) {

        @Override
        public String toString() {
            return "Candidates[transactionId=" + transactionId + ", kind=" + kind + "]";
        }
    }

    /**
     * An unpaid occurrence the charge could pay.
     *
     * @param tolerance null for a bill whose amount is fixed
     * @param amountMatches the charge is the expected amount, or within the tolerance of it
     * @param suggestedBy null unless this is the suggested one
     * @param debtId the debt this bill pays off, when attaching can also record a payment on it
     *     (the debt is in the plan: not archived, not paid off, in the household's currency); else
     *     null, with {@code debtName}
     */
    public record BillCandidate(
            UUID billId,
            String billName,
            LocalDate dueDate,
            Money expectedAmount,
            Money tolerance,
            boolean overdue,
            boolean amountMatches,
            SuggestedBy suggestedBy,
            UUID debtId,
            String debtName) {

        public boolean suggested() {
            return suggestedBy != null;
        }

        BillCandidate suggestedBecause(SuggestedBy by) {
            return new BillCandidate(
                    billId,
                    billName,
                    dueDate,
                    expectedAmount,
                    tolerance,
                    overdue,
                    amountMatches,
                    by,
                    debtId,
                    debtName);
        }

        @Override
        public String toString() {
            return "BillCandidate[billId=" + billId + ", dueDate=" + dueDate + "]";
        }
    }

    /** An expected paycheck the deposit could be. */
    public record IncomeCandidate(
            UUID incomeSourceId,
            String incomeSourceName,
            LocalDate payDate,
            Money plannedAmount,
            boolean amountMatches,
            SuggestedBy suggestedBy) {

        public boolean suggested() {
            return suggestedBy != null;
        }

        IncomeCandidate suggestedBecause(SuggestedBy by) {
            return new IncomeCandidate(
                    incomeSourceId, incomeSourceName, payDate, plannedAmount, amountMatches, by);
        }

        @Override
        public String toString() {
            return "IncomeCandidate[incomeSourceId="
                    + incomeSourceId
                    + ", payDate="
                    + payDate
                    + "]";
        }
    }

    /**
     * Money-out transactions nothing owns, near a bill's due date, for choosing which one paid it.
     *
     * @param truncated more were found than the {@code 50} returned; the nearest are first
     */
    public record TransactionPicks(
            String currency, List<TransactionPick> transactions, boolean truncated) {

        @Override
        public String toString() {
            return "TransactionPicks[count=" + transactions.size() + "]";
        }
    }

    /** One such transaction; {@code amount} is signed, as in the ledger. */
    public record TransactionPick(
            UUID id,
            UUID accountId,
            String accountName,
            LocalDate date,
            Money amount,
            String payeeName,
            int daysFromDue) {

        @Override
        public String toString() {
            return "TransactionPick[id=" + id + "]";
        }
    }

    /**
     * A transaction attached to a bill occurrence or a paycheck.
     *
     * @param amount what the occurrence now records as paid, or the paycheck as received
     * @param statusSource {@code MANUAL} for a bill attached by hand; null for a paycheck
     * @param ruleRemembered a charge rule was written or updated by this attach
     * @param debtPaymentRecorded a payment was recorded on the bill's debt, linked to the
     *     occurrence
     */
    public record Attached(
            UUID transactionId,
            Kind kind,
            UUID billId,
            String billName,
            LocalDate dueDate,
            UUID incomeSourceId,
            String incomeSourceName,
            LocalDate payDate,
            Money amount,
            StatusSource statusSource,
            boolean ruleRemembered,
            boolean debtPaymentRecorded) {

        @Override
        public String toString() {
            return "Attached[transactionId=" + transactionId + ", kind=" + kind + "]";
        }
    }
}
