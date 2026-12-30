package com.budgetowl.planlink.service;

import com.budgetowl.bill.domain.StatusSource;
import com.budgetowl.bill.service.OccurrenceView;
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

    /** Which way the money of a transaction not yet saved moves. */
    public enum Direction {
        /** Money leaving: a bill. */
        OUT,
        /** Money arriving: a paycheck. */
        IN
    }

    /**
     * A transaction that does not exist yet, as the entry form describes it.
     *
     * @param amount the size, as text (ADR-0006); the sign is ignored, {@code direction} says which
     *     way. Null until typed
     * @param payeeId an existing payee of the household, or null; wins over {@code payeeName}
     * @param payeeName what was typed, for a payee that may not exist yet
     * @param currency the account's, when the client knows it; another than the household's is
     *     offered nothing
     */
    public record FormQuery(
            LocalDate date,
            Direction direction,
            String amount,
            UUID accountId,
            UUID payeeId,
            String payeeName,
            String currency) {

        /** Redacted: an amount and a payee are somebody's money. */
        @Override
        public String toString() {
            return "FormQuery[date=" + date + ", direction=" + direction + "]";
        }
    }

    /** Why a transaction is offered nothing. */
    public enum Reason {
        TRANSFER,
        BALANCE_CORRECTION,
        FOREIGN_CURRENCY,
        ALREADY_PLANNED
    }

    /**
     * What put a candidate forward as the likely one. Never the amount alone (#115): two bills of
     * one size, or a charge that happens to equal another bill, is a coincidence and not a reason.
     * {@code AMOUNT_MATCH}, emitted before 0.6.4, is gone; {@code amountMatches} stays as an
     * informational flag.
     */
    public enum SuggestedBy {
        /** A charge rule for this payee and account maps to the bill, and the amount fits. */
        RULE_MATCH,
        /**
         * The payee's name and the bill's (or the paycheck's source's) name are the same words, and
         * only one bill (or source) is named like that.
         */
        NAME_MATCH
    }

    /**
     * @param reason set only when {@code kind} is {@code NONE}
     * @param truncated more candidates exist than were returned; the nearest are first
     * @param received money in only: paychecks near the date already received with a deposit their
     *     receipt recorded, which this row may replace ("Use this bank deposit instead"); empty
     *     otherwise, and always empty for the entry form
     * @param wider the list is the wider one a person asked for ({@code wider=true}): every active
     *     source's open paychecks over {@code WIDER_MONTHS_EACH_SIDE} months either side
     */
    public record Candidates(
            UUID transactionId,
            Kind kind,
            Reason reason,
            String currency,
            List<BillCandidate> bills,
            List<IncomeCandidate> income,
            boolean truncated,
            List<ReceivedPaycheck> received,
            boolean wider) {

        /** The shape before the received list and the wider read (0.10.2). */
        public Candidates(
                UUID transactionId,
                Kind kind,
                Reason reason,
                String currency,
                List<BillCandidate> bills,
                List<IncomeCandidate> income,
                boolean truncated) {
            this(transactionId, kind, reason, currency, bills, income, truncated, List.of(), false);
        }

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
     * @param paidWithoutTransaction the occurrence is already {@code PAID} but nothing records it
     *     (#115): linking a transaction fills that in and keeps it paid, and {@code expectedAmount}
     *     is what it was paid at
     * @param existingPayment a payment already logged on that debt in the occurrence's month that
     *     answers no bill, or null: the client asks the debt question unticked (#113)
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
            String debtName,
            boolean paidWithoutTransaction,
            ExistingPayment existingPayment) {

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
                    debtName,
                    paidWithoutTransaction,
                    existingPayment);
        }

        @Override
        public String toString() {
            return "BillCandidate[billId=" + billId + ", dueDate=" + dueDate + "]";
        }
    }

    /**
     * A debt payment already logged that may be the one a bill is about to record.
     *
     * @param mayBe true when it only <b>may</b> be this row's payment and Needs you would ask
     *     (ADR-0086, decision 10's asked tier): a client then says "This may already be on the
     *     loan" and leaves the box as it starts, so the server holds the date and asks, rather than
     *     unticking it as though the payment were known to be on the loan
     */
    public record ExistingPayment(Money amount, LocalDate date, boolean mayBe) {

        public ExistingPayment(Money amount, LocalDate date) {
            this(amount, date, false);
        }

        /** Redacted: an amount is somebody's money. */
        @Override
        public String toString() {
            return "ExistingPayment[date=" + date + "]";
        }
    }

    /**
     * An expected paycheck the deposit could be.
     *
     * @param plannedAmount the plan figure, or for {@code receivedWithoutDeposit} what was marked
     *     received
     * @param receivedWithoutDeposit already received with no deposit behind it (#116): linking
     *     fills it in
     * @param amountDifference the deposit less the plan figure (above the top of ranged pay, below
     *     its bottom), signed: what linking adds to, or takes from, the month's income. Null when
     *     the deposit is within the plan, or not known yet (0.10.2)
     */
    public record IncomeCandidate(
            UUID incomeSourceId,
            String incomeSourceName,
            LocalDate payDate,
            Money plannedAmount,
            boolean amountMatches,
            SuggestedBy suggestedBy,
            boolean receivedWithoutDeposit,
            Money amountDifference) {

        public boolean suggested() {
            return suggestedBy != null;
        }

        IncomeCandidate suggestedBecause(SuggestedBy by) {
            return new IncomeCandidate(
                    incomeSourceId,
                    incomeSourceName,
                    payDate,
                    plannedAmount,
                    amountMatches,
                    by,
                    receivedWithoutDeposit,
                    amountDifference);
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

    /** Why a paycheck's recorded deposit cannot be swapped for this row. */
    public enum NotReplaceable {
        /** Reconciled against a statement: the bank's word is on it already. */
        RECONCILED,
        /** Matched to a bank or statement line (an {@code external_id}): it is a bank row. */
        FROM_BANK,
        /**
         * No longer exactly what the receipt wrote, so removing it could lose a person's change: it
         * has a category, a note, tags or a split; a date other than the pay date; a payee other
         * than the one named like the source; an account other than the source's (when the source
         * has one); or something besides the receipt holds it (a bill, a debt payment, a goal
         * contribution, an envelope entry, a metal entry, a sold asset, a cash back or an
         * investment move). See {@link RecordedDeposits#refusal}.
         */
        EDITED,
        /** Paired into a transfer since: no longer the paycheck's alone. */
        TRANSFER,
        /**
         * The bank's row is more than {@link RecordedDeposits#WINDOW_DAYS} days from the pay date.
         * Only a write says it: the {@code received} list leaves such a paycheck out.
         */
        TOO_FAR
    }

    /**
     * A paycheck already received whose receipt recorded its own deposit (#87), near a deposit
     * nothing owns: the bank's row may stand in for it (0.10.2). Swapping removes only that
     * recorded deposit (ADR-0045) and links this row, so the money is counted once.
     *
     * @param receivedAmount what the paycheck was received at
     * @param depositId the deposit the receipt recorded
     * @param depositAccountName where it was recorded
     * @param notReplaceable null when the swap is offered, else why not
     */
    public record ReceivedPaycheck(
            UUID incomeSourceId,
            String incomeSourceName,
            LocalDate payDate,
            Money receivedAmount,
            UUID depositId,
            LocalDate depositDate,
            String depositAccountName,
            NotReplaceable notReplaceable) {

        @Override
        public String toString() {
            return "ReceivedPaycheck[incomeSourceId="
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
     * @param debtPrompt the client asks whether to record a payment on the bill's debt
     * @param existingPayment see {@link BillCandidate}; only with {@code debtPrompt}
     */
    public record TransactionPicks(
            String currency,
            List<TransactionPick> transactions,
            boolean truncated,
            boolean debtPrompt,
            ExistingPayment existingPayment) {

        @Override
        public String toString() {
            return "TransactionPicks[count=" + transactions.size() + "]";
        }
    }

    /**
     * One such transaction; {@code amount} is signed, as in the ledger.
     *
     * @param suggestedBy why this one looks like the payment, on at most one of the list; else null
     * @param existingPayment with a debt prompt only: the payment on the loan that already answers
     *     this row (0.8.2), else null
     */
    public record TransactionPick(
            UUID id,
            UUID accountId,
            String accountName,
            LocalDate date,
            Money amount,
            String payeeName,
            int daysFromDue,
            SuggestedBy suggestedBy,
            ExistingPayment existingPayment) {

        @Override
        public String toString() {
            return "TransactionPick[id=" + id + "]";
        }

        TransactionPick withExistingPayment(ExistingPayment existing) {
            return new TransactionPick(
                    id,
                    accountId,
                    accountName,
                    date,
                    amount,
                    payeeName,
                    daysFromDue,
                    suggestedBy,
                    existing);
        }
    }

    /**
     * The occurrence {@code PUT}'s link of a transaction (0.8.2), and what it did on the loan.
     *
     * @param debtPaymentRecorded a payment on the bill's loan answers the date now, this write's or
     *     one already there: what a screen may say was recorded
     * @param debtPaymentSkipped {@link Attached#ALREADY_LOGGED} when the link logged none because a
     *     payment already on the loan answers this real payment, {@link Attached#ASKED} when one
     *     may and Needs you asks; null otherwise
     */
    public record MarkedPaid(
            OccurrenceView occurrence, boolean debtPaymentRecorded, String debtPaymentSkipped) {

        @Override
        public String toString() {
            return "MarkedPaid[debtPaymentRecorded=" + debtPaymentRecorded + "]";
        }
    }

    /**
     * A transaction recorded together with the plan item it settles (#115).
     *
     * @param transaction the saved row, as the ledger shows it, chips included
     * @param link what it was attached to
     */
    public record Created(
            com.budgetowl.transaction.service.TransactionView transaction, Attached link) {

        @Override
        public String toString() {
            return "Created[transactionId=" + transaction.id() + "]";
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
            boolean debtPaymentRecorded,
            String debtPaymentSkipped) {

        /** Why no payment was logged on the loan when one was asked for or certain (0.8.2). */
        public static final String ALREADY_LOGGED = "ALREADY_LOGGED";

        /**
         * A payment already on the loan may be this one: nothing was logged, the date is held and
         * Needs you asks (0.8.3). An older client reads it as no payment recorded, which is true.
         */
        public static final String ASKED = "ASKED";

        @Override
        public String toString() {
            return "Attached[transactionId=" + transactionId + ", kind=" + kind + "]";
        }
    }
}
