package com.budgetowl.planlink.web;

import com.budgetowl.bill.domain.StatusSource;
import com.budgetowl.planlink.service.PlanLinkViews.Attached;
import com.budgetowl.planlink.service.PlanLinkViews.BillCandidate;
import com.budgetowl.planlink.service.PlanLinkViews.Candidates;
import com.budgetowl.planlink.service.PlanLinkViews.ExistingPayment;
import com.budgetowl.planlink.service.PlanLinkViews.IncomeCandidate;
import com.budgetowl.planlink.service.PlanLinkViews.Kind;
import com.budgetowl.planlink.service.PlanLinkViews.NotReplaceable;
import com.budgetowl.planlink.service.PlanLinkViews.Reason;
import com.budgetowl.planlink.service.PlanLinkViews.ReceivedPaycheck;
import com.budgetowl.planlink.service.PlanLinkViews.SuggestedBy;
import com.budgetowl.planlink.service.PlanLinkViews.TransactionPick;
import com.budgetowl.planlink.service.PlanLinkViews.TransactionPicks;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** What the plan-link endpoints answer with. Amounts are strings on the wire (ADR-0006). */
public final class PlanLinkResponses {

    private PlanLinkResponses() {}

    /**
     * What a transaction could settle.
     *
     * @param kind {@code BILL} (money out), {@code INCOME} (money in) or {@code NONE}
     * @param reason set with {@code NONE}: {@code TRANSFER}, {@code BALANCE_CORRECTION}, {@code
     *     FOREIGN_CURRENCY} or {@code ALREADY_PLANNED}
     * @param bills unpaid occurrences, suggested one first, then nearest due date; empty unless
     *     {@code BILL}
     * @param income unreceived paychecks, in the same order; empty unless {@code INCOME}
     * @param truncated more were found than the {@code 50} returned
     * @param received money in, for a transaction already saved (0.10.2): paychecks near it already
     *     received with a deposit their receipt recorded, nearest first, each saying whether this
     *     row may replace that deposit; empty otherwise. An older client ignores it
     * @param wider this is the wider list asked for with {@code wider=true} (0.10.2)
     */
    record PlanCandidatesResponse(
            UUID transactionId,
            Kind kind,
            Reason reason,
            String currency,
            List<BillCandidateResponse> bills,
            List<IncomeCandidateResponse> income,
            boolean truncated,
            List<ReceivedPaycheckResponse> received,
            boolean wider) {

        static PlanCandidatesResponse of(Candidates view) {
            return new PlanCandidatesResponse(
                    view.transactionId(),
                    view.kind(),
                    view.reason(),
                    view.currency(),
                    view.bills().stream().map(BillCandidateResponse::of).toList(),
                    view.income().stream().map(IncomeCandidateResponse::of).toList(),
                    view.truncated(),
                    view.received().stream().map(ReceivedPaycheckResponse::of).toList(),
                    view.wider());
        }

        @Override
        public String toString() {
            return "PlanCandidatesResponse[transactionId=" + transactionId + "]";
        }
    }

    /**
     * @param tolerance null for a bill whose amount is fixed
     * @param amountMatches the charge is the expected amount, or within the tolerance of it
     * @param suggestedBy null unless {@code suggested}
     * @param debtId the debt this bill pays off when a payment can be recorded on it, else null
     * @param debtPrompt true when {@code debtId} is set: the client asks whether to record a
     *     payment on the debt, and sends {@code recordDebtPayment} with the attach
     * @param paidWithoutTransaction the occurrence is already paid and nothing records it (#115):
     *     "Paid, no transaction". Linking fills it in and keeps it paid; {@code expectedAmount} is
     *     what it was paid at, and the debt prompt is offered only if it has no debt payment
     * @param existingPayment a payment already logged on the debt that month, or null: ask unticked
     */
    record BillCandidateResponse(
            UUID billId,
            String billName,
            LocalDate dueDate,
            BigDecimal expectedAmount,
            BigDecimal tolerance,
            boolean overdue,
            boolean amountMatches,
            boolean suggested,
            SuggestedBy suggestedBy,
            UUID debtId,
            String debtName,
            boolean debtPrompt,
            boolean paidWithoutTransaction,
            ExistingPaymentResponse existingPayment) {

        static BillCandidateResponse of(BillCandidate view) {
            return new BillCandidateResponse(
                    view.billId(),
                    view.billName(),
                    view.dueDate(),
                    view.expectedAmount().amount(),
                    view.tolerance() == null ? null : view.tolerance().amount(),
                    view.overdue(),
                    view.amountMatches(),
                    view.suggested(),
                    view.suggestedBy(),
                    view.debtId(),
                    view.debtName(),
                    view.debtId() != null,
                    view.paidWithoutTransaction(),
                    ExistingPaymentResponse.of(view.existingPayment()));
        }

        @Override
        public String toString() {
            return "BillCandidateResponse[billId=" + billId + ", dueDate=" + dueDate + "]";
        }
    }

