package com.budgetowl.planner.web;

import com.budgetowl.common.Money;
import com.budgetowl.planner.service.ApplyService;
import com.budgetowl.planner.service.ChangeView;
import com.budgetowl.planner.service.Comparison;
import com.budgetowl.planner.service.ComparisonRun;
import com.budgetowl.planner.service.ScenarioView;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/** The planner's response bodies. Amounts are strings (ADR-0006); no entity crosses this edge. */
public final class PlannerResponses {

    private PlannerResponses() {}

    /**
     * @param createdBy the member who made it, or null once they have been removed
     * @param needsLookCount how many changes are not applying cleanly: the real item changed since,
     *     is gone, or the payload no longer reads
     * @param changes in the order made; empty in a list
     */
    public record ScenarioResponse(
            UUID id,
            String name,
            UUID createdBy,
            int changeCount,
            int needsLookCount,
            Instant createdAt,
            Instant updatedAt,
            long version,
            List<ChangeResponse> changes) {

        static ScenarioResponse of(ScenarioView view) {
            return new ScenarioResponse(
                    view.id(),
                    view.name(),
                    view.createdBy(),
                    view.changeCount(),
                    view.needsLookCount(),
                    view.createdAt(),
                    view.updatedAt(),
                    view.version(),
                    view.changes().stream().map(ChangeResponse::of).toList());
        }

        @Override
        public String toString() {
            return "ScenarioResponse[id=" + id + "]";
        }
    }

    /**
     * @param status {@code APPLIES}, {@code TARGET_CHANGED}, {@code TARGET_GONE} or {@code
     *     UNREADABLE}
     * @param payload what the change sets; amounts are strings
     */
    public record ChangeResponse(
            UUID id,
            int seq,
            String kind,
            String targetType,
            UUID targetId,
            String targetName,
            String status,
            JsonNode payload,
            Instant createdAt,
            DebtRemovedResponse debtRemoved) {

        static ChangeResponse of(ChangeView view) {
            return new ChangeResponse(
                    view.id(),
                    view.seq(),
                    view.kind().name(),
                    view.targetType().name(),
                    view.targetId(),
                    view.targetName(),
                    view.status().name(),
                    view.payload(),
                    view.createdAt(),
                    DebtRemovedResponse.of(view.debtRemoved()));
        }

        @Override
        public String toString() {
            return "ChangeResponse[id=" + id + "]";
        }
    }

    /**
     * The debt a removed bill pays. In the scenario its minimum goes with the bill; in the real
     * budget it stays until the debt is paid off or archived (#135). Absent otherwise.
     */
    public record DebtRemovedResponse(UUID debtId, String debtName) {

        static DebtRemovedResponse of(ChangeView.DebtRemoved removed) {
            return removed == null
                    ? null
                    : new DebtRemovedResponse(removed.debtId(), removed.debtName());
        }
    }

    /**
     * @param targetId the real item the change made or changed; null for the debt plan
     * @param scenario the scenario now, without the change
     */
    public record AppliedResponse(
            String kind, String targetType, UUID targetId, ScenarioResponse scenario) {

        static AppliedResponse of(ApplyService.Applied applied, ScenarioView scenario) {
            return new AppliedResponse(
                    applied.kind().name(),
                    applied.targetType().name(),
                    applied.targetId(),
                    ScenarioResponse.of(scenario));
        }
    }

    /** One month, real beside scenario, with scenario less real worked out on the server. */
    public record ComparisonResponse(
            String month,
            String currency,
            FiguresResponse real,
            FiguresResponse scenario,
            FiguresResponse difference,
            List<LineResponse> bills,
            List<LineResponse> income,
            List<LineResponse> envelopes,
            List<LineResponse> goals,
            PlanLineResponse debtPlanExtra,
            List<ChangeResponse> changes,
            NoteResponse note) {

        public static ComparisonResponse of(Comparison comparison) {
            return new ComparisonResponse(
                    comparison.month().toString(),
                    comparison.currency().getCurrencyCode(),
                    FiguresResponse.of(comparison.real()),
                    FiguresResponse.of(comparison.scenario()),
                    FiguresResponse.of(comparison.difference()),
                    comparison.bills().stream().map(LineResponse::of).toList(),
                    comparison.income().stream().map(LineResponse::of).toList(),
                    comparison.envelopes().stream().map(LineResponse::of).toList(),
                    comparison.goals().stream().map(LineResponse::of).toList(),
                    PlanLineResponse.of(comparison.debtPlanExtra()),
                    comparison.changes().stream().map(ChangeResponse::of).toList(),
                    comparison.note() == null
                            ? null
                            : new NoteResponse(
                                    comparison.note().code(), comparison.note().message()));
        }

        @Override
        public String toString() {
            return "ComparisonResponse[month=" + month + "]";
        }
    }

