package com.budgetowl.planlink.web;

import com.budgetowl.bill.domain.StatusSource;
import com.budgetowl.planlink.service.PlanLinkViews.Attached;
import com.budgetowl.planlink.service.PlanLinkViews.BillCandidate;
import com.budgetowl.planlink.service.PlanLinkViews.Candidates;
import com.budgetowl.planlink.service.PlanLinkViews.IncomeCandidate;
import com.budgetowl.planlink.service.PlanLinkViews.Kind;
import com.budgetowl.planlink.service.PlanLinkViews.Reason;
import com.budgetowl.planlink.service.PlanLinkViews.SuggestedBy;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** What the plan-link endpoints answer with. Amounts are strings on the wire (ADR-0006). */
final class PlanLinkResponses {

    private PlanLinkResponses() {}

    /**
     * What a transaction could settle.
     *
     * @param kind {@code BILL} (money out), {@code INCOME} (money in) or {@code NONE}
     * @param reason set with {@code NONE}: {@code TRANSFER}, {@code FOREIGN_CURRENCY} or {@code
     *     ALREADY_PLANNED}
     * @param bills unpaid occurrences, suggested one first, then nearest due date; empty unless
     *     {@code BILL}
     * @param income unreceived paychecks, in the same order; empty unless {@code INCOME}
     * @param truncated more were found than the {@code 50} returned
     */
    record PlanCandidatesResponse(
            UUID transactionId,
            Kind kind,
            Reason reason,
            String currency,
            List<BillCandidateResponse> bills,
            List<IncomeCandidateResponse> income,
            boolean truncated) {

        static PlanCandidatesResponse of(Candidates view) {
            return new PlanCandidatesResponse(
                    view.transactionId(),
                    view.kind(),
                    view.reason(),
                    view.currency(),
                    view.bills().stream().map(BillCandidateResponse::of).toList(),
                    view.income().stream().map(IncomeCandidateResponse::of).toList(),
                    view.truncated());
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
            SuggestedBy suggestedBy) {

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
                    view.suggestedBy());
        }

        @Override
        public String toString() {
            return "BillCandidateResponse[billId=" + billId + ", dueDate=" + dueDate + "]";
        }
    }

    record IncomeCandidateResponse(
            UUID incomeSourceId,
            String incomeSourceName,
            LocalDate payDate,
            BigDecimal plannedAmount,
            boolean amountMatches,
            boolean suggested,
            SuggestedBy suggestedBy) {

        static IncomeCandidateResponse of(IncomeCandidate view) {
            return new IncomeCandidateResponse(
                    view.incomeSourceId(),
                    view.incomeSourceName(),
                    view.payDate(),
                    view.plannedAmount().amount(),
                    view.amountMatches(),
                    view.suggested(),
                    view.suggestedBy());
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
     * What the transaction is now attached to. The bill fields or the paycheck fields are set,
     * according to {@code kind}, and the other group is null.
     *
     * @param amount what the occurrence records as paid, or the paycheck as received
     * @param statusSource {@code MANUAL} for a bill; null for a paycheck
     * @param ruleRemembered a charge rule was written or replaced by this attach
     */
    record PlanLinkResponse(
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
            boolean ruleRemembered) {

        static PlanLinkResponse of(Attached view) {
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
                    view.ruleRemembered());
        }

        @Override
        public String toString() {
            return "PlanLinkResponse[transactionId=" + transactionId + ", kind=" + kind + "]";
        }
    }
}
