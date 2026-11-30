package com.budgetowl.card.web;

import com.budgetowl.card.service.CardPaymentView;
import com.budgetowl.card.service.CardView;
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
            UUID debtId) {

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
                    card.debtId());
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
            long itemsPaid) {

        static CardPaymentResponse of(CardPaymentView payment) {
            return new CardPaymentResponse(
                    payment.transferGroupId(),
                    payment.transactionId(),
                    payment.date(),
                    payment.amount().amount(),
                    payment.amount().currency().getCurrencyCode(),
                    payment.fromAccountId(),
                    payment.fromAccountName(),
                    payment.itemsPaid());
        }

        @Override
        public String toString() {
            return "CardPaymentResponse[transferGroupId=" + transferGroupId + "]";
        }
    }

    private static BigDecimal amount(Money money) {
        return money == null ? null : money.amount();
    }
}
