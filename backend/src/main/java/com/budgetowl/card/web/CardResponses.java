package com.budgetowl.card.web;

import com.budgetowl.bill.service.BillService;
import com.budgetowl.card.service.CardPaymentExtras;
import com.budgetowl.card.service.CardPaymentResult;
import com.budgetowl.card.service.CardPaymentView;
import com.budgetowl.card.service.CardReminder;
import com.budgetowl.card.service.CardView;
import com.budgetowl.card.service.LumpSumView;
import com.budgetowl.card.web.CardUsageResponses.CreditUsageResponse;
import com.budgetowl.common.Money;
import com.budgetowl.transaction.domain.CardCharge;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Response bodies for a card's endpoints. Amounts are strings in the card's currency. */
public final class CardResponses {

    private CardResponses() {}

    /** The card's page. See {@link CardView} for what each figure is. */
    public record CardResponse(
            UUID accountId,
            String name,
            String lastFour,
            boolean archived,
            String currency,
            BigDecimal owed,
            BigDecimal creditLimit,
            BigDecimal utilization,
            Integer statementDay,
            Integer dueDay,
            BigDecimal apr,
            BigDecimal unpaidTotal,
            long unpaidCount,
            List<CardItemResponse> items,
            boolean itemsTruncated,
            List<CardPaymentResponse> payments,
            UUID debtId,
            BigDecimal paidThisMonth,
            BigDecimal paidLastMonth,
            BigDecimal minimumPayment,
            LocalDate nextDueDate,
            CreditUsageResponse usage,
            UUID paysDebtId) {

        static CardResponse of(CardView card) {
            return new CardResponse(
                    card.accountId(),
                    card.name(),
                    card.lastFour(),
                    card.archived(),
                    card.owed().currency().getCurrencyCode(),
                    card.owed().amount(),
                    amount(card.creditLimit()),
                    card.utilization(),
                    card.statementDay(),
                    card.dueDay(),
                    card.apr(),
                    card.unpaidTotal().amount(),
                    card.unpaidCount(),
                    card.items().stream().map(CardItemResponse::of).toList(),
                    card.itemsTruncated(),
                    card.payments().stream().map(CardPaymentResponse::of).toList(),
                    card.debtId(),
                    card.paidThisMonth().amount(),
                    card.paidLastMonth().amount(),
                    amount(card.minimumPayment()),
                    card.nextDueDate(),
                    CreditUsageResponse.of(card.usage()),
                    card.paysDebtId());
        }

        @Override
        public String toString() {
            return "CardResponse[accountId=" + accountId + ", unpaidCount=" + unpaidCount + "]";
        }
    }

    /**
     * @param amount the transaction's own, negative
     * @param owed what is still owed on it
     */
    public record CardItemResponse(
            UUID transactionId,
            LocalDate date,
            String payeeName,
            String note,
            CardCharge charge,
            BigDecimal amount,
            BigDecimal owed) {

        static CardItemResponse of(CardView.Item item) {
            return new CardItemResponse(
                    item.transactionId(),
                    item.date(),
                    item.payeeName(),
                    item.note(),
                    item.charge(),
                    item.amount().amount(),
                    item.owed().amount());
        }

        @Override
        public String toString() {
            return "CardItemResponse[transactionId=" + transactionId + "]";
        }
    }

    public record CardPaymentResponse(
            UUID transferGroupId,
            UUID transactionId,
            LocalDate date,
            BigDecimal amount,
            String currency,
            UUID fromAccountId,
            String fromAccountName,
            long itemsPaid,
            UUID groupId,
            PlannedExtraCountResponse plannedExtra) {

        static CardPaymentResponse of(CardPaymentView payment) {
            return new CardPaymentResponse(
                    payment.transferGroupId(),
                    payment.transactionId(),
                    payment.date(),
                    payment.amount().amount(),
                    payment.amount().currency().getCurrencyCode(),
                    payment.fromAccountId(),
                    payment.fromAccountName(),
                    payment.itemsPaid(),
                    payment.groupId(),
                    PlannedExtraCountResponse.of(payment.counted()));
        }

        @Override
        public String toString() {
            return "CardPaymentResponse[transferGroupId=" + transferGroupId + "]";
        }
    }

