package com.budgetowl.transaction.web;

import com.budgetowl.transaction.domain.CardCharge;
import com.budgetowl.transaction.domain.TransactionStatus;
import com.budgetowl.transaction.service.TransactionView;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.UUID;

/** Response bodies for the transaction endpoints. The entity never appears in one. */
public final class TransactionResponses {

    private TransactionResponses() {}

    /**
     * One ledger row, carrying the names it needs to render so a client does not have to join three
     * collections to draw a list.
     *
     * <p>Names are returned alongside ids rather than instead of them: a client needs the id to
     * navigate or re-file, and the name to display. They are never pre-joined into one label —
     * {@code Bills → Utilities} and {@code name •1234} are composed by the client, because a joined
     * label cannot be re-ordered for a right-to-left locale (ADR-0023).
     *
     * @param amount a STRING on the wire, never a JSON number (ADR-0006). Signed: negative is money
     *     leaving the account
     * @param currency the account's own. Never a converted figure — conversion is display-only and
     *     never leaves the client's read path (ADR-0022)
     * @param categoryId null means "Needs a category": a real state the UI shows, not an error
     * @param transferGroupId the pair this leg belongs to, or null. A client acts on the
     *     <b>transfer</b> — {@code /api/transfers/{transferGroupId}} — because editing or deleting
     *     a leg on its own is a {@code 409}
     * @param transfer true for one half of a transfer; reporting must not count it as income or
     *     expense
     * @param envelope the envelope this transaction fills, or null — the row's chip
     * @param bill the bill occurrence this transaction pays, or null — the row's chip
     * @param goal the goal contribution this transaction is linked to, or null — the row's chip
     * @param income the paycheck this deposit was received as, or null — the row's chip
     */
    public record TransactionResponse(
            UUID id,
            UUID accountId,
            String accountName,
            LocalDate date,
            BigDecimal amount,
            String currency,
            UUID payeeId,
            String payeeName,
            UUID categoryId,
            String categoryName,
            String categoryParentName,
            String note,
            TransactionStatus status,
            UUID transferGroupId,
            boolean transfer,
            EnvelopeChip envelope,
            BillChip bill,
            CardItemChip cardItem,
            CardCharge cardCharge,
            Instant createdAt,
            Instant updatedAt,
            long version,
            GoalChip goal,
            IncomeChip income) {

        /**
         * Redacted. A generated {@code toString} would put the household's amounts, payees and
         * notes into any log line that touched a response, and MVC logs returned values at DEBUG.
         */
        @Override
        public String toString() {
            return "TransactionResponse[id=" + id + ", status=" + status + "]";
        }

        /**
         * The ledger row shape, for a response outside the ledger's own controller that returns
         * rows — splitting a transfer answers with its two rows (file-import.md rule 12).
         */
        public static TransactionResponse of(TransactionView transaction) {
            return new TransactionResponse(
                    transaction.id(),
                    transaction.accountId(),
                    transaction.accountName(),
                    transaction.date(),
                    transaction.amount().amount(),
                    transaction.amount().currency().getCurrencyCode(),
                    transaction.payeeId(),
                    transaction.payeeName(),
                    transaction.categoryId(),
                    transaction.categoryName(),
                    transaction.categoryParentName(),
                    transaction.note(),
                    transaction.status(),
                    transaction.transferGroupId(),
                    transaction.transfer(),
                    EnvelopeChip.of(transaction.envelope()),
                    BillChip.of(transaction.bill()),
                    CardItemChip.of(transaction.cardItem()),
                    transaction.cardCharge(),
                    transaction.createdAt(),
                    transaction.updatedAt(),
                    transaction.version(),
                    GoalChip.of(transaction.goal()),
                    IncomeChip.of(transaction.income()));
        }
    }

    /** The paycheck a deposit was received as (#112). */
    public record IncomeChip(UUID incomeSourceId, String name, LocalDate payDate) {

