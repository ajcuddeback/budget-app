package com.budgetowl.income.web;

import com.budgetowl.common.schedule.web.ScheduleResponse;
import com.budgetowl.income.domain.PayKind;
import com.budgetowl.income.domain.SourceOfTruth;
import com.budgetowl.income.service.IncomeForPeriod;
import com.budgetowl.income.service.IncomeView;
import com.budgetowl.income.service.PaycheckView;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Response bodies for the income endpoints. The entity never appears in one. */
public final class IncomeResponses {

    private IncomeResponses() {}

    /**
     * One income source, with what it is worth in the month asked about.
     *
     * @param amount one paycheck's plan figure under the terms in effect at the month's end — the
     *     low end for hourly pay, so a client that reads nothing else shows a sensible figure
     * @param maxAmount the high-end paycheck of hourly terms; null for a fixed amount
     * @param hourlyRate take-home per hour; with {@code minHours} and {@code maxHours}, null unless
     *     {@code payKind} is {@code HOURLY}
     * @param endDate set on a source retired with one: its paychecks up to it still count
     * @param dates when it arrives that month — <b>three for a fortnightly wage in some months</b>,
     *     which is the month the household actually has and not a figure to be averaged flat
     * @param paychecks one per date, with its plan figure and what was marked received
     * @param expectedForPeriod what the month counts from this source: received amounts, and the
     *     plan for the rest
     */
    public record IncomeResponse(
            UUID id,
            String name,
            BigDecimal amount,
            String currency,
            PayKind payKind,
            BigDecimal hourlyRate,
            BigDecimal minHours,
            BigDecimal maxHours,
            BigDecimal maxAmount,
            ScheduleResponse schedule,
            UUID accountId,
            String accountName,
            SourceOfTruth sourceOfTruth,
            boolean active,
            LocalDate startDate,
            LocalDate endDate,
            List<LocalDate> dates,
            List<PaycheckResponse> paychecks,
            BigDecimal expectedForPeriod,
            Instant createdAt,
            Instant updatedAt,
            long version) {

        /** Redacted: a generated one would put somebody's salary into any log line. */
        @Override
        public String toString() {
            return "IncomeResponse[id=" + id + ", active=" + active + "]";
        }

        static IncomeResponse of(IncomeView view) {
            return new IncomeResponse(
                    view.id(),
                    view.name(),
                    view.amount().amount(),
                    view.amount().currency().getCurrencyCode(),
                    view.payKind(),
                    view.hourlyRate() == null ? null : view.hourlyRate().amount(),
                    view.minHours(),
                    view.maxHours(),
                    view.maxAmount() == null ? null : view.maxAmount().amount(),
                    ScheduleResponse.of(view.recurrence()),
                    view.accountId(),
                    view.accountName(),
                    view.sourceOfTruth(),
                    view.active(),
                    view.startDate(),
                    view.endDate(),
                    view.dates(),
                    view.paychecks().stream().map(PaycheckResponse::of).toList(),
                    view.expectedForPeriod().amount(),
                    view.createdAt(),
                    view.updatedAt(),
                    view.version());
        }
    }

    /**
     * One paycheck.
     *
     * @param plannedAmount the plan figure under the terms in effect on {@code payDate}
     * @param receivedAmount what arrived, once {@code received}; null before
     * @param receivedWithoutDeposit received, and no deposit records it (#116): a deposit can be
     *     linked to it, which fills it in
     */
    public record PaycheckResponse(
            UUID incomeSourceId,
            LocalDate payDate,
            BigDecimal plannedAmount,
            BigDecimal receivedAmount,
            String currency,
            UUID transactionId,
            boolean received,
            boolean recordedTransaction,
            boolean receivedWithoutDeposit) {

        /** Redacted: a generated one would put somebody's pay into any log line. */
        @Override
        public String toString() {
            return "PaycheckResponse[payDate=" + payDate + ", received=" + received + "]";
        }

        static PaycheckResponse of(PaycheckView view) {
            return new PaycheckResponse(
                    view.incomeSourceId(),
                    view.payDate(),
                    view.plannedAmount().amount(),
                    view.receivedAmount() == null ? null : view.receivedAmount().amount(),
                    view.plannedAmount().currency().getCurrencyCode(),
                    view.transactionId(),
                    view.received(),
                    view.recordedTransaction(),
                    view.receivedWithoutDeposit());
        }
    }

    /**
     * One month's income sources and what they come to.
     *
     * @param total an <b>expectation</b>, not a record of money that arrived (ADR-0025)
     */
    public record IncomeListResponse(
            List<IncomeResponse> content, BigDecimal total, String currency) {

        /** Redacted, for the reason {@code LedgerResponse} is. */
        @Override
        public String toString() {
            return "IncomeListResponse[sources=" + content.size() + "]";
        }

        static IncomeListResponse of(IncomeForPeriod found) {
            return new IncomeListResponse(
                    found.sources().stream().map(IncomeResponse::of).toList(),
                    found.total().amount(),
                    found.total().currency().getCurrencyCode());
        }
    }
}
