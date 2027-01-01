package com.budgetowl.transaction.service;

import com.budgetowl.common.Money;
import com.budgetowl.tag.service.TagView;
import com.budgetowl.transaction.domain.CardCharge;
import com.budgetowl.transaction.domain.TransactionStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

/**
 * One transaction, with the names a ledger row needs to render without a second round trip.
 *
 * <p>The names are resolved in a batch per page, never per row. A ledger is the screen a person
 * looks at most, and one query per row for the account, the category and the payee is three N+1s on
 * the hot path.
 *
 * @param amount signed, in the account's currency — negative is money leaving
 * @param categoryId null means "Needs a category": a real state the UI shows, not missing data
 * @param categoryParentName null when the category is top-level or absent; lets the client render
 *     {@code Bills → Utilities} without looking the parent up
 * @param transferGroupId the pair this leg belongs to, or null. <b>A client needs it to act on the
 *     transfer</b>: a transfer is addressed by its group id, so without this a ledger row could
 *     show a transfer and offer nothing to do with it — the id is not derivable from the leg, and
 *     guessing one would edit somebody else's pair
 * @param transfer true when this is one half of a transfer (slice 8). Reporting must not count it
 *     as income or expense
 * @param envelope the envelope entry this transaction fills, or null — the row's chip
 * @param bill the bill occurrence this transaction pays, or null — the row's chip
 * @param debt the debt payment this row is the money of, or null — the row's chip (#170)
 * @param income the paycheck this deposit was received as, or null — the row's chip
 * @param balanceCorrection true for the row Correct balance recorded (#133): neither income nor
 *     spending, labelled as such, and only its note can be edited
 * @param synced true when the row carries a bank sync's identity (bank-connections.md rule 19):
 *     written by a sync, or adopted as the bank's line by "Same one"
 * @param investment the investment this row moved money to or from, or null (#161)
 */
public record TransactionView(
        UUID id,
        UUID accountId,
        String accountName,
        LocalDate date,
        Money amount,
        UUID payeeId,
        String payeeName,
        UUID categoryId,
        String categoryName,
        String categoryParentName,
        String note,
        TransactionStatus status,
        UUID transferGroupId,
        boolean transfer,
        EnvelopeLink envelope,
        BillLink bill,
        CardItemLink cardItem,
        CardCharge cardCharge,
        Instant createdAt,
        Instant updatedAt,
        long version,
        GoalLink goal,
        IncomeLink income,
        boolean balanceCorrection,
        boolean synced,
        List<SplitLine> splits,
        List<TagView> tags,
        InvestmentLink investment,
        DebtLink debt) {

    /**
     * The debt payment this row is the money of (#170): the row's chip. {@code recorded} when the
     * payment wrote the row, so deleting the payment deletes it; otherwise the payment only names
     * the row and deleting it keeps the row.
     */
    public record DebtLink(UUID debtId, String name, UUID paymentId, boolean recorded) {}

    /**
     * One line of a split (#96): part of the amount, in the account's currency, and its category.
     */
    public record SplitLine(
            UUID id,
            UUID categoryId,
            String categoryName,
            String categoryParentName,
            Money amount) {
        @Override
        public String toString() {
            return "SplitLine[id=" + id + "]";
        }
    }

    /**
     * Money moved to or from an investment that this row is (#161): the row's chip, and what its
     * undo acts on. The row is then neither spending nor income.
     *
     * @param contribution true when the money went into the investment, false when it came out
     * @param recorded whether the move wrote this row, so undoing it deletes the row
     */
    public record InvestmentLink(
            UUID assetId, String name, UUID moveId, boolean contribution, boolean recorded) {}

    /** The goal contribution a transaction is linked to: the row's goal chip. */
    /**
     * @param billId set when the goal is a bill's fund (ADR-0093): shown as the bill's.
     */
    public record GoalLink(UUID goalId, String name, UUID contributionId, UUID billId) {}

    /** The envelope entry a transaction fills. */
    public record EnvelopeLink(UUID envelopeId, UUID entryId, String name, YearMonth period) {}

    /** The paycheck a transaction was received as. */
    public record IncomeLink(UUID incomeSourceId, String name, LocalDate payDate) {}

    /** The bill occurrence a transaction pays. */
    public record BillLink(UUID billId, String name, LocalDate dueDate) {}

    /**
     * A card item's standing: what is still owed on it, and the latest payment that paid any of it.
     * The payment fields are null while nothing has.
     */
    public record CardItemLink(
            Money owed,
            LocalDate paidOn,
            UUID paidFromAccountId,
            String paidFromAccountName,
            UUID transferGroupId) {

        public boolean paid() {
            return !owed.isPositive();
        }

        @Override
        public String toString() {
            return "CardItemLink[transferGroupId=" + transferGroupId + "]";
        }
    }
}