    /**
     * What a card payment counts toward a planned extra (#172), or null: a planning figure, which
     * moves no money.
     *
     * @param month {@code YYYY-MM}
     * @param part a plain money string
     */
    public record PlannedExtraCountResponse(UUID plannedExtraId, String month, BigDecimal part) {

        static PlannedExtraCountResponse of(CardPaymentExtras.Counted counted) {
            return counted == null
                    ? null
                    : new PlannedExtraCountResponse(
                            counted.plannedExtraId(),
                            counted.month().toString(),
                            counted.part().amount());
        }

        @Override
        public String toString() {
            return "PlannedExtraCountResponse[" + plannedExtraId + "]";
        }
    }

    /** A bill a card payment marked paid. */
    public record BillPaidResponse(UUID billId, String name) {

        static BillPaidResponse of(BillService.AutoPaid bill) {
            return bill == null ? null : new BillPaidResponse(bill.billId(), bill.name());
        }

        @Override
        public String toString() {
            return "BillPaidResponse[billId=" + billId + "]";
        }
    }

    /**
     * What <b>Pay from</b> answers: the payment as the card's page lists it, and what it did
     * besides (ADR-0058).
     *
     * @param debtPaymentId the payment logged on the manually tracked debt linked to the card
     * @param debtNotUpdated why that debt refused it, when it did; the card payment stands
     * @param billPaid the bill marked paid automatically
     */
    public record PaidCardResponse(
            UUID transferGroupId,
            UUID transactionId,
            LocalDate date,
            BigDecimal amount,
            String currency,
            UUID fromAccountId,
            String fromAccountName,
            long itemsPaid,
            UUID groupId,
            UUID debtPaymentId,
            String debtNotUpdated,
            BillPaidResponse billPaid) {

        static PaidCardResponse of(CardPaymentResult result) {
            CardPaymentView payment = result.payment();
            return new PaidCardResponse(
                    payment.transferGroupId(),
                    payment.transactionId(),
                    payment.date(),
                    payment.amount().amount(),
                    payment.amount().currency().getCurrencyCode(),
                    payment.fromAccountId(),
                    payment.fromAccountName(),
                    payment.itemsPaid(),
                    payment.groupId(),
                    result.debtPaymentId(),
                    result.debtNotUpdated(),
                    BillPaidResponse.of(result.billPaid()));
        }

        @Override
        public String toString() {
            return "PaidCardResponse[transferGroupId=" + transferGroupId + "]";
        }
    }

    /** What <b>Pay a card</b> answers: the lump sum, and each card's payment. */
    public record LumpSumResponse(
            UUID groupId,
            BigDecimal total,
            String currency,
            List<LumpSumPaymentResponse> payments) {

        static LumpSumResponse of(LumpSumView view) {
            return new LumpSumResponse(
                    view.groupId(),
                    view.total().amount(),
                    view.total().currency().getCurrencyCode(),
                    view.payments().stream().map(LumpSumPaymentResponse::of).toList());
        }

        @Override
        public String toString() {
            return "LumpSumResponse[groupId=" + groupId + "]";
        }
    }

    public record LumpSumPaymentResponse(
            UUID accountId,
            UUID transferGroupId,
            BigDecimal amount,
            UUID debtPaymentId,
            String debtNotUpdated,
            BillPaidResponse billPaid,
            PlannedExtraCountResponse plannedExtra) {

        static LumpSumPaymentResponse of(LumpSumView.Paid paid) {
            return new LumpSumPaymentResponse(
                    paid.accountId(),
                    paid.transferGroupId(),
                    paid.amount().amount(),
                    paid.debtPaymentId(),
                    paid.debtNotUpdated(),
                    BillPaidResponse.of(paid.billPaid()),
                    PlannedExtraCountResponse.of(paid.counted()));
        }

        @Override
        public String toString() {
            return "LumpSumPaymentResponse[transferGroupId=" + transferGroupId + "]";
        }
    }

    private static BigDecimal amount(Money money) {
        return money == null ? null : money.amount();
    }

    /** The unpaid items, newest first. */
    public record CardRemindersResponse(List<CardReminderResponse> items) {}

    /** One unpaid item: which, on which card, and its date. */
    public record CardReminderResponse(UUID transactionId, UUID accountId, LocalDate date) {

        public static CardReminderResponse of(CardReminder row) {
            return new CardReminderResponse(row.transactionId(), row.accountId(), row.date());
        }
    }
}
