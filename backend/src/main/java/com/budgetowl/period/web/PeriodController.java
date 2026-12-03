package com.budgetowl.period.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.common.MonthTerm;
import com.budgetowl.envelope.service.EnvelopeService;
import com.budgetowl.period.service.Breakdown;
import com.budgetowl.period.service.PeriodSummary;
import com.budgetowl.period.service.PeriodSummaryService;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * What a household has left to spend in one month.
 *
 * <p>One endpoint, because the Bills &amp; Income page leads with one figure and a page that
 * assembled it from three responses could show a headline its own blocks disagree with.
 */
@RestController
@RequestMapping("/api/periods")
public class PeriodController {

    private final PeriodSummaryService summaries;
    private final EnvelopeService envelopes;

    public PeriodController(PeriodSummaryService summaries, EnvelopeService envelopes) {
        this.summaries = summaries;
        this.envelopes = envelopes;
    }

    /**
     * The month's repeating envelopes are copied into it first, in their own transaction, so a
     * month that is planned has them as rows as well as in its figure (ADR-0051).
     *
     * @param period the month, as {@code 2026-08}. Bound by Spring as a {@code YearMonth}, so a
     *     malformed one is a {@code 400} before anything here runs and never reaches a query
     */
    @GetMapping("/{period}/summary")
    SummaryResponse summary(TransportAuthentication caller, @PathVariable YearMonth period) {
        envelopes.fill(caller.userId(), period);
        return SummaryResponse.of(summaries.summarise(caller.userId(), period));
    }

    /**
     * The five terms and the subtraction.
     *
     * @param owed the total debt balance — the <b>Owed</b> card. <b>Not</b> part of the
     *     subtraction: it is a balance rather than a monthly commitment
     * @param debtMinimumsNotInBills the fourth term, and the only debt figure {@code left} loses.
     *     The minimums already carried by a bill row are excluded, so a card's minimum is counted
     *     once (docs/features/debt-plan.md)
     * @param goalsSetAside the fifth term (slice 11): what the month's goals set aside, each the
     *     greater of its plan and what was recorded (docs/features/goals.md)
     * @param debtPlanExtra the payoff plan's amount beyond its minimums, or null. Counted in the
     *     debt payments, so in {@code committed}, and subtracted from {@code left} (ADR-0052)
     * @param debtPlanExtraExceedsLeft always false: the extra is already inside {@code left}, so a
     *     plan the month cannot pay reads as a negative {@code left}
     * @param left <b>goes negative</b>, and a client must render that rather than clamping it: "you
     *     are £180 short this month" is the information
     * @param committed {@code income − left}, with its four parts (ADR-0049). New and optional:
     *     every field above keeps its meaning
     * @param billsExcludingDebts the bills that pay no debt's minimum
     * @param debtPayments every debt's payment this month, by its bill or at its minimum
     * @param breakdown each part, item by item, with what it leaves out and why
     */
    public record SummaryResponse(
            String period,
            BigDecimal income,
            BigDecimal bills,
            BigDecimal billsOutstanding,
            BigDecimal billsOverdue,
            BigDecimal envelopesAllocated,
            BigDecimal owed,
            int debtCount,
            BigDecimal debtMinimums,
            BigDecimal debtMinimumsNotInBills,
            BigDecimal goalsSetAside,
            int goalsCounted,
            BigDecimal debtPlanExtra,
            boolean debtPlanExtraExceedsLeft,
            BigDecimal left,
            String currency,
            BigDecimal committed,
            BigDecimal billsExcludingDebts,
            BigDecimal debtPayments,
            BreakdownResponse breakdown) {

        /** Redacted: a generated one would put a household's whole month into a log line. */
        @Override
        public String toString() {
            return "SummaryResponse[period=" + period + "]";
        }

        static SummaryResponse of(PeriodSummary summary) {
            Breakdown parts = summary.breakdown();
            return new SummaryResponse(
                    summary.period().toString(),
                    summary.income().amount(),
                    summary.bills().amount(),
                    summary.billsOutstanding().amount(),
                    summary.billsOverdue().amount(),
                    summary.envelopesAllocated().amount(),
                    summary.owed().amount(),
                    summary.debtCount(),
                    summary.debtMinimums().amount(),
                    summary.debtMinimumsNotInBills().amount(),
                    summary.goalsSetAside().amount(),
                    summary.goalsCounted(),
                    summary.debtPlanExtra() == null ? null : summary.debtPlanExtra().amount(),
                    summary.debtPlanExtraExceedsLeft(),
                    summary.left().amount(),
                    summary.left().currency().getCurrencyCode(),
                    summary.committed().amount(),
                    summary.billsExcludingDebts().amount(),
                    summary.debtPayments().amount(),
                    new BreakdownResponse(
                            TermResponse.of(parts.bills()),
                            TermResponse.of(parts.envelopes()),
                            DebtPaymentsResponse.of(parts.debtPayments()),
                            TermResponse.of(parts.goals())));
        }
    }