    /**
     * @param mayBe {@code true} when the payment only may be this row's and the server would ask in
     *     Needs you (0.8.3); absent otherwise, so an older client reads what it always did
     */
    record ExistingPaymentResponse(
            BigDecimal amount,
            LocalDate date,
            @JsonInclude(JsonInclude.Include.NON_NULL) Boolean mayBe) {

        static ExistingPaymentResponse of(ExistingPayment view) {
            return view == null
                    ? null
                    : new ExistingPaymentResponse(
                            view.amount().amount(),
                            view.date(),
                            view.mayBe() ? Boolean.TRUE : null);
        }

        @Override
        public String toString() {
            return "ExistingPaymentResponse[date=" + date + "]";
        }
    }

    /**
     * @param amountDifference the deposit less the plan figure, signed ({@code "150.0000"} more,
     *     {@code "-50.0000"} less); null when it is within the plan or the amount is not known
     *     (0.10.2)
     */
    record IncomeCandidateResponse(
            UUID incomeSourceId,
            String incomeSourceName,
            LocalDate payDate,
            BigDecimal plannedAmount,
            boolean amountMatches,
            boolean suggested,
            SuggestedBy suggestedBy,
            boolean receivedWithoutDeposit,
            BigDecimal amountDifference) {

        static IncomeCandidateResponse of(IncomeCandidate view) {
            return new IncomeCandidateResponse(
                    view.incomeSourceId(),
                    view.incomeSourceName(),
                    view.payDate(),
                    view.plannedAmount().amount(),
                    view.amountMatches(),
                    view.suggested(),
                    view.suggestedBy(),
                    view.receivedWithoutDeposit(),
                    view.amountDifference() == null ? null : view.amountDifference().amount());
        }

        @Override
        public String toString() {
            return "IncomeCandidateResponse[incomeSourceId="
                    + incomeSourceId
                    + ", payDate="
                    + payDate
                    + "]";
        }
    }

    /**
     * A paycheck already received whose receipt recorded its deposit, which this row may replace
     * with {@code replaceRecordedDeposit: true} on the attach (0.10.2).
     *
     * @param notReplaceable null when it may, else {@code RECONCILED}, {@code FROM_BANK}, {@code
     *     EDITED} or {@code TRANSFER}
     */
    record ReceivedPaycheckResponse(
            UUID incomeSourceId,
            String incomeSourceName,
            LocalDate payDate,
            BigDecimal receivedAmount,
            UUID depositId,
            LocalDate depositDate,
            String depositAccountName,
            boolean replaceable,
            NotReplaceable notReplaceable) {

        static ReceivedPaycheckResponse of(ReceivedPaycheck view) {
            return new ReceivedPaycheckResponse(
                    view.incomeSourceId(),
                    view.incomeSourceName(),
                    view.payDate(),
                    view.receivedAmount().amount(),
                    view.depositId(),
                    view.depositDate(),
                    view.depositAccountName(),
                    view.notReplaceable() == null,
                    view.notReplaceable());
        }

        @Override
        public String toString() {
            return "ReceivedPaycheckResponse[incomeSourceId="
                    + incomeSourceId
                    + ", payDate="
                    + payDate
                    + "]";
        }
    }

