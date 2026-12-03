package com.budgetowl.networth.web;

import com.budgetowl.networth.service.DebtPlanHistoryView;
import com.budgetowl.networth.service.DebtPlanHistoryView.Kind;
import com.budgetowl.networth.service.DebtPlanHistoryView.Part;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * The wire shapes of {@code GET /api/debt-plan/history}. Amounts are {@code BigDecimal}, which the
 * application's JSON module writes as strings (ADR-0006); days are ISO dates and months are {@code
 * 2026-08}. Never an entity.
 */
public final class DebtPlanHistoryResponses {

    private DebtPlanHistoryResponses() {}

    /**
     * @param startsOn the first day of the Actual line, or null when there is no plan yet
     * @param startsWith what sets it, or null
     * @param points oldest first, the last being today; a day before the start is absent, not zero
     * @param milestones oldest first
     * @param paidByMonth passed months, oldest first
     */
    public record DebtPlanHistoryResponse(
            String currency,
            LocalDate startsOn,
            StartsWithResponse startsWith,
            List<PointResponse> points,
            List<MilestoneResponse> milestones,
            List<MonthPaidResponse> paidByMonth) {

        public static DebtPlanHistoryResponse of(DebtPlanHistoryView view) {
            return new DebtPlanHistoryResponse(
                    view.currency(),
                    view.startsOn(),
                    view.startsWith() == null
                            ? null
                            : new StartsWithResponse(
                                    view.startsWith().part(), view.startsWith().name()),
                    view.points().stream()
                            .map(point -> new PointResponse(point.day(), point.balance()))
                            .toList(),
                    view.milestones().stream()
                            .map(
                                    milestone ->
                                            new MilestoneResponse(
                                                    milestone.day(),
                                                    milestone.kind(),
                                                    milestone.debtName(),
                                                    milestone.strategy(),
                                                    milestone.monthlyAmount(),
                                                    milestone.previousStrategy(),
                                                    milestone.previousMonthlyAmount()))
                            .toList(),
                    view.paidByMonth().stream()
                            .map(
                                    row ->
                                            new MonthPaidResponse(
                                                    row.month().toString(),
                                                    row.paid(),
                                                    row.plannedExtra()))
                            .toList());
        }

        @Override
        public String toString() {
            return "DebtPlanHistoryResponse[points=" + points.size() + "]";
        }
    }

    /** {@code part} is {@code PLAN} or {@code DEBT}; the name is the debt's, null for the plan. */
    public record StartsWithResponse(Part part, String name) {

        @Override
        public String toString() {
            return "StartsWithResponse[part=" + part + "]";
        }
    }

    public record PointResponse(LocalDate day, BigDecimal balance) {

        @Override
        public String toString() {
            return "PointResponse[day=" + day + "]";
        }
    }

    /**
     * A {@code PAID_OFF} carries {@code debtName}; a {@code PLAN_CHANGED} carries the strategy and
     * monthly total after the change and before it. There is no extra: a snapshot does not store
     * it.
     */
    public record MilestoneResponse(
            LocalDate day,
            Kind kind,
            String debtName,
            String strategy,
            BigDecimal monthlyAmount,
            String previousStrategy,
            BigDecimal previousMonthlyAmount) {

        @Override
        public String toString() {
            return "MilestoneResponse[day=" + day + ", kind=" + kind + "]";
        }
    }

    /**
     * @param plannedExtra of {@code paid}, the parts that fulfilled a planned extra, or null when
     *     none did (ADR-0057). New and optional
     */
    public record MonthPaidResponse(String month, BigDecimal paid, BigDecimal plannedExtra) {

        @Override
        public String toString() {
            return "MonthPaidResponse[month=" + month + "]";
        }
    }
}
