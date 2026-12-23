package com.budgetowl.debt.web;

import com.budgetowl.debt.service.PlannedExtraView;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Response bodies for the planned-extra endpoints (ADR-0057). Amounts are strings on the wire
 * (ADR-0006), months are {@code "2026-12"}, and nothing is formatted.
 */
public final class PlannedExtraResponses {

    private PlannedExtraResponses() {}

    /**
     * One planned extra.
     *
     * @param debtId the debt it was planned for, or null for Let the plan decide
     * @param debtName that debt's name, or null
     * @param currency the debt's, or the base currency when the plan decides
     * @param paid the parts of the payments linked to it
     * @param remaining {@code max(0, amount − paid)}
     * @param counted what the plan counts of it: nothing for a past month, {@code remaining} for
     *     the current one, {@code amount} for a later one, and nothing where no rung can take it
     * @param target where the money goes now, derived on every read
     * @param notNeeded set on the plan's upcoming list: true when no rung can take the money
     */
    public record PlannedExtraResponse(
            UUID id,
            UUID debtId,
            String debtName,
            String month,
            String currency,
            BigDecimal amount,
            String note,
            BigDecimal paid,
            BigDecimal remaining,
            BigDecimal counted,
            TargetResponse target,
            Boolean notNeeded,
            long version) {

        public static PlannedExtraResponse of(PlannedExtraView view) {
            return new PlannedExtraResponse(
                    view.id(),
                    view.debtId(),
                    view.debtName(),
                    view.month().toString(),
                    view.amount().currency().getCurrencyCode(),
                    view.amount().amount(),
                    view.note(),
                    view.paid().amount(),
                    view.remaining().amount(),
                    view.counted().amount(),
                    TargetResponse.of(view.target()),
                    view.notNeeded(),
                    view.version());
        }

        /** Redacted: an amount and a note. */
        @Override
        public String toString() {
            return "PlannedExtraResponse[id=" + id + ", month=" + month + "]";
        }
    }

    /**
     * Where a planned extra's money goes now.
     *
     * @param debtId the debt, or null when none can take it
     * @param reason null when {@code debtId} takes it; else {@code archived}, {@code paid-off} (it
     *     rolls on to the plan's top rung) or {@code no-rung}
     */
    public record TargetResponse(UUID debtId, String name, String reason) {

        static TargetResponse of(PlannedExtraView.Target target) {
            return target == null
                    ? null
                    : new TargetResponse(target.debtId(), target.name(), target.reason());
        }

        /** Redacted: a debt's name. */
        @Override
        public String toString() {
            return "TargetResponse[debtId=" + debtId + ", reason=" + reason + "]";
        }
    }

    /**
     * What a planned extra can be at most in a month (#128).
     *
     * @param limits Let the plan decide first ({@code debtId} null), then each open debt. A {@code
     *     maximum} of zero means the plan has that debt cleared before the month
     */
    public record PlannedExtraLimitsResponse(String month, List<LimitResponse> limits) {

        public static PlannedExtraLimitsResponse of(
                com.budgetowl.debt.service.PlannedExtraLimits limits) {
            return new PlannedExtraLimitsResponse(
                    limits.month().toString(),
                    limits.limits().stream()
                            .map(
                                    limit ->
                                            new LimitResponse(
                                                    limit.debtId(),
                                                    limit.currency().getCurrencyCode(),
                                                    limit.maximum(),
                                                    limit.targetDebtId(),
                                                    limit.targetName(),
                                                    FiguresResponse.of(limit.figures())))
                            .toList());
        }
    }

    /**
     * One limit: a debt's, or Let the plan decide's when {@code debtId} is null.
     *
     * @param targetDebtId Let the plan decide's entry only (#134): the debt its money pays in the
     *     month asked, absent when no rung still owes then
     * @param targetName that debt's name
     */
    public record LimitResponse(
            UUID debtId,
            String currency,
            BigDecimal maximum,
            @com.fasterxml.jackson.annotation.JsonInclude(
                            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                    UUID targetDebtId,
            @com.fasterxml.jackson.annotation.JsonInclude(
                            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                    String targetName,
            @com.fasterxml.jackson.annotation.JsonInclude(
                            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                    FiguresResponse figures) {

        /** Redacted: no amounts in logs. */
        @Override
        public String toString() {
            return "LimitResponse[debtId=" + debtId + "]";
        }
    }

    /**
     * How a limit's {@code maximum} is reached that month (owner, 0.6.11): owed at the start, plus
     * interest, less the plan's payment (minimum or regular payment, share of the regular extra,
     * rolled-over money) and the other planned extras. Absent when the plan has no row that month.
     */
    public record FiguresResponse(
            BigDecimal opening,
            BigDecimal interest,
            BigDecimal planPayment,
            BigDecimal otherExtras) {

        static FiguresResponse of(
                com.budgetowl.debt.service.PayoffPlanService.MonthFigures figures) {
            return figures == null
                    ? null
                    : new FiguresResponse(
                            figures.opening().amount(),
                            figures.interest().amount(),
                            figures.planPayment().amount(),
                            figures.otherExtras().amount());
        }

        /** Redacted: no amounts in logs. */
        @Override
        public String toString() {
            return "FiguresResponse[]";
        }
    }

    /** The page envelope every collection returns (docs/guides/api-style.md). */
    public record PlannedExtraPageResponse(
            List<PlannedExtraResponse> content,
            int page,
            int size,
            long totalElements,
            int totalPages) {

        public static PlannedExtraPageResponse of(PlannedExtraView.Page page) {
            return new PlannedExtraPageResponse(
                    page.content().stream().map(PlannedExtraResponse::of).toList(),
                    page.page(),
                    page.size(),
                    page.totalElements(),
                    page.totalPages());
        }
    }
}
