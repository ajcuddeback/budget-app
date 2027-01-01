package com.budgetowl.bill.web;

import com.budgetowl.bill.domain.OccurrenceStatus;
import com.budgetowl.bill.domain.StatusSource;
import com.budgetowl.bill.service.BillTermsView;
import com.budgetowl.bill.service.BillView;
import com.budgetowl.bill.service.BillView.LinkedDebt;
import com.budgetowl.bill.service.BillsForPeriod;
import com.budgetowl.bill.service.OccurrenceView;
import com.budgetowl.common.PayUrls;
import com.budgetowl.common.schedule.web.ScheduleResponse;
import com.budgetowl.planlink.service.PlanLinkViews.MarkedPaid;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Response bodies for the bill endpoints. The entity never appears in one. */
public final class BillResponses {

    private BillResponses() {}

    /**
     * One row of a bill's amount history (ADR-0056).
     *
     * @param effectiveFrom the first due date these apply to; null for the first row, which has
     *     always applied
     * @param tolerance null unless the amount varies
     */
    public record BillTermsResponse(
            UUID id,
            LocalDate effectiveFrom,
            BigDecimal expectedAmount,
            String currency,
            boolean amountVaries,
            BigDecimal tolerance) {

        static BillTermsResponse of(BillTermsView view) {
            return new BillTermsResponse(
                    view.id(),
                    view.effectiveFrom(),
                    view.expectedAmount().amount(),
                    view.expectedAmount().currency().getCurrencyCode(),
                    view.amountVaries(),
                    view.tolerance());
        }

        /** Redacted: an amount is somebody's rent. */
        @Override
        public String toString() {
            return "BillTermsResponse[id=" + id + "]";
        }
    }

    /**
     * One occurrence.
     *
     * @param recorded false for the common case: no row exists, and the occurrence is {@code DUE}
     *     because that is what the schedule implies rather than because anybody said so (ADR-0032)
     * @param overdue derived per request, never stored
     * @param surprising whether what was paid is further from what was budgeted than the bill says
     *     is unremarkable
     * @param beforeStart recorded before the bill's start date, and kept
     * @param version null for a projected occurrence, which has no row to be stale against
     * @param paidByCardPayment {@code {transferGroupId, date}} while a card payment's automatic
     *     match is what marks it paid (ADR-0058); null otherwise
     * @param paidWithoutTransaction paid, and no transaction records it (a payment marked before
     *     "Mark paid" recorded or linked, or whose transaction was deleted): the client shows
     *     "Paid, no transaction" and offers to link one (#115). False for a card payment's match
     * @param afterEnd recorded after the bill's end date, and kept (#85)
     * @param debtPaymentRecorded on a write's answer only (0.8.3): a payment on the bill's loan
     *     answers this date now. What a screen may say was recorded; absent on a read
     * @param debtPaymentSkipped on a link's answer only (0.8.3): {@code ALREADY_LOGGED} when no
     *     payment was logged on the loan because one already answers this real payment, {@code
     *     ASKED} when one may and Needs you asks; else absent
     * @param fundMoveRecorded with a move back from savings (#212): true when it was recorded, so
     *     deleting the payment deletes it; false for the bank's transfer it linked, only unlinked.
     *     Absent with no move
     * @param bankTransferToLink on a read of a saving-up bill's date (#212, N8): the bank's unowned
     *     transfer from savings that Mark paid or Move later would link instead of recording one.
     *     Absent when there is none
     */
    public record OccurrenceResponse(
            UUID billId,
            LocalDate dueDate,
            BigDecimal expectedAmount,
            OccurrenceStatus status,
            BigDecimal actualAmount,
            LocalDate paidDate,
            UUID transactionId,
            UUID paidFromAccountId,
            String paidFromAccountName,
            boolean recordedTransaction,
            StatusSource statusSource,
            boolean recorded,
            boolean overdue,
            boolean surprising,
            boolean beforeStart,
            Long version,
            OccurrenceView.PaidByCardPayment paidByCardPayment,
            boolean paidWithoutTransaction,
            boolean afterEnd,
            @JsonInclude(JsonInclude.Include.NON_NULL) Boolean debtPaymentRecorded,
            @JsonInclude(JsonInclude.Include.NON_NULL) String debtPaymentSkipped,
            // #212: what a saving-up bill's fund covered of this payment, and its move back from
            // savings; left out of every other occurrence.
            @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal fundCovered,
            @JsonInclude(JsonInclude.Include.NON_NULL) UUID fundMoveTransactionId,
            // With a move back: true when it was recorded (deleted with the payment), false for
            // the bank's transfer it linked (only unlinked).
            @JsonInclude(JsonInclude.Include.NON_NULL) Boolean fundMoveRecorded,
            // The bank's transfer Mark paid or Move later would link instead of recording one.
            @JsonInclude(JsonInclude.Include.NON_NULL) BankTransferResponse bankTransferToLink) {

        /** Redacted: a generated one would put what somebody pays for their home into a log. */
        @Override
        public String toString() {
            return "OccurrenceResponse[dueDate=" + dueDate + ", status=" + status + "]";
        }

        static OccurrenceResponse of(OccurrenceView view) {
            return of(view, null, null);
        }

        /** A write's answer that says what it did on the loan (0.8.3). */
        static OccurrenceResponse of(MarkedPaid marked) {
            return of(
                    marked.occurrence(), marked.debtPaymentRecorded(), marked.debtPaymentSkipped());
        }

        private static OccurrenceResponse of(
                OccurrenceView view, Boolean debtPaymentRecorded, String debtPaymentSkipped) {
            return new OccurrenceResponse(
                    view.billId(),
                    view.dueDate(),
                    view.expectedAmount().amount(),
                    view.status(),
                    view.actualAmount() == null ? null : view.actualAmount().amount(),
                    view.paidDate(),
                    view.transactionId(),
                    view.paidFromAccountId(),
                    view.paidFromAccountName(),
                    view.recordedTransaction(),
                    view.statusSource(),
                    view.recorded(),
                    view.overdue(),
                    view.surprising(),
                    view.beforeStart(),
                    view.version(),
                    view.paidByCardPayment(),
                    view.paidWithoutTransaction(),
                    view.afterEnd(),
                    debtPaymentRecorded,
                    debtPaymentSkipped,
                    view.fundCovered() == null ? null : view.fundCovered().amount(),
                    view.fundMoveTransactionId(),
                    view.fundMoveRecorded(),
                    view.bankTransferToLink() == null
                            ? null
                            : BankTransferResponse.of(view.bankTransferToLink()));
        }
    }