        static IncomeChip of(TransactionView.IncomeLink link) {
            return link == null
                    ? null
                    : new IncomeChip(link.incomeSourceId(), link.name(), link.payDate());
        }

        /** Redacted: an income source's name says who pays somebody. */
        @Override
        public String toString() {
            return "IncomeChip[incomeSourceId=" + incomeSourceId + ", payDate=" + payDate + "]";
        }
    }

    /** The goal contribution a transaction is linked to. */
    public record GoalChip(UUID goalId, String name, UUID contributionId) {

        static GoalChip of(TransactionView.GoalLink link) {
            return link == null
                    ? null
                    : new GoalChip(link.goalId(), link.name(), link.contributionId());
        }

        /** Redacted: a goal's name says what somebody is saving for. */
        @Override
        public String toString() {
            return "GoalChip[goalId=" + goalId + "]";
        }
    }

    /**
     * The envelope entry a transaction fills.
     *
     * @param period the envelope's month, {@code 2026-08}
     */
    public record EnvelopeChip(UUID envelopeId, UUID entryId, String name, YearMonth period) {

        static EnvelopeChip of(TransactionView.EnvelopeLink link) {
            return link == null
                    ? null
                    : new EnvelopeChip(
                            link.envelopeId(), link.entryId(), link.name(), link.period());
        }

        /** Redacted: an envelope's name says what somebody spends on. */
        @Override
        public String toString() {
            return "EnvelopeChip[envelopeId=" + envelopeId + "]";
        }
    }

    /** The bill occurrence a transaction pays. */
    /**
     * A card item: what is still owed, whether that is nothing, and the latest payment that paid
     * any of it (null while none has). Null on a row that is not a card item.
     */
    public record CardItemChip(
            BigDecimal owed,
            boolean paid,
            LocalDate paidOn,
            UUID paidFromAccountId,
            String paidFromAccountName,
            UUID transferGroupId) {

        static CardItemChip of(TransactionView.CardItemLink link) {
            return link == null
                    ? null
                    : new CardItemChip(
                            link.owed().amount(),
                            link.paid(),
                            link.paidOn(),
                            link.paidFromAccountId(),
                            link.paidFromAccountName(),
                            link.transferGroupId());
        }

        @Override
        public String toString() {
            return "CardItemChip[paid=" + paid + "]";
        }
    }

    public record BillChip(UUID billId, String name, LocalDate dueDate) {

        static BillChip of(TransactionView.BillLink link) {
            return link == null ? null : new BillChip(link.billId(), link.name(), link.dueDate());
        }

        /** Redacted: a bill's name says what somebody pays for. */
        @Override
        public String toString() {
            return "BillChip[billId=" + billId + ", dueDate=" + dueDate + "]";
        }
    }

    /**
     * A page of the ledger with its own total.
     *
     * <p>Not {@code PageResponse} because the ledger carries one extra field, {@code pageTotal},
     * and bolting a money field onto the shared envelope would put it on every other collection in
     * the API where it means nothing. The four paging fields keep the same names and semantics
     * (docs/guides/api-style.md), so a client reads it with the same code.
     *
     * @param pageTotal the sum of this page's amounts as a string, or null when the page mixes
     *     currencies — never a converted figure
     */
    public record LedgerResponse(
            java.util.List<TransactionResponse> content,
            BigDecimal pageTotal,
            String pageTotalCurrency,
            int page,
            int size,
            long totalElements,
            int totalPages) {

        /**
         * Redacted, like every other DTO in this slice. A generated {@code toString} would print
         * the page's transactions and its total, and Spring logs the response body's own {@code
         * toString} when the converter runs — truncated at {@code DEBUG}, in full at {@code TRACE}.
         * Relying on the truncation to hide the total is luck, not a control.
         */
        @Override
        public String toString() {
            return "LedgerResponse[page="
                    + page
                    + ", size="
                    + size
                    + ", totalElements="
                    + totalElements
                    + ", totalPages="
                    + totalPages
                    + "]";
        }
    }
}
