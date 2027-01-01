package com.budgetowl.transaction.web;

import com.budgetowl.planlink.web.PlanLinkResponses.PlanLinkResponse;
import com.budgetowl.tag.service.TagView;
import com.budgetowl.transaction.domain.CardCharge;
import com.budgetowl.transaction.domain.TransactionStatus;
import com.budgetowl.transaction.service.TransactionPage;
import com.budgetowl.transaction.service.TransactionView;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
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
     * @param balanceCorrection true for the row Correct balance recorded (#133): shown as a Balance
     *     correction where a payee would be, never needing a category, and offering only its note
     *     and Delete
     * @param splits the lines of a split row (#96), or empty; on a split row {@code categoryId} is
     *     null and the lines carry the categories
     * @param tags the row's tags, by name, or empty
     * @param debtPayment the debt payment this row is the money of, or null — the row's chip (#170)
     * @param planLink set only on the answer to a create or edit that carried {@code planLink}
     *     (#115): what the transaction was attached to in that same save. A later read says the
     *     same through {@code bill} or {@code income}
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
            boolean balanceCorrection,
            Instant createdAt,
            Instant updatedAt,
            long version,
            GoalChip goal,
            IncomeChip income,
            PlanLinkResponse planLink,
            @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean synced,
            List<SplitLineResponse> splits,
            List<TagChip> tags,
            InvestmentChip investment,
            DebtChip debtPayment,
            // #184, bank-connections.md rule 33d: a sync wrote it since the caller last looked.
            @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean newFromBank,
            // #212: a set-aside into a bill's fund, "Saved for Car insurance", linking to the
            // bill; left out of every other row, so earlier responses read as they did.
            @JsonInclude(JsonInclude.Include.NON_NULL) SavedForChip savedFor) {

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
                    transaction.balanceCorrection(),
                    transaction.createdAt(),
                    transaction.updatedAt(),
                    transaction.version(),
                    GoalChip.of(transaction.goal()),
                    IncomeChip.of(transaction.income()),
                    null,
                    transaction.synced(),
                    transaction.splits().stream().map(SplitLineResponse::of).toList(),
                    transaction.tags().stream().map(TagChip::of).toList(),
                    InvestmentChip.of(transaction.investment()),
                    DebtChip.of(transaction.debt()),
                    false,
                    SavedForChip.of(transaction.goal()));
        }

        /** This answer, saying what the same save attached it to. */
        public TransactionResponse withPlanLink(PlanLinkResponse attached) {
            return new TransactionResponse(
                    id,
                    accountId,
                    accountName,
                    date,
                    amount,
                    currency,
                    payeeId,
                    payeeName,
                    categoryId,
                    categoryName,
                    categoryParentName,
                    note,
                    status,
                    transferGroupId,
                    transfer,
                    envelope,
                    bill,
                    cardItem,
                    cardCharge,
                    balanceCorrection,
                    createdAt,
                    updatedAt,
                    version,
                    goal,
                    income,
                    attached,
                    synced,
                    splits,
                    tags,
                    investment,
                    debtPayment,
                    newFromBank,
                    savedFor);
        }

        /** This row, marked New to the caller (rule 33d). */
        public TransactionResponse asNewFromBank() {
            return new TransactionResponse(
                    id,
                    accountId,
                    accountName,
                    date,
                    amount,
                    currency,
                    payeeId,
                    payeeName,
                    categoryId,
                    categoryName,
                    categoryParentName,
                    note,
                    status,
                    transferGroupId,
                    transfer,
                    envelope,
                    bill,
                    cardItem,
                    cardCharge,
                    balanceCorrection,
                    createdAt,
                    updatedAt,
                    version,
                    goal,
                    income,
                    planLink,
                    synced,
                    splits,
                    tags,
                    investment,
                    debtPayment,
                    true,
                    savedFor);
        }
    }

    /**
     * One line of a split (#96), in the order entered.
     *
     * @param amount a string, signed like the transaction's, in its currency
     */
    public record SplitLineResponse(
            UUID id,
            UUID categoryId,
            String categoryName,
            String categoryParentName,
            BigDecimal amount) {

        static SplitLineResponse of(TransactionView.SplitLine line) {
            return new SplitLineResponse(
                    line.id(),
                    line.categoryId(),
                    line.categoryName(),
                    line.categoryParentName(),
                    line.amount().amount());
        }

        @Override
        public String toString() {
            return "SplitLineResponse[id=" + id + "]";
        }
    }

    /** A payee the jump bar can open the ledger on, by id (0.9.0). */
    public record PayeeChoice(UUID id, String name) {}

    /** A tag on a row (#96). */
    public record TagChip(UUID id, String name) {

        static TagChip of(TagView tag) {
            return new TagChip(tag.id(), tag.name());
        }

        @Override
        public String toString() {
            return "TagChip[id=" + id + "]";
        }
    }

    /**
     * Rows already recorded that look like the one about to be saved.
     *
     * @param windowDays the days either side of the date that were looked at
     * @param truncated more matched than the {@code 10} returned; the nearest dates come first
     */
    public record DuplicateCheckResponse(
            int windowDays, List<LikelyDuplicate> duplicates, boolean truncated) {

        static DuplicateCheckResponse of(com.budgetowl.transaction.service.DuplicateCheck view) {
            return new DuplicateCheckResponse(
                    view.windowDays(),
                    view.duplicates().stream().map(LikelyDuplicate::of).toList(),
                    view.truncated());
        }

        @Override
        public String toString() {
            return "DuplicateCheckResponse[count=" + duplicates.size() + "]";
        }
    }

    /**
     * One recorded row.
     *
     * @param amount signed, as in the ledger
     * @param daysApart signed: negative when the recorded row is before the date asked about
     */
    public record LikelyDuplicate(
            UUID id,
            UUID accountId,
            String accountName,
            LocalDate date,
            BigDecimal amount,
            String currency,
            String payeeName,
            TransactionStatus status,
            boolean transfer,
            int daysApart) {

        static LikelyDuplicate of(com.budgetowl.transaction.service.DuplicateCheck.Likely view) {
            return new LikelyDuplicate(
                    view.id(),
                    view.accountId(),
                    view.accountName(),
                    view.date(),
                    view.amount().amount(),
                    view.amount().currency().getCurrencyCode(),
                    view.payeeName(),
                    TransactionStatus.valueOf(view.status()),
                    view.transfer(),
                    view.daysApart());
        }

        /** Redacted: an amount and a payee are somebody's money. */
        @Override
        public String toString() {
            return "LikelyDuplicate[id=" + id + "]";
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

    /**
     * The debt payment this row is the money of (#170), for the row's chip.
     *
     * @param recordedTransaction whether the payment wrote this row, so deleting the payment
     *     deletes the row; when false the payment only names it, and deleting it keeps the row
     */
    public record DebtChip(UUID debtId, String name, UUID paymentId, boolean recordedTransaction) {

        static DebtChip of(TransactionView.DebtLink link) {
            return link == null
                    ? null
                    : new DebtChip(link.debtId(), link.name(), link.paymentId(), link.recorded());
        }

        /** Redacted: a debt's name says who somebody owes. */
        @Override
        public String toString() {
            return "DebtChip[debtId=" + debtId + "]";
        }
    }

    /** The goal contribution a transaction is linked to. */
    /**
     * Money moved to or from an investment that this row is (#161): neither spending nor income.
     *
     * @param kind {@code CONTRIBUTION} (money went into the investment) or {@code WITHDRAWAL}
     * @param recordedTransaction whether the move wrote this row, so undoing it deletes the row
     */
    public record InvestmentChip(
            UUID assetId, String name, UUID moveId, String kind, boolean recordedTransaction) {

        static InvestmentChip of(TransactionView.InvestmentLink link) {
            return link == null
                    ? null
                    : new InvestmentChip(
                            link.assetId(),
                            link.name(),
                            link.moveId(),
                            link.contribution() ? "CONTRIBUTION" : "WITHDRAWAL",
                            link.recorded());
        }

        /** Redacted: an investment's name says where somebody keeps their money. */
        @Override
        public String toString() {
            return "InvestmentChip[assetId=" + assetId + "]";
        }
    }

    /** A set-aside into a bill's fund: "Saved for Car insurance", linking to the bill (#212). */
    public record SavedForChip(UUID billId, String name, UUID setAsideId) {

        static SavedForChip of(TransactionView.GoalLink link) {
            return link == null || link.billId() == null
                    ? null
                    : new SavedForChip(link.billId(), link.name(), link.contributionId());
        }

        /** Redacted: a bill's name says what somebody pays. */
        @Override
        public String toString() {
            return "SavedForChip[billId=" + billId + "]";
        }
    }

    public record GoalChip(UUID goalId, String name, UUID contributionId) {

        static GoalChip of(TransactionView.GoalLink link) {
            // A bill's fund is never a goal link, which would be a 404 (ADR-0093).
            return link == null || link.billId() != null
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
     * One day header's figure (0.9.0): every row the ledger's filters match on {@code date}, on
     * this page or another, summed. {@code total} and {@code currency} are both null when that
     * day's rows are in more than one currency — never a converted figure (ADR-0022).
     */
    public record DayTotalResponse(LocalDate date, BigDecimal total, String currency) {

        static DayTotalResponse of(TransactionPage.DayTotal day) {
            return day.total() == null
                    ? new DayTotalResponse(day.date(), null, null)
                    : new DayTotalResponse(
                            day.date(),
                            day.total().amount(),
                            day.total().currency().getCurrencyCode());
        }

        /** Redacted: an amount is somebody's money. */
        @Override
        public String toString() {
            return "DayTotalResponse[date=" + date + "]";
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
     * @param dayTotals one per day on this page, newest first (0.9.0); see {@link
     *     DayTotalResponse}. Empty for an empty page
     */
    public record LedgerResponse(
            List<TransactionResponse> content,
            BigDecimal pageTotal,
            String pageTotalCurrency,
            int page,
            int size,
            long totalElements,
            int totalPages,
            BigDecimal tagTotal,
            String tagTotalCurrency,
            List<DayTotalResponse> dayTotals) {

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
