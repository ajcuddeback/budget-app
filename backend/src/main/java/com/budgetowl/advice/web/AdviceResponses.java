package com.budgetowl.advice.web;

import com.budgetowl.advice.service.MoneyAdvice;
import com.budgetowl.advice.service.OverBy;
import com.budgetowl.advice.service.Tip;
import com.budgetowl.common.Money;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Response bodies for Over by and tips. Amounts are strings in the household's base currency,
 * {@code currency}; dates are ISO days. A client renders every sentence: nothing here is formatted.
 */
final class AdviceResponses {

    private AdviceResponses() {}

    /**
     * @param today the server's date the figures were worked out on
     * @param overBy null when the month is not over
     * @param tips the current month's tips the household has not dismissed; empty for any other
     */
    record AdviceResponse(
            String period,
            String currency,
            String today,
            OverByResponse overBy,
            List<TipResponse> tips) {

        @Override
        public String toString() {
            return "AdviceResponse[period=" + period + "]";
        }

        static AdviceResponse of(MoneyAdvice advice) {
            OverBy over = advice.overBy();
            return new AdviceResponse(
                    advice.period().toString(),
                    advice.currency().getCurrencyCode(),
                    advice.today().toString(),
                    over == null ? null : OverByResponse.of(over),
                    advice.tips().stream().map(TipResponse::of).toList());
        }
    }

    /**
     * @param amount how far the month is over: {@code −left}
     * @param fromSpending the part made of spending past the plan
     * @param planned the part the plan itself needs beyond income: no money has moved for it
     * @param notFromAnAccount spending past the plan recorded with no account
     * @param accounts where the spending past the plan is, largest first
     */
    record OverByResponse(
            BigDecimal amount,
            BigDecimal fromSpending,
            BigDecimal planned,
            BigDecimal notFromAnAccount,
            List<OverByLineResponse> accounts) {

        @Override
        public String toString() {
            return "OverByResponse[accounts=" + accounts.size() + "]";
        }

        static OverByResponse of(OverBy over) {
            return new OverByResponse(
                    over.amount().amount(),
                    over.fromSpending().amount(),
                    over.planned().amount(),
                    over.notFromAnAccount().amount(),
                    over.accounts().stream().map(OverByLineResponse::of).toList());
        }
    }

    /**
     * @param accountType {@code CHECKING}, {@code SAVINGS}, {@code CREDIT_CARD}, {@code CASH} or
     *     {@code INVESTMENT}
     * @param coverFrom a savings account holding at least {@code amount}, or null
     * @param dueDate a card's next due date, current month only, or null
     * @param owed what a card owes in all, current month only, or null
     * @param incomeCovers false flags a card whose balance the pay before its due date won't cover;
     *     null when it cannot be judged
     */
    record OverByLineResponse(
            UUID accountId,
            String accountName,
            String accountType,
            BigDecimal amount,
            CoverFromResponse coverFrom,
            String dueDate,
            BigDecimal owed,
            Boolean incomeCovers) {

        @Override
        public String toString() {
            return "OverByLineResponse[accountId=" + accountId + "]";
        }

        static OverByLineResponse of(OverBy.Line line) {
            OverBy.CoverFrom cover = line.coverFrom();
            return new OverByLineResponse(
                    line.accountId(),
                    line.accountName(),
                    line.accountType().name(),
                    line.amount().amount(),
                    cover == null
                            ? null
                            : new CoverFromResponse(
                                    cover.accountId(),
                                    cover.accountName(),
                                    cover.balance().amount()),
                    line.dueDate() == null ? null : line.dueDate().toString(),
                    decimal(line.owed()),
                    line.incomeCovers());
        }
    }

    record CoverFromResponse(UUID accountId, String accountName, BigDecimal balance) {

        @Override
        public String toString() {
            return "CoverFromResponse[accountId=" + accountId + "]";
        }
    }

    /**
     * One tip, with every figure its arithmetic uses. Fields its {@code kind} does not use are
     * null; a client skips a kind it does not know.
     *
     * @param kind {@code PAY_CARD_TO_AVOID_INTEREST} or {@code CARD_SPENDING_PAST_LEFT}
     */
    record TipResponse(
            String key,
            String kind,
            UUID accountId,
            String accountName,
            UUID fromAccountId,
            String fromAccountName,
            BigDecimal amount,
            String dueDate,
            BigDecimal interest,
            BigDecimal apr,
            Integer days,
            BigDecimal fromBalance,
            BigDecimal billsBefore,
            BigDecimal incomeBefore,
            BigDecimal lowestBalance,
            BigDecimal left,
            List<CardShareResponse> cards) {

        @Override
        public String toString() {
            return "TipResponse[kind=" + kind + "]";
        }

        static TipResponse of(Tip tip) {
            return new TipResponse(
                    tip.key(),
                    tip.kind().name(),
                    tip.accountId(),
                    tip.accountName(),
                    tip.fromAccountId(),
                    tip.fromAccountName(),
                    decimal(tip.amount()),
                    tip.dueDate() == null ? null : tip.dueDate().toString(),
                    decimal(tip.interest()),
                    tip.apr(),
                    tip.days(),
                    decimal(tip.fromBalance()),
                    decimal(tip.billsBefore()),
                    decimal(tip.incomeBefore()),
                    decimal(tip.lowestBalance()),
                    decimal(tip.left()),
                    tip.cards().stream()
                            .map(
                                    share ->
                                            new CardShareResponse(
                                                    share.accountId(),
                                                    share.accountName(),
                                                    share.amount().amount()))
                            .toList());
        }
    }

    record CardShareResponse(UUID accountId, String accountName, BigDecimal amount) {

        @Override
        public String toString() {
            return "CardShareResponse[accountId=" + accountId + "]";
        }
    }

    private static BigDecimal decimal(Money money) {
        return money == null ? null : money.amount();
    }
}
