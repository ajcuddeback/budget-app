package com.budgetowl.card.web;

import com.budgetowl.card.service.CashBackReport;
import com.budgetowl.card.service.CashBackSummary;
import com.budgetowl.card.service.CashBackView;
import com.budgetowl.common.Money;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

/** Request and response bodies for a card's cash back. Amounts are strings (ADR-0006). */
public final class CashBackDtos {

    private CashBackDtos() {}

    /**
     * <b>Record cash back</b>.
     *
     * @param depositAccountId where it was paid; absent (or the card) is a statement credit
     * @param bankMatchToken a row the bank brought in, from {@code POST /api/bank-candidates}
     * @param bankRowsDeclined the person was offered a bank row and recorded a new one (rule 28a)
     */
    public record RecordCashBackRequest(
            @NotBlank
                    @Pattern(
                            regexp = "[0-9]{1,15}(\\.[0-9]{1,4})?",
                            message =
                                    "must be a positive decimal amount with at most 15 integer"
                                            + " digits and 4 decimal places")
                    String amount,
            @NotNull LocalDate date,
            UUID depositAccountId,
            @Size(max = 500) String note,
            @Size(min = 1, max = 200) String bankMatchToken,
            Boolean bankRowsDeclined) {

        @Override
        public String toString() {
            return "RecordCashBackRequest[redacted]";
        }
    }

    /** A card's reward rate, in percent: {@code "1.5"} is 1.5%. Null clears it. */
    public record CashBackRateRequest(
            @Pattern(
                            regexp = "[0-9]{1,3}(\\.[0-9]{1,3})?",
                            message = "must be a percentage with at most 3 decimal places")
                    String rate) {}

    /** One cash back. {@code amount} is positive, in {@code currency}, the card's. */
    public record CashBackResponse(
            UUID id,
            UUID cardAccountId,
            UUID transactionId,
            LocalDate date,
            BigDecimal amount,
            String currency,
            UUID accountId,
            String accountName,
            boolean statementCredit,
            boolean recordedTransaction,
            boolean fromBank) {

        static CashBackResponse of(CashBackView view) {
            return new CashBackResponse(
                    view.id(),
                    view.cardAccountId(),
                    view.transactionId(),
                    view.date(),
                    view.amount().amount(),
                    view.amount().currency().getCurrencyCode(),
                    view.accountId(),
                    view.accountName(),
                    view.statementCredit(),
                    view.recordedTransaction(),
                    view.fromBank());
        }

        @Override
        public String toString() {
            return "CashBackResponse[id=" + id + "]";
        }
    }

    /**
     * A card's cash back section.
     *
     * @param year this calendar year, in the instance's time zone; {@code lastYear} is the one
     *     before
     * @param estimateThisMonth {@code rate} percent of {@code purchasesThisMonth}: an estimate that
     *     moves no money. Null without a rate
     */
    public record CashBackSummaryResponse(
            UUID cardAccountId,
            String currency,
            int year,
            BigDecimal thisYear,
            BigDecimal lastYear,
            BigDecimal rate,
            YearMonth month,
            BigDecimal purchasesThisMonth,
            BigDecimal estimateThisMonth,
            List<CashBackResponse> recent) {

        static CashBackSummaryResponse of(CashBackSummary summary) {
            return new CashBackSummaryResponse(
                    summary.cardAccountId(),
                    summary.thisYear().currency().getCurrencyCode(),
                    summary.year(),
                    summary.thisYear().amount(),
                    summary.lastYear().amount(),
                    summary.rate(),
                    summary.month(),
                    summary.purchasesThisMonth().amount(),
                    amount(summary.estimateThisMonth()),
                    summary.recent().stream().map(CashBackResponse::of).toList());
        }

        @Override
        public String toString() {
            return "CashBackSummaryResponse[cardAccountId=" + cardAccountId + "]";
        }
    }

    /** Every card's cash back this year and last, and the totals per currency. */
    public record CashBackReportResponse(
            int year, List<CardCashBackResponse> cards, List<CashBackTotalResponse> totals) {

        static CashBackReportResponse of(CashBackReport report) {
            return new CashBackReportResponse(
                    report.year(),
                    report.cards().stream().map(CardCashBackResponse::of).toList(),
                    report.totals().stream().map(CashBackTotalResponse::of).toList());
        }

        @Override
        public String toString() {
            return "CashBackReportResponse[cards=" + cards.size() + "]";
        }
    }

    /** One card's line in the report. */
    public record CardCashBackResponse(
            UUID accountId,
            String name,
            String lastFour,
            boolean archived,
            String currency,
            BigDecimal thisYear,
            BigDecimal lastYear) {

        static CardCashBackResponse of(CashBackReport.Card card) {
            return new CardCashBackResponse(
                    card.accountId(),
                    card.name(),
                    card.lastFour(),
                    card.archived(),
                    card.thisYear().currency().getCurrencyCode(),
                    card.thisYear().amount(),
                    card.lastYear().amount());
        }

        @Override
        public String toString() {
            return "CardCashBackResponse[accountId=" + accountId + "]";
        }
    }

    /** Every card in one currency. */
    public record CashBackTotalResponse(String currency, BigDecimal thisYear, BigDecimal lastYear) {

        static CashBackTotalResponse of(CashBackReport.Total total) {
            return new CashBackTotalResponse(
                    total.thisYear().currency().getCurrencyCode(),
                    total.thisYear().amount(),
                    total.lastYear().amount());
        }

        @Override
        public String toString() {
            return "CashBackTotalResponse[currency=" + currency + "]";
        }
    }

    private static BigDecimal amount(Money money) {
        return money == null ? null : money.amount();
    }
}