    /**
     * The bank's transfer from savings a move back would link (#212, N8): its arriving leg, date
     * and amount.
     */
    public record BankTransferResponse(UUID transactionId, LocalDate date, BigDecimal amount) {

        static BankTransferResponse of(OccurrenceView.BankTransfer transfer) {
            return new BankTransferResponse(
                    transfer.transactionId(), transfer.date(), transfer.amount().amount());
        }

        /** Redacted: an amount someone moved is the household's business. */
        @Override
        public String toString() {
            return "BankTransferResponse[transactionId=" + transactionId + "]";
        }
    }

    /**
     * One bill, with the occurrences the requested month implies.
     *
     * @param occurrences empty on a write: which month the client is looking at is the client's
     *     question, and the list endpoint is where it asks
     * @param nextTermsChange the date of the next change of amount already scheduled, or null: so a
     *     list can say "changes from 1 January" (ADR-0056). The fields above are the terms in force
     *     today
     * @param endDate the last day an occurrence can fall on, or null (#85). Optional for a client:
     *     one that ignores it sees no occurrence after it, as the figures do
     * @param ended the end date has gone by today, so the bill reads as ended. Derived per request
     * @param debtPrompt whether marking this bill paid offers "Also record this against {debtName}"
     *     (#176, L6): the server's one rule, so a client never offers a box the server refuses.
     *     False for a debt the plan reads from a card, one held at a card (paid with Pay a card),
     *     and one paid off, archived or in another currency. Absent from an older server, where a
     *     client reads {@code debtName} instead
     */
    public record BillResponse(
            UUID id,
            String name,
            UUID categoryId,
            String categoryName,
            String categoryParentName,
            BigDecimal expectedAmount,
            String currency,
            ScheduleResponse schedule,
            boolean amountVaries,
            BigDecimal tolerance,
            boolean active,
            LocalDate startDate,
            UUID paidFromAccountId,
            String paidFromAccountName,
            boolean paidFromAccountArchived,
            boolean paidFromCard,
            UUID debtId,
            String debtName,
            String payUrl,
            String payAtUrl,
            String payAtHost,
            List<OccurrenceResponse> occurrences,
            List<MappingResponse> mappings,
            Instant createdAt,
            Instant updatedAt,
            LocalDate nextTermsChange,
            long version,
            LocalDate endDate,
            boolean ended,
            @JsonInclude(JsonInclude.Include.NON_NULL) LoggedPaymentResponse existingPayment,
            boolean debtPrompt,
            // #212: the bill's fund and this month's share while it saves up; left out
            // otherwise, so every earlier response reads byte for byte as it did.
            @JsonInclude(JsonInclude.Include.NON_NULL) SaveUpResponse saveUp) {

        /** Redacted — amounts are financial data. */
        @Override
        public String toString() {
            return "BillResponse[id=" + id + ", active=" + active + "]";
        }

        static BillResponse of(BillView view) {
            return of(view, List.of());
        }

        /**
         * @param mappings this bill's charge rules (slice 14), for <em>"Mapped · COMCAST XFINITY ·
         *     Northbank •4412"</em> without a request per bill. Only the list fills them; a write
         *     answers with none, as it answers with no occurrences
         */
        static BillResponse of(BillView view, List<MappingResponse> mappings) {
            LinkedDebt debt = view.debt();
            return new BillResponse(
                    view.id(),
                    view.name(),
                    view.categoryId(),
                    view.categoryName(),
                    view.categoryParentName(),
                    view.expectedAmount().amount(),
                    view.expectedAmount().currency().getCurrencyCode(),
                    ScheduleResponse.of(view.recurrence()),
                    view.amountVaries(),
                    view.tolerance(),
                    view.active(),
                    view.startDate(),
                    view.paidFrom() == null ? null : view.paidFrom().accountId(),
                    view.paidFrom() == null ? null : view.paidFrom().accountName(),
                    view.paidFrom() != null && view.paidFrom().archived(),
                    view.paidFrom() != null && view.paidFrom().card(),
                    debt == null ? null : debt.debtId(),
                    debt == null ? null : debt.name(),
                    view.payUrl(),
                    view.payAtUrl(),
                    PayUrls.host(view.payAtUrl()),
                    view.occurrences().stream().map(OccurrenceResponse::of).toList(),
                    List.copyOf(mappings),
                    view.createdAt(),
                    view.updatedAt(),
                    view.nextTermsChange(),
                    view.version(),
                    view.endDate(),
                    view.ended(),
                    debt == null ? null : LoggedPaymentResponse.of(debt.logged()),
                    debt != null && debt.debtPrompt(),
                    SaveUpResponse.of(view.saveUp()));
        }
    }