    /**
     * A run of months, real beside scenario (#86).
     *
     * @param realDebtFree when the real plan clears its last debt, as {@code 2027-03}; absent when
     *     one never clears or there is none
     * @param scenarioDebtFree the same with the scenario's changes
     */
    public record RunResponse(
            String currency,
            List<RunMonthResponse> months,
            String realDebtFree,
            String scenarioDebtFree) {

        public static RunResponse of(ComparisonRun run) {
            return new RunResponse(
                    run.currency().getCurrencyCode(),
                    run.months().stream().map(RunMonthResponse::of).toList(),
                    run.realDebtFree() == null ? null : run.realDebtFree().toString(),
                    run.scenarioDebtFree() == null ? null : run.scenarioDebtFree().toString());
        }

        @Override
        public String toString() {
            return "RunResponse[months=" + months.size() + "]";
        }
    }

    public record RunMonthResponse(
            String month,
            FiguresResponse real,
            FiguresResponse scenario,
            FiguresResponse difference) {

        static RunMonthResponse of(ComparisonRun.Month month) {
            return new RunMonthResponse(
                    month.month().toString(),
                    FiguresResponse.of(month.real()),
                    FiguresResponse.of(month.scenario()),
                    FiguresResponse.of(month.difference()));
        }

        @Override
        public String toString() {
            return "RunMonthResponse[month=" + month + "]";
        }
    }

    public record FiguresResponse(
            BigDecimal income,
            BigDecimal billsExcludingDebts,
            BigDecimal envelopesAllocated,
            BigDecimal debtPayments,
            BigDecimal goalsSetAside,
            BigDecimal committed,
            BigDecimal left,
            BigDecimal overPlan,
            BigDecimal notInPlan) {

        static FiguresResponse of(Comparison.Figures figures) {
            return new FiguresResponse(
                    figures.income().amount(),
                    figures.billsExcludingDebts().amount(),
                    figures.envelopesAllocated().amount(),
                    figures.debtPayments().amount(),
                    figures.goalsSetAside().amount(),
                    figures.committed().amount(),
                    figures.left().amount(),
                    figures.overPlan().amount(),
                    figures.notInPlan().amount());
        }
    }

    /**
     * @param mark {@code ADDED}, {@code EDITED}, {@code REMOVED}, {@code STALE}, or null
     * @param debtRemoved on a removed bill that pays a debt, the debt that goes with it in the
     *     scenario; absent otherwise
     * @param pausedFrom on a goal's line the scenario pauses (a monthly amount of zero) from a
     *     month at or before the one shown, as {@code 2027-03}; absent otherwise (#136)
     * @param needsLook the line's change no longer applies as written, so the client says <em>Needs
     *     a look</em> as the change list does; false on a line no change touches (#91)
     */
    public record LineResponse(
            UUID id,
            String name,
            BigDecimal real,
            BigDecimal scenario,
            String mark,
            DebtRemovedResponse debtRemoved,
            String pausedFrom,
            boolean needsLook) {

        static LineResponse of(Comparison.Line line) {
            return new LineResponse(
                    line.id(),
                    line.name(),
                    amount(line.real()),
                    amount(line.scenario()),
                    line.mark() == null ? null : line.mark().name(),
                    DebtRemovedResponse.of(line.debtRemoved()),
                    line.pausedFrom() == null ? null : line.pausedFrom().toString(),
                    line.needsLook());
        }

        @Override
        public String toString() {
            return "LineResponse[id=" + id + "]";
        }
    }

    public record PlanLineResponse(
            BigDecimal real, BigDecimal scenario, String mark, boolean needsLook) {

        static PlanLineResponse of(Comparison.PlanLine line) {
            return new PlanLineResponse(
                    amount(line.real()),
                    amount(line.scenario()),
                    line.mark() == null ? null : line.mark().name(),
                    line.needsLook());
        }
    }

    /** A code the client words (ADR-0023), with an English fallback for logs. */
    public record NoteResponse(String code, String message) {}

    private static BigDecimal amount(Money money) {
        return money == null ? null : money.amount();
    }
}