    /**
     * What the transaction is now attached to. The bill fields or the paycheck fields are set,
     * according to {@code kind}, and the other group is null.
     *
     * @param amount what the occurrence records as paid, or the paycheck as received
     * @param statusSource {@code MANUAL} for a bill; null for a paycheck
     * @param ruleRemembered a charge rule was written or replaced by this attach
     * @param debtPaymentRecorded a payment was recorded on the bill's debt (asked for with {@code
     *     recordDebtPayment})
     * @param debtPaymentSkipped why none was, when one was asked for or certain: {@code
     *     ALREADY_LOGGED}, a payment on the loan already answers this real payment (0.8.2); {@code
     *     ASKED}, one may, so the date is held and Needs you asks (0.8.3); null otherwise. The bill
     *     is linked either way
     */
    public record PlanLinkResponse(
            UUID transactionId,
            Kind kind,
            UUID billId,
            String billName,
            LocalDate dueDate,
            UUID incomeSourceId,
            String incomeSourceName,
            LocalDate payDate,
            BigDecimal amount,
            String currency,
            StatusSource statusSource,
            boolean ruleRemembered,
            boolean debtPaymentRecorded,
            String debtPaymentSkipped) {

        public static PlanLinkResponse of(Attached view) {
            return new PlanLinkResponse(
                    view.transactionId(),
                    view.kind(),
                    view.billId(),
                    view.billName(),
                    view.dueDate(),
                    view.incomeSourceId(),
                    view.incomeSourceName(),
                    view.payDate(),
                    view.amount().amount(),
                    view.amount().currency().getCurrencyCode(),
                    view.statusSource(),
                    view.ruleRemembered(),
                    view.debtPaymentRecorded(),
                    view.debtPaymentSkipped());
        }

        @Override
        public String toString() {
            return "PlanLinkResponse[transactionId=" + transactionId + ", kind=" + kind + "]";
        }
    }

    /**
     * Money-out transactions nothing owns, within 14 days of a bill's due date, nearest first.
     *
     * @param truncated more were found than the {@code 50} returned
     * @param debtPrompt the client asks whether to record a payment on the bill's debt
     * @param existingPayment a payment already logged on that debt this month, or null
     */
    record TransactionCandidatesResponse(
            String currency,
            List<TransactionCandidateResponse> transactions,
            boolean truncated,
            boolean debtPrompt,
            ExistingPaymentResponse existingPayment) {

        static TransactionCandidatesResponse of(TransactionPicks view) {
            return new TransactionCandidatesResponse(
                    view.currency(),
                    view.transactions().stream().map(TransactionCandidateResponse::of).toList(),
                    view.truncated(),
                    view.debtPrompt(),
                    ExistingPaymentResponse.of(view.existingPayment()));
        }

        @Override
        public String toString() {
            return "TransactionCandidatesResponse[count=" + transactions.size() + "]";
        }
    }

    /**
     * @param amount signed, as in the ledger: negative is money out
     * @param daysFromDue negative before the due date, positive after
     * @param suggestedBy {@code RULE_MATCH} or {@code NAME_MATCH} on the one row that looks like
     *     the payment (#115), else null
     * @param existingPayment with a debt prompt only (0.8.2): the payment already on the loan that
     *     answers this row's real payment, by the rule a link applies; absent when none does. A
     *     client starts the box unticked beside it
     */
    record TransactionCandidateResponse(
            UUID id,
            UUID accountId,
            String accountName,
            LocalDate date,
            BigDecimal amount,
            String currency,
            String payeeName,
            int daysFromDue,
            SuggestedBy suggestedBy,
            @JsonInclude(JsonInclude.Include.NON_NULL) ExistingPaymentResponse existingPayment) {

        static TransactionCandidateResponse of(TransactionPick view) {
            return new TransactionCandidateResponse(
                    view.id(),
                    view.accountId(),
                    view.accountName(),
                    view.date(),
                    view.amount().amount(),
                    view.amount().currency().getCurrencyCode(),
                    view.payeeName(),
                    view.daysFromDue(),
                    view.suggestedBy(),
                    ExistingPaymentResponse.of(view.existingPayment()));
        }

        @Override
        public String toString() {
            return "TransactionCandidateResponse[id=" + id + "]";
        }
    }
}