    /**
     * A bill saving up (ADR-0093): the savings account and this month's figures. Money as strings.
     *
     * @param monthly the plan's figure, "$100/mo"
     * @param setAside set aside this month
     * @param toSetAside still to set aside this month: Set aside's amount
     * @param saved what the fund holds now
     * @param target the cycle's amount, "of $600"
     * @param dueOn the cycle's due date
     * @param behind planned earlier in the cycle and not set aside, "$45 behind"
     * @param paidThisCycle the cycle's payment is made: "Paid · saving again from Jul"
     * @param counts what this month's bills count for it: "$100 counts this month"
     * @param covered what the fund pays of the due payment: Mark paid's "Also move $600"
     * @param open whether the switch is on; false for one switched off that counts this month
     */
    public record SaveUpResponse(
            UUID accountId,
            String accountName,
            boolean accountArchived,
            BigDecimal monthly,
            BigDecimal setAside,
            BigDecimal toSetAside,
            BigDecimal saved,
            BigDecimal target,
            LocalDate dueOn,
            BigDecimal behind,
            boolean paidThisCycle,
            boolean dueThisMonth,
            BigDecimal counts,
            BigDecimal covered,
            boolean open) {

        static SaveUpResponse of(BillView.SaveUp view) {
            if (view == null) {
                return null;
            }
            var f = view.figures();
            return new SaveUpResponse(
                    view.accountId(),
                    view.accountName(),
                    view.accountArchived(),
                    f.monthly().amount(),
                    f.setAside().amount(),
                    f.toSetAside().amount(),
                    f.saved().amount(),
                    f.target().amount(),
                    f.dueOn(),
                    f.behind().amount(),
                    f.paidThisCycle(),
                    f.dueThisMonth(),
                    f.counts().amount(),
                    f.covered().amount(),
                    view.open());
        }

        @Override
        public String toString() {
            return "SaveUpResponse[accountId=" + accountId + "]";
        }
    }