    /** The four parts of {@code committed}. */
    public record BreakdownResponse(
            TermResponse bills,
            TermResponse envelopes,
            DebtPaymentsResponse debtPayments,
            TermResponse goals) {

        @Override
        public String toString() {
            return "BreakdownResponse[redacted]";
        }
    }

    /**
     * One part: its amount, the items that sum to it, and the items of that kind that add nothing.
     */
    public record TermResponse(
            BigDecimal amount, List<ItemResponse> items, List<NotCountedResponse> notCounted) {

        @Override
        public String toString() {
            return "TermResponse[items=" + items.size() + "]";
        }

        static TermResponse of(MonthTerm term) {
            return new TermResponse(
                    term.amount().amount(),
                    term.items().stream()
                            .map(
                                    item ->
                                            new ItemResponse(
                                                    item.id(), item.name(), item.amount().amount()))
                            .toList(),
                    NotCountedResponse.of(term.notCounted()));
        }
    }

    public record ItemResponse(UUID id, String name, BigDecimal amount) {

        @Override
        public String toString() {
            return "ItemResponse[id=" + id + "]";
        }
    }

    /**
     * @param reason {@code NOTHING_THIS_MONTH}, {@code OTHER_CURRENCY} or {@code ARCHIVED}. A
     *     client shows a reason it does not know as the item's name alone
     * @param repeatsFrom {@code 2027-01} for an envelope that repeats every month from a later
     *     month; otherwise null
     */
    public record NotCountedResponse(UUID id, String name, String reason, String repeatsFrom) {

        @Override
        public String toString() {
            return "NotCountedResponse[id=" + id + ", reason=" + reason + "]";
        }

        static List<NotCountedResponse> of(List<MonthTerm.NotCounted> notCounted) {
            return notCounted.stream()
                    .map(
                            item ->
                                    new NotCountedResponse(
                                            item.id(),
                                            item.name(),
                                            item.reason().name(),
                                            item.repeatsFrom() == null
                                                    ? null
                                                    : item.repeatsFrom().toString()))
                    .toList();
        }
    }

    /**
     * @param planExtra the payoff plan's monthly extra, counted in {@code amount} as its own row,
     *     or null. New and optional (ADR-0052)
     * @param plannedExtras the month's planned extras, each counted in {@code amount} by its {@code
     *     counted}. New and optional (ADR-0057)
     */
    public record DebtPaymentsResponse(
            BigDecimal amount,
            List<DebtPaymentResponse> items,
            List<NotCountedResponse> notCounted,
            BigDecimal planExtra,
            List<PlannedExtraRowResponse> plannedExtras) {

        @Override
        public String toString() {
            return "DebtPaymentsResponse[items=" + items.size() + "]";
        }

        static DebtPaymentsResponse of(Breakdown.DebtPayments line) {
            return new DebtPaymentsResponse(
                    line.amount().amount(),
                    line.items().stream()
                            .map(
                                    item ->
                                            new DebtPaymentResponse(
                                                    item.debtId(),
                                                    item.name(),
                                                    item.amount().amount(),
                                                    item.billId(),
                                                    item.billName()))
                            .toList(),
                    NotCountedResponse.of(line.notCounted()),
                    line.planExtra() == null ? null : line.planExtra().amount(),
                    line.plannedExtras().stream()
                            .map(
                                    row ->
                                            new PlannedExtraRowResponse(
                                                    row.id(),
                                                    row.debtId(),
                                                    row.debtName(),
                                                    row.target() == null
                                                            ? null
                                                            : new PlannedExtraTargetResponse(
                                                                    row.target().debtId(),
                                                                    row.target().name(),
                                                                    row.target().reason()),
                                                    row.amount().amount(),
                                                    row.counted().amount()))
                            .toList());
        }
    }

    /**
     * A planned extra in the month (ADR-0057).
     *
     * @param debtId the debt it was planned for, or null for Let the plan decide
     * @param target where the money goes now
     * @param amount what was planned
     * @param counted the part the plan can spend: the only part counted in the month
     */
    public record PlannedExtraRowResponse(
            UUID id,
            UUID debtId,
            String debtName,
            PlannedExtraTargetResponse target,
            BigDecimal amount,
            BigDecimal counted) {

        @Override
        public String toString() {
            return "PlannedExtraRowResponse[id=" + id + "]";
        }
    }

    /** Where a planned extra's money goes; {@code reason} null when {@code debtId} takes it. */
    public record PlannedExtraTargetResponse(UUID debtId, String name, String reason) {

        @Override
        public String toString() {
            return "PlannedExtraTargetResponse[debtId=" + debtId + "]";
        }
    }

    /**
     * @param id the debt
     * @param billId the bill that pays it this month, or null when it counts at its minimum
     */
    public record DebtPaymentResponse(
            UUID id, String name, BigDecimal amount, UUID billId, String billName) {

        @Override
        public String toString() {
            return "DebtPaymentResponse[id=" + id + "]";
        }
    }
}
