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
            LocalDate belongsOn,
            boolean debtNotPaidDown) {

        /** Redacted: a generated one would put what somebody pays for their home into a log. */
        @Override
        public String toString() {
            return "OccurrenceResponse[dueDate=" + dueDate + ", status=" + status + "]";
        }

        static OccurrenceResponse of(OccurrenceView view) {
            return of(view, DateHint.NONE);
        }

        /**
         * @param hint what the list noticed about this date (0.8.2); {@link DateHint#NONE} on every
         *     write's answer
         */
        static OccurrenceResponse of(OccurrenceView view, DateHint hint) {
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
                    hint.belongsOn(),
                    hint.debtNotPaidDown());
        }
    }

    /**
     * What the Bills list noticed about a paid date (0.8.2, the Tesla loan).
     *
     * @param belongsOn the open date of the same bill the linked bank row is near, when this paid
     *     date is not: the screen offers <i>Move it</i>. Null otherwise
     * @param debtNotPaidDown the row never reached the loan behind the bill: the screen offers
     *     <i>Record it on {debt}</i>
     */
    public record DateHint(LocalDate belongsOn, boolean debtNotPaidDown) {

        public static final DateHint NONE = new DateHint(null, false);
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
            @com.fasterxml.jackson.annotation.JsonInclude(
                            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                    LoggedPaymentResponse existingPayment,
            boolean debtPrompt) {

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
         *     Chase •4412"</em> without a request per bill. Only the list fills them; a write
         *     answers with none, as it answers with no occurrences
         */
        static BillResponse of(BillView view, List<MappingResponse> mappings) {
            return of(view, mappings, Map.of());
        }

        /**
         * @param hints what the list noticed, by due date; most dates have none
         */
        static BillResponse of(
                BillView view, List<MappingResponse> mappings, Map<LocalDate, DateHint> hints) {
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
                    view.occurrences().stream()
                            .map(
                                    occurrence ->
                                            OccurrenceResponse.of(
                                                    occurrence,
                                                    hints.getOrDefault(
                                                            occurrence.dueDate(), DateHint.NONE)))
                            .toList(),
                    List.copyOf(mappings),
                    view.createdAt(),
                    view.updatedAt(),
                    view.nextTermsChange(),
                    view.version(),
                    view.endDate(),
                    view.ended(),
                    debt == null ? null : LoggedPaymentResponse.of(debt.logged()),
                    debt != null && debt.debtPrompt());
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
            List<AccountBillsResponse> byAccount) {

        /** Redacted, for the reason {@code LedgerResponse} is. */
        @Override
        public String toString() {
            return "BillsResponse[bills=" + content.size() + "]";
        }

        static BillsResponse of(BillsForPeriod found, Map<UUID, List<MappingResponse>> mappings) {
            return of(found, mappings, Map.of());
        }

        /**
         * @param hints per bill, what the list noticed about each date (0.8.2)
         */
        static BillsResponse of(
                BillsForPeriod found,
                Map<UUID, List<MappingResponse>> mappings,
                Map<UUID, Map<LocalDate, DateHint>> hints) {
            return new BillsResponse(
                    found.bills().stream()
                            .map(
                                    bill ->
                                            BillResponse.of(
                                                    bill,
                                                    mappings.getOrDefault(bill.id(), List.of()),
                                                    hints.getOrDefault(bill.id(), Map.of())))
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
                            .toList());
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