    /** A set-aside into a bill's fund (ADR-0093). */
    public record SetAsideResponse(
            UUID id,
            LocalDate date,
            java.time.YearMonth month,
            BigDecimal amount,
            String currency,
            UUID transactionId,
            boolean recordedTransaction) {

        static SetAsideResponse of(com.budgetowl.goal.service.BillFunds.SetAside view) {
            return new SetAsideResponse(
                    view.id(),
                    view.date(),
                    view.month(),
                    view.amount().amount(),
                    view.amount().currency().getCurrencyCode(),
                    view.transactionId(),
                    view.recordedTransaction());
        }

        @Override
        public String toString() {
            return "SetAsideResponse[id=" + id + "]";
        }
    }

    /** A debt payment already logged that month which may be the one a mark would record. */
    public record LoggedPaymentResponse(BigDecimal amount, LocalDate date) {

        static LoggedPaymentResponse of(BillView.LoggedPayment view) {
            return view == null
                    ? null
                    : new LoggedPaymentResponse(view.amount().amount(), view.date());
        }

        @Override
        public String toString() {
            return "LoggedPaymentResponse[date=" + date + "]";
        }
    }

    /**
     * One charge rule mapping a {@code (payee, account)} to this bill. The match kind is the bill's
     * own {@code amountVaries} and {@code tolerance}, so it is not repeated here.
     */
    public record MappingResponse(
            UUID ruleId,
            String payeeName,
            UUID accountId,
            String accountName,
            String accountLastFour) {

        /** Redacted: which payee settles which bill is sensitive. */
        @Override
        public String toString() {
            return "MappingResponse[ruleId=" + ruleId + "]";
        }
    }

    /**
     * One month's bills and what they come to.
     *
     * @param total the month's bills in all, paid ones included at what was really paid. See {@code
     *     BillsForPeriod} for why that and not only the unpaid ones
     */
    public record BillsResponse(
            List<BillResponse> content,
            BigDecimal total,
            BigDecimal outstanding,
            BigDecimal overdue,
            String currency,
            List<AccountBillsResponse> byAccount,
            // #212: whether this server offers Save up for it; clients show the switch only then.
            @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean saveUpOffered) {

        /** Redacted, for the reason {@code LedgerResponse} is. */
        @Override
        public String toString() {
            return "BillsResponse[bills=" + content.size() + "]";
        }

        static BillsResponse of(
                BillsForPeriod found,
                Map<UUID, List<MappingResponse>> mappings,
                boolean saveUpOffered) {
            return new BillsResponse(
                    found.bills().stream()
                            .map(
                                    bill ->
                                            BillResponse.of(
                                                    bill,
                                                    mappings.getOrDefault(bill.id(), List.of())))
                            .toList(),
                    found.total().amount(),
                    found.outstanding().amount(),
                    found.overdue().amount(),
                    found.total().currency().getCurrencyCode(),
                    found.byAccount().stream()
                            .map(
                                    group ->
                                            new AccountBillsResponse(
                                                    group.accountId(),
                                                    group.accountName(),
                                                    group.archived(),
                                                    group.billIds(),
                                                    group.total().amount()))
                            .toList(),
                    saveUpOffered);
        }
    }

    /** The bills one account pays this month, and what they come to by the rule total uses. */
    public record AccountBillsResponse(
            UUID accountId,
            String accountName,
            boolean archived,
            List<UUID> billIds,
            BigDecimal total) {

        /** Redacted — amounts are financial data. */
        @Override
        public String toString() {
            return "AccountBillsResponse[accountId=" + accountId + "]";
        }
    }
}
