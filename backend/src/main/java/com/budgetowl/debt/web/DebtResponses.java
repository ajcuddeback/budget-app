package com.budgetowl.debt.web;

import com.budgetowl.card.web.CardUsageResponses.CreditUsageResponse;
import com.budgetowl.common.BankCheck;
import com.budgetowl.common.Money;
import com.budgetowl.common.PayUrls;
import com.budgetowl.debt.service.DebtDetailView;
import com.budgetowl.debt.service.DebtPastBalanceService;
import com.budgetowl.debt.service.DebtPaymentService;
import com.budgetowl.debt.service.DebtPaymentView;
import com.budgetowl.debt.service.DebtView;
import com.budgetowl.debt.service.DebtsView;
import com.budgetowl.debt.service.PaymentPreview;
import com.budgetowl.debt.service.PlanView;
import com.budgetowl.debt.service.SolvedTermsView;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Response bodies for the debt endpoints. <b>Entities are never response bodies.</b>
 *
 * <p><b>Amounts and the rate cross the wire as strings</b> (ADR-0006) — every {@code BigDecimal}
 * here is serialized by {@code MoneyJsonModule}, so a response cannot emit a bare JSON number by
 * omission. Most JSON parsers, JavaScript's included, read a JSON number as a double, and {@code
 * 22.9} is not exactly representable as one.
 *
 * <p>Nothing is <b>formatted</b>: no currency symbols, no thousands separators, no locale dates.
 * Those are decisions the client makes. Months are {@code "2027-04"} strings everywhere, because a
 * payoff date derived from monthly arithmetic cannot be day-accurate and a date that pretended
 * otherwise would be false precision on the wire.
 *
 * <p>Every solver figure travels with its source — {@code ENTERED}, {@code SOLVED} or {@code
 * FROM_PLAN} — because a figure the app worked out must never be mistaken for one the household
 * asserted.
 */
public final class DebtResponses {

    private DebtResponses() {}

    /**
     * One debt.
     *
     * @param apr null where a rate was neither entered nor derivable; {@code aprDerivable} tells
     *     that apart from a rate nobody has supplied yet
     * @param monthsLeft and {@code payoffMonth} null together with {@code projectionReason} set —
     *     {@code never-clears} is a fact about the terms, not a fault in them
     * @param rung null for a debt that is not in the ladder: archived, settled, or at zero
     * @param nextTermsChange the month ({@code "2027-01"}) of the next change of terms already
     *     scheduled, or null (ADR-0056). The terms above are the current month's
     * @param creditLimit a revolving debt's own limit (#64), or null; ignored while {@code
     *     creditLimitFromCard}, when the limit is the card's
     * @param creditUsage the balance against the limit in force, or null (installment, no limit)
     * @param replacesDebtId the hand-kept debt this card-backed one took over from, by Follow the
     *     linked card (ADR-0092), or null. Absent from a server a release behind
     * @param bankCheck for a loan the bank keeps, when Nightjar Budget last reached the bank and
     *     whether it is failing to now (#174, bank-connections.md rule 33b); null for any other
     *     debt, and absent from a server a release behind
     */
    public record DebtResponse(
            UUID id,
            String name,
            String kind,
            String type,
            String servicer,
            String currency,
            BigDecimal balance,
            String balanceSource,
            LocalDate balanceAsOf,
            int estimatedMonths,
            boolean balanceStale,
            BigDecimal anchorBalance,
            LocalDate anchorDate,
            BigDecimal apr,
            String aprSource,
            boolean aprDerivable,
            BigDecimal minimumPayment,
            BigDecimal originalBalance,
            BigDecimal paidOffSoFar,
            BigDecimal progressPercent,
            BigDecimal payment,
            String paymentSource,
            Integer monthsLeft,
            String payoffMonth,
            String horizonSource,
            BigDecimal totalInterestLeft,
            String projectionReason,
            Integer rung,
            BigDecimal planMinimum,
            BigDecimal planExtra,
            UUID accountId,
            boolean balanceFromAccount,
            UUID billId,
            String payUrl,
            String payAtUrl,
            String payAtHost,
            Integer customOrder,
            boolean archived,
            Instant paidOffAt,
            long paymentCount,
            long version,
            BigDecimal escrowPerPayment,
            BigDecimal insurancePerPayment,
            BigDecimal feesPerPayment,
            BigDecimal extraPerMonth,
            boolean billSplitConfirmed,
            BillPaymentResponse billPayment,
            Integer originalTermMonths,
            OriginationCheckResponse originationCheck,
            boolean noRollOver,
            String planPayoffMonth,
            RollOverResponse rollOver,
            String nextTermsChange,
            BigDecimal creditLimit,
            boolean creditLimitFromCard,
            CreditUsageResponse creditUsage,
            BankCheckResponse bankCheck,
            UUID replacesDebtId) {

        static DebtResponse of(DebtView debt) {
            return new DebtResponse(
                    debt.id(),
                    debt.name(),
                    debt.kind(),
                    debt.type(),
                    debt.servicer(),
                    debt.currency(),
                    plainAmount(debt.balance()),
                    debt.balanceSource(),
                    debt.balanceAsOf(),
                    debt.estimatedMonths(),
                    debt.balanceStale(),
                    plainAmount(debt.anchorBalance()),
                    debt.anchorDate(),
                    debt.apr(),
                    debt.aprSource().name(),
                    debt.aprDerivable(),
                    plainAmount(debt.minimumPayment()),
                    plainAmount(debt.originalBalance()),
                    plainAmount(debt.paidOffSoFar()),
                    debt.progressPercent(),
                    plainAmount(debt.payment()),
                    debt.paymentSource().name(),
                    debt.monthsLeft(),
                    month(debt.payoffMonth()),
                    debt.horizonSource().name(),
                    plainAmount(debt.totalInterestLeft()),
                    debt.projectionReason(),
                    debt.rung(),
                    plainAmount(debt.planMinimum()),
                    plainAmount(debt.planExtra()),
                    debt.accountId(),
                    debt.balanceFromAccount(),
                    debt.billId(),
                    debt.payUrl(),
                    debt.payAtUrl(),
                    PayUrls.host(debt.payAtUrl()),
                    debt.customOrder(),
                    debt.archived(),
                    debt.paidOffAt(),
                    debt.paymentCount(),
                    debt.version(),
                    plainAmount(debt.escrowPerPayment()),
                    plainAmount(debt.insurancePerPayment()),
                    plainAmount(debt.feesPerPayment()),
                    plainAmount(debt.extraPerMonth()),
                    debt.billSplitConfirmed(),
                    BillPaymentResponse.of(debt.billPayment()),
                    debt.originalTermMonths(),
                    OriginationCheckResponse.of(debt.originationCheck()),
                    debt.noRollOver(),
                    month(debt.planPayoffMonth()),
                    RollOverResponse.of(debt.rollOver()),
                    month(debt.nextTermsChange()),
                    plainAmount(debt.creditLimit()),
                    debt.creditLimitFromCard(),
                    CreditUsageResponse.of(debt.creditUsage()),
                    BankCheckResponse.of(debt.bankCheck()),
                    debt.replacesDebtId());
        }

        /** Redacted: a generated one is the name, the servicer, the balance and the rate. */
        @Override
        public String toString() {
            return "DebtResponse[id=" + id + "]";
        }
    }

    /**
     * When Nightjar Budget last reached the bank behind a loan it keeps, apart from the bank's own
     * date for the figure, which is {@code balanceAsOf} (#174). The same shape as an investment's.
     *
     * @param checkedAt the connection's last successful sync; null before the first
     */
    public record BankCheckResponse(Instant checkedAt, boolean failing) {

        static BankCheckResponse of(BankCheck check) {
            return check == null ? null : new BankCheckResponse(check.checkedAt(), check.failing());
        }
    }

    /**
     * One row of a debt's history of terms (ADR-0056): every dated field as it stands from {@code
     * effectiveMonth}. Months are {@code "2027-01"} strings; amounts and the rate are strings on
     * the wire like everywhere in this API.
     *
     * @param effectiveMonth null for the first row, which has always applied
     * @param apr null when the rate is solved
     */
    public record DebtTermsRowResponse(
            UUID id,
            String effectiveMonth,
            BigDecimal apr,
            BigDecimal minimumPayment,
            BigDecimal payment,
            Integer monthsLeft,
            String payoffMonth,
            Integer originalTermMonths,
            BigDecimal escrowPerPayment,
            BigDecimal insurancePerPayment,
            BigDecimal feesPerPayment,
            BigDecimal extraPerMonth,
            String currency) {

        static DebtTermsRowResponse of(com.budgetowl.debt.service.DebtTermsRowView row) {
            return new DebtTermsRowResponse(
                    row.id(),
                    month(row.effectiveMonth()),
                    row.apr(),
                    plainAmount(row.minimumPayment()),
                    plainAmount(row.payment()),
                    row.monthsLeft(),
                    month(row.payoffMonth()),
                    row.originalTermMonths(),
                    plainAmount(row.escrowPerPayment()),
                    plainAmount(row.insurancePerPayment()),
                    plainAmount(row.feesPerPayment()),
                    plainAmount(row.extraPerMonth()),
                    row.minimumPayment().currency().getCurrencyCode());
        }

        /** Redacted: a rate and a payment are somebody's debt. */
        @Override
        public String toString() {
            return "DebtTermsRowResponse[id=" + id + "]";
        }
    }

    /**
     * What one payment of the linked bill is made of (ADR-0047): null without a cadence the
     * projection follows.
     *
     * @param needsConfirming the bill is above the minimum per payment and the household has not
     *     said what the rest is; {@code unexplained} is that difference, and until it is answered
     *     {@code towardTheLoan} is the minimum per payment
     */
    public record BillPaymentResponse(
            String schedule,
            int paymentsPerYear,
            BigDecimal billAmount,
            BigDecimal minimumPerPayment,
            BigDecimal escrow,
            BigDecimal insurance,
            BigDecimal fees,
            BigDecimal towardTheLoan,
            BigDecimal extraPerPayment,
            boolean partsExceedBill,
            boolean needsConfirming,
            BigDecimal unexplained) {

        static BillPaymentResponse of(com.budgetowl.debt.service.OwnPayments.BillSplit split) {
            // A yearly or every-few-months bill has a cadence the projection follows (#210), but
            // no split a client can show: a phone a release behind has no words for its schedule.
            // Left out, as it was before such a bill had a cadence.
            if (split == null
                    || split.kind() == com.budgetowl.common.schedule.ScheduleKind.YEARLY
                    || split.kind() == com.budgetowl.common.schedule.ScheduleKind.EVERY_N_MONTHS) {
                return null;
            }
            return new BillPaymentResponse(
                    split.kind().name(),
                    split.paymentsPerYear(),
                    plainAmount(split.billAmount()),
                    plainAmount(split.minimumPerPayment()),
                    plainAmount(split.escrow()),
                    plainAmount(split.insurance()),
                    plainAmount(split.fees()),
                    plainAmount(split.towardTheLoan()),
                    plainAmount(split.extraPerPayment()),
                    split.partsExceedBill(),
                    split.needsConfirming(),
                    plainAmount(split.unexplained()));
        }

        /** Redacted: what a household pays toward its home, every month. */
        @Override
        public String toString() {
            return "BillPaymentResponse[schedule=" + schedule + "]";
        }
    }

    /**
     * When the plan's money starts rolling onto a debt: from {@code fromMonth}, when {@code
     * afterName} clears, {@code amount} a month, of which {@code ownPayment} is its own and {@code
     * rolledIn} is freed money and the extra. Null for the first rung that takes roll-over, for a
     * debt that takes none, and where nothing reaches it.
     */
    public record RollOverResponse(
            String fromMonth,
            UUID afterDebtId,
            String afterName,
            BigDecimal amount,
            BigDecimal ownPayment,
            BigDecimal rolledIn) {

        static RollOverResponse of(com.budgetowl.debt.service.PayoffProjection.RollOver rollOver) {
            return rollOver == null
                    ? null
                    : new RollOverResponse(
                            month(rollOver.from()),
                            rollOver.afterDebtId(),
                            rollOver.afterName(),
                            plainAmount(rollOver.amount()),
                            plainAmount(rollOver.ownPayment()),
                            plainAmount(rollOver.rolledIn()));
        }

        /** Redacted: a name and three amounts. */
        @Override
        public String toString() {
            return "RollOverResponse[fromMonth=" + fromMonth + "]";
        }
    }

    /** From {@code fromMonth}, {@code amount} a month the plan no longer needs. */
    public record ReturnedResponse(String fromMonth, BigDecimal amount) {

        static ReturnedResponse of(com.budgetowl.debt.service.PayoffProjection.Returned returned) {
            return returned == null
                    ? null
                    : new ReturnedResponse(month(returned.from()), plainAmount(returned.amount()));
        }

        /** Redacted. */
        @Override
        public String toString() {
            return "ReturnedResponse[fromMonth=" + fromMonth + "]";
        }
    }

    /**
     * The minimum checked against the annuity formula for the original terms. Null without a term,
     * an original balance or a rate. It never replaces the minimum.
     */
    public record OriginationCheckResponse(
            BigDecimal originalBalance,
            BigDecimal apr,
            int termMonths,
            BigDecimal formulaPayment,
            BigDecimal minimumPayment,
            boolean agrees) {

        static OriginationCheckResponse of(com.budgetowl.debt.service.OriginationCheck check) {
            return check == null
                    ? null
                    : new OriginationCheckResponse(
                            plainAmount(check.originalBalance()),
                            check.apr(),
                            check.termMonths(),
                            plainAmount(check.formulaPayment()),
                            plainAmount(check.minimumPayment()),
                            check.agrees());
        }

        /** Redacted. */
        @Override
        public String toString() {
            return "OriginationCheckResponse[agrees=" + agrees + "]";
        }
    }

    /**
     * The debt list, with the figures Bills &amp; Income shares.
     *
     * <p><b>Not a page envelope</b>, and deliberately so: the plan ranks every debt and these
     * totals are sums over all of them, so a page would make the order and the figures either wrong
     * or a second request. The per-household cap is what makes that safe — see {@code
     * DebtService.MAXIMUM_PER_HOUSEHOLD}.
     */
    public record DebtsResponse(
            List<DebtResponse> debts,
            String strategy,
            String currency,
            BigDecimal owed,
            BigDecimal debtMinimums,
            int debtCount) {

        static DebtsResponse of(DebtsView view) {
            List<DebtResponse> debts = new ArrayList<>(view.debts().size());
            for (DebtView debt : view.debts()) {
                debts.add(DebtResponse.of(debt));
            }
            return new DebtsResponse(
                    List.copyOf(debts),
                    view.strategy(),
                    view.currency(),
                    plainAmount(view.owed()),
                    plainAmount(view.debtMinimums()),
                    view.debtCount());
        }

        /** Redacted — see {@link DebtResponse}. */
        @Override
        public String toString() {
            return "DebtsResponse[debts=" + debts.size() + "]";
        }
    }

    /** One debt and the two lines its chart draws. */
    public record DebtDetailResponse(
            DebtResponse debt,
            List<SeriesPointResponse> pace,
            List<SeriesPointResponse> atMinimum,
            int seriesMonthStride,
            boolean atMinimumIsTheSameLine,
            InterestSavedResponse interestSaved,
            BeforeAfterResponse beforeAfter,
            List<SeriesPointResponse> inYourPlan) {

        static DebtDetailResponse of(DebtDetailView view) {
            return new DebtDetailResponse(
                    DebtResponse.of(view.debt()),
                    seriesOf(view.pace()),
                    seriesOf(view.atMinimum()),
                    view.seriesMonthStride(),
                    view.atMinimumIsTheSameLine(),
                    InterestSavedResponse.of(view.interestSaved()),
                    BeforeAfterResponse.of(view.beforeAfter()),
                    seriesOf(view.inYourPlan()));
        }

        /** Redacted — see {@link DebtResponse}. */
        @Override
        public String toString() {
            return "DebtDetailResponse[id=" + debt.id() + "]";
        }
    }

    /** One point on a chart: what is still owed at the start of that month. */
    public record SeriesPointResponse(String month, BigDecimal balance) {

        @Override
        public String toString() {
            return "SeriesPointResponse[month=" + month + "]";
        }
    }

    /**
     * One payment, with the split as it was recorded and how the row got here.
     *
     * @param recordedTransaction true when this payment also wrote the spending {@code
     *     transactionId} names (#88); deleting the payment deletes it. Additive: absent for a
     *     client before it means false
     * @param fromCardPayment {@code {transferGroupId, fromAccountName}} when a card payment logged
     *     it (ADR-0058): it is changed only by undoing that payment, and {@code PATCH} and {@code
     *     DELETE} are {@code 409 debt-payment-from-card}. Null for every other payment
     */
    public record PaymentResponse(
            UUID id,
            UUID debtId,
            LocalDate paidDate,
            String currency,
            BigDecimal amount,
            BigDecimal interest,
            BigDecimal principal,
            BigDecimal balanceAfter,
            String provenance,
            UUID transactionId,
            UUID billOccurrenceId,
            UUID paidFromAccountId,
            String note,
            UUID plannedExtraId,
            BigDecimal plannedExtraPart,
            long version,
            DebtPaymentView.FromCard fromCardPayment,
            boolean recordedTransaction) {

        static PaymentResponse of(DebtPaymentView payment) {
            return new PaymentResponse(
                    payment.id(),
                    payment.debtId(),
                    payment.paidDate(),
                    payment.amount().currency().getCurrencyCode(),
                    plainAmount(payment.amount()),
                    plainAmount(payment.interest()),
                    plainAmount(payment.principal()),
                    plainAmount(payment.balanceAfter()),
                    payment.provenance(),
                    payment.transactionId(),
                    payment.billOccurrenceId(),
                    payment.paidFromAccountId(),
                    payment.note(),
                    payment.plannedExtraId(),
                    plainAmount(payment.plannedExtraPart()),
                    payment.version(),
                    payment.fromCardPayment(),
                    payment.recordedTransaction());
        }

        /** Redacted: a payment history is a behavioural record. */
        @Override
        public String toString() {
            return "PaymentResponse[id=" + id + ", paidDate=" + paidDate + "]";
        }
    }

    /**
     * What logging a payment would record, before it is recorded. Strings on the wire (ADR-0006).
     *
     * <p>The same split and closing balance the household gets once it commits, because both come
     * off the one row {@code DebtPaymentService} builds — see {@code PaymentPreview}.
     *
     * <p>{@code monthInterest} says why the interest is what it is — {@code CARRIED} (the first
     * payment in {@code interestMonth}, so it carries that month's interest), {@code
     * ALREADY_CARRIED} (another payment in that month does, so this one is all principal) or {@code
     * NONE} (nothing to charge). Interest is charged once per debt per month (ADR-0043); the
     * clients word a balance that rises after a payment from this, and compute nothing.
     */
    public record PaymentPreviewResponse(
            String currency,
            BigDecimal interest,
            BigDecimal principal,
            BigDecimal balanceBefore,
            BigDecimal balanceAfter,
            String monthInterest,
            String interestMonth,
            List<LocalDate> billDatesDue,
            PaidByItsBill paidByItsBill,
            LocalDate possibleDueDate,
            List<LocalDate> billDatesNear) {

        /**
         * @param billDatesDue the debt's bill dates still due in the payment's month (#176): one is
         *     answered by the payment when it records its row; with more than one, the client asks
         *     which and sends {@code billDueDate}. Empty for a debt with no bill
         * @param paidByItsBill what the debt's bill already recorded for the date this payment
         *     pays, or null (#176 review, M1): the client says so, and sends {@code
         *     confirmSecondPayment} only when the person says this is another payment
         * @param possibleDueDate the next bill date this payment may pay when it is near none
         *     (#176): the client asks "Is this the {date} payment?", and Yes sends it as {@code
         *     billDueDate}. Null otherwise, and from an older server
         * @param billDatesNear the bill dates still open near the payment when there are two or
         *     more (0.8.3, ADR-0086 decision 14), nearest first: the payment's bill date is decided
         *     as it is logged and never again, so the client asks "Which bill date is this for?"
         *     and sends the answer as {@code billDueDate}. Empty with one or none (that one is
         *     claimed by itself), and absent from an older server
         */
        static PaymentPreviewResponse of(
                PaymentPreview preview,
                List<LocalDate> billDatesDue,
                DebtPaymentService.LoggedOutsideBills paidByItsBill,
                LocalDate possibleDueDate,
                List<LocalDate> billDatesNear) {
            return new PaymentPreviewResponse(
                    preview.interest().currency().getCurrencyCode(),
                    plainAmount(preview.interest()),
                    plainAmount(preview.principal()),
                    plainAmount(preview.balanceBefore()),
                    plainAmount(preview.balanceAfter()),
                    preview.monthInterest().name(),
                    month(preview.interestMonth()),
                    List.copyOf(billDatesDue),
                    paidByItsBill == null
                            ? null
                            : new PaidByItsBill(
                                    plainAmount(paidByItsBill.amount()),
                                    paidByItsBill.date(),
                                    paidByItsBill.dueDate()),
                    possibleDueDate,
                    List.copyOf(billDatesNear));
        }

        /** Redacted: four amounts, two of them what this household owes. */
        @Override
        public String toString() {
            return "PaymentPreviewResponse[currency=" + currency + "]";
        }
    }

    /**
     * A payment the debt's bill already recorded for the bill date this payment would pay (#176
     * review, M1, keyed on that date by the phase-2 review's follow-up 1). Strings on the wire.
     *
     * @param dueDate the bill date it paid, which the clients name ("for the 1 January payment");
     *     absent from a server a release behind
     */
    public record PaidByItsBill(BigDecimal amount, LocalDate paidDate, LocalDate dueDate) {

        /** Redacted: an amount somebody paid. */
        @Override
        public String toString() {
            return "PaidByItsBill[paidDate=" + paidDate + "]";
        }
    }

    /**
     * One balance kept for a debt (#73): the one it was created with, a confirmed statement, or an
     * old statement. {@code removable} is true for an old statement only.
     */
    public record KeptBalanceResponse(
            UUID id, LocalDate date, BigDecimal balance, String source, boolean removable) {

        static KeptBalanceResponse of(DebtPastBalanceService.KeptBalance kept) {
            return new KeptBalanceResponse(
                    kept.id(), kept.date(), kept.balance(), kept.source(), kept.removable());
        }

        /** Redacted — the balance is what somebody owed. */
        @Override
        public String toString() {
            return "KeptBalanceResponse[id=" + id + ", date=" + date + "]";
        }
    }

    /** One page of a debt's kept balances, newest date first. */
    public record KeptBalancePageResponse(
            List<KeptBalanceResponse> content,
            int page,
            int size,
            long totalElements,
            int totalPages) {

        static KeptBalancePageResponse of(DebtPastBalanceService.Page page) {
            return new KeptBalancePageResponse(
                    page.content().stream().map(KeptBalanceResponse::of).toList(),
                    page.page(),
                    page.size(),
                    page.totalElements(),
                    page.totalPages());
        }

        /** Redacted — see {@link KeptBalanceResponse}. */
        @Override
        public String toString() {
            return "KeptBalancePageResponse[content=" + content.size() + "]";
        }
    }

    /** One page of a debt's history — the envelope every collection returns. */
    public record PaymentPageResponse(
            List<PaymentResponse> content, int page, int size, long totalElements, int totalPages) {

        static PaymentPageResponse of(DebtPaymentView.Page page) {
            List<PaymentResponse> content = new ArrayList<>(page.content().size());
            for (DebtPaymentView payment : page.content()) {
                content.add(PaymentResponse.of(payment));
            }
            return new PaymentPageResponse(
                    List.copyOf(content),
                    page.page(),
                    page.size(),
                    page.totalElements(),
                    page.totalPages());
        }

        /** Redacted — see {@link PaymentResponse}. */
        @Override
        public String toString() {
            return "PaymentPageResponse[content=" + content.size() + "]";
        }
    }

    /**
     * The plan: the selection, the order, both projections and the comparison.
     *
     * @param monthlyAmount the plan's total, {@code minimums + freedAmount + extraAmount}, worked
     *     out on read
     * @param extraAmount what the household puts on top of its minimums each month
     * @param freedAmount the minimums of the debts the plan has paid off, kept in it (ADR-0046)
     * @param freedFrom the debts {@code freedAmount} came from
     */
    public record PlanResponse(
            String strategy,
            String currency,
            BigDecimal monthlyAmount,
            BigDecimal extraAmount,
            BigDecimal minimums,
            BigDecimal freedAmount,
            List<FreedMinimumResponse> freedFrom,
            int debtCount,
            boolean mixedCurrency,
            List<CurrencyGroupResponse> currencies,
            long version,
            List<TypeGroupResponse> groups,
            List<PlannedExtraResponses.PlannedExtraResponse> plannedExtras) {

        static PlanResponse of(PlanView plan) {
            List<TypeGroupResponse> types = new ArrayList<>(plan.typeGroups().size());
            for (PlanView.TypeGroup group : plan.typeGroups()) {
                types.add(TypeGroupResponse.of(group));
            }
            List<CurrencyGroupResponse> groups = new ArrayList<>(plan.groups().size());
            for (PlanView.CurrencyGroup group : plan.groups()) {
                groups.add(CurrencyGroupResponse.of(group));
            }
            List<FreedMinimumResponse> freedFrom = new ArrayList<>(plan.freedFrom().size());
            for (PlanView.FreedMinimum freed : plan.freedFrom()) {
                freedFrom.add(
                        new FreedMinimumResponse(
                                freed.debtId(), freed.name(), plainAmount(freed.minimum())));
            }
            return new PlanResponse(
                    plan.strategy(),
                    plan.monthlyAmount().currency().getCurrencyCode(),
                    plainAmount(plan.monthlyAmount()),
                    plainAmount(plan.extraAmount()),
                    plainAmount(plan.minimums()),
                    plainAmount(plan.freedAmount()),
                    List.copyOf(freedFrom),
                    plan.debtCount(),
                    plan.isMixedCurrency(),
                    List.copyOf(groups),
                    plan.version(),
                    List.copyOf(types),
                    plan.plannedExtras().stream()
                            .map(PlannedExtraResponses.PlannedExtraResponse::of)
                            .toList());
        }

        /** Redacted — the plan is a statement of disposable income. */
        @Override
        public String toString() {
            return "PlanResponse[strategy=" + strategy + ", debtCount=" + debtCount + "]";
        }
    }

    /**
     * One debt type the household has, in one currency, sorted soonest cleared first under the
     * plan's own debt-free month. A reading of the ladder; it changes no order or payment.
     *
     * @param debtFreeMonth when its last ranked debt clears; null when one never clears ({@code
     *     reason}) or the type has nothing left ({@code paidOffMonth})
     */
    public record TypeGroupResponse(
            String type,
            String currency,
            int debtCount,
            BigDecimal owed,
            String debtFreeMonth,
            String paidOffMonth,
            String reason,
            List<SeriesPointResponse> series,
            int seriesMonthStride,
            InterestSavedResponse interestSaved) {

        static TypeGroupResponse of(PlanView.TypeGroup group) {
            return new TypeGroupResponse(
                    group.type(),
                    group.currency(),
                    group.debtCount(),
                    plainAmount(group.owed()),
                    month(group.debtFreeMonth()),
                    month(group.paidOffMonth()),
                    group.reason(),
                    seriesOf(group.series()),
                    group.seriesMonthStride(),
                    InterestSavedResponse.of(group.interestSaved()));
        }

        /** Redacted: a type can say something about somebody's health. */
        @Override
        public String toString() {
            return "TypeGroupResponse[debtCount=" + debtCount + "]";
        }
    }

    /**
     * Interest saved against each debt at its own minimum: the two interest figures and the
     * difference, so a screen shows the subtraction without doing it, and the two payoff months. An
     * estimate on the monthly-interest rule.
     *
     * @param reason {@code baseline-never-clears}, {@code never-clears} or {@code rate-unknown}
     *     (the debt has no rate, so no saving can be worked out), and every figure null
     * @param excludedNoRate in a group's or the plan's total, how many debts with no rate it leaves
     *     out; 0 for one debt. Added with {@code rate-unknown}; an older client ignores it
     */
    public record InterestSavedResponse(
            BigDecimal baselineInterest,
            BigDecimal planInterest,
            BigDecimal saved,
            String baselinePayoffMonth,
            String planPayoffMonth,
            Integer monthsSooner,
            String reason,
            int excludedNoRate) {

        static InterestSavedResponse of(com.budgetowl.debt.service.InterestSaved saved) {
            if (saved == null) {
                return null;
            }
            return new InterestSavedResponse(
                    plainAmount(saved.baselineInterest()),
                    plainAmount(saved.planInterest()),
                    plainAmount(saved.saved()),
                    month(saved.baselinePayoffMonth()),
                    month(saved.planPayoffMonth()),
                    saved.monthsSooner(),
                    saved.reason(),
                    saved.excludedNoRate());
        }

        /** Redacted. */
        @Override
        public String toString() {
            return "InterestSavedResponse[monthsSooner=" + monthsSooner + "]";
        }
    }

    /** Before and after: each debt at its own minimum against the plan. */
    public record BeforeAfterResponse(
            List<SeriesPointResponse> baselineBalance,
            List<SeriesPointResponse> planBalance,
            List<SeriesPointResponse> baselineInterest,
            List<SeriesPointResponse> planInterest,
            int seriesMonthStride) {

        static BeforeAfterResponse of(PlanView.BeforeAfter lines) {
            if (lines == null) {
                return null;
            }
            return new BeforeAfterResponse(
                    seriesOf(lines.baselineBalance()),
                    seriesOf(lines.planBalance()),
                    seriesOf(lines.baselineInterest()),
                    seriesOf(lines.planInterest()),
                    lines.seriesMonthStride());
        }

        /** Redacted. */
        @Override
        public String toString() {
            return "BeforeAfterResponse[stride=" + seriesMonthStride + "]";
        }
    }

    /**
     * A debt's amortization schedule, by year. Strings on the wire (ADR-0006).
     *
     * @param source {@code PLAN} or {@code OWN}: whose rows these are
     */
    public record ScheduleResponse(
            String source,
            String currency,
            String payoffMonth,
            BigDecimal totalInterest,
            BigDecimal totalPaid,
            String reason,
            List<ScheduleYearResponse> years) {

        static ScheduleResponse of(com.budgetowl.debt.service.ScheduleView view) {
            List<ScheduleYearResponse> years = new ArrayList<>(view.years().size());
            for (com.budgetowl.debt.service.ScheduleView.Year year : view.years()) {
                List<ScheduleMonthResponse> months = new ArrayList<>(year.months().size());
                for (com.budgetowl.debt.service.ProjectionMonth row : year.months()) {
                    months.add(
                            new ScheduleMonthResponse(
                                    month(row.month()),
                                    plainAmount(row.balance()),
                                    plainAmount(row.amount()),
                                    plainAmount(row.interest()),
                                    plainAmount(row.principal()),
                                    plainAmount(row.balanceAfter()),
                                    row.plannedExtra().isPositive()
                                            ? plainAmount(row.plannedExtra())
                                            : null));
                }
                years.add(
                        new ScheduleYearResponse(
                                year.year(),
                                plainAmount(year.paid()),
                                plainAmount(year.interest()),
                                plainAmount(year.principal()),
                                plainAmount(year.closingBalance()),
                                List.copyOf(months)));
            }
            return new ScheduleResponse(
                    view.source(),
                    view.currency().getCurrencyCode(),
                    month(view.payoffMonth()),
                    plainAmount(view.totalInterest()),
                    plainAmount(view.totalPaid()),
                    view.reason(),
                    List.copyOf(years));
        }

        /** Redacted: a schedule is every balance this debt will have. */
        @Override
        public String toString() {
            return "ScheduleResponse[source=" + source + ", years=" + years.size() + "]";
        }
    }

    /** One calendar year of a schedule, with its totals. */
    public record ScheduleYearResponse(
            int year,
            BigDecimal paid,
            BigDecimal interest,
            BigDecimal principal,
            BigDecimal closingBalance,
            List<ScheduleMonthResponse> months) {

        @Override
        public String toString() {
            return "ScheduleYearResponse[year=" + year + "]";
        }
    }

    /**
     * One month of a schedule: owed at its start, paid, the split, and owed after.
     *
     * @param plannedExtra of {@code paid}, what a planned extra added (ADR-0057), or null in a
     *     month with none
     */
    public record ScheduleMonthResponse(
            String month,
            BigDecimal openingBalance,
            BigDecimal paid,
            BigDecimal interest,
            BigDecimal principal,
            BigDecimal closingBalance,
            BigDecimal plannedExtra) {

        @Override
        public String toString() {
            return "ScheduleMonthResponse[month=" + month + "]";
        }
    }

    /** A paid-off debt whose minimum the plan keeps. */
    public record FreedMinimumResponse(UUID debtId, String name, BigDecimal minimum) {

        /** Redacted — a name and an amount. */
        @Override
        public String toString() {
            return "FreedMinimumResponse[debtId=" + debtId + "]";
        }
    }

    /**
     * One currency's ladder.
     *
     * @param monthlyAmount what <b>this group's</b> projection assumed: its minimums, plus the
     *     plan's extra for the household's own currency. Reported so the assumption is visible
     *     rather than mysterious (ADR-0022)
     * @param belowMinimums always false, since minimums are always planned; kept for a client that
     *     reads it
     * @param minimumsOnly the selected order with no extra, for the chart's comparison line. Null
     *     where the group has no extra
     * @param monthsSavedByExtra and {@code interestSavedByExtra}: how much sooner, and how much
     *     cheaper, the extra makes the group debt-free than minimums alone. Null unless both clear
     */
    public record CurrencyGroupResponse(
            String currency,
            boolean planCurrency,
            BigDecimal monthlyAmount,
            BigDecimal minimums,
            BigDecimal surplus,
            BigDecimal owed,
            boolean belowMinimums,
            StrategyResponse selected,
            StrategyResponse avalanche,
            StrategyResponse snowball,
            StrategyResponse minimumsOnly,
            Integer monthsSavedByExtra,
            BigDecimal interestSavedByExtra,
            InterestSavedResponse interestSaved,
            BeforeAfterResponse beforeAfter) {

        static CurrencyGroupResponse of(PlanView.CurrencyGroup group) {
            return new CurrencyGroupResponse(
                    group.currency(),
                    group.planCurrency(),
                    plainAmount(group.monthlyAmount()),
                    plainAmount(group.minimums()),
                    plainAmount(group.surplus()),
                    plainAmount(group.owed()),
                    group.belowMinimums(),
                    StrategyResponse.of(group.selected()),
                    StrategyResponse.of(group.avalanche()),
                    StrategyResponse.of(group.snowball()),
                    group.minimumsOnly() == null ? null : StrategyResponse.of(group.minimumsOnly()),
                    group.monthsSavedByExtra(),
                    plainAmount(group.interestSavedByExtra()),
                    InterestSavedResponse.of(group.interestSaved()),
                    BeforeAfterResponse.of(group.beforeAfter()));
        }

        /** Redacted. */
        @Override
        public String toString() {
            return "CurrencyGroupResponse[currency=" + currency + "]";
        }
    }

    /**
     * One strategy's answer.
     *
     * @param rungs empty on the two comparison projections: the table is drawn once, for the
     *     selected strategy
     * @param seriesMonthStride how many months one point of {@code series} stands for. More than 1
     *     for a plan that runs long, because the line is thinned rather than truncated
     */
    public record StrategyResponse(
            String strategy,
            String debtFreeMonth,
            String firstWinMonth,
            BigDecimal totalInterest,
            String reason,
            List<RungResponse> rungs,
            List<SeriesPointResponse> series,
            int seriesMonthStride,
            ReturnedResponse returned) {

        static StrategyResponse of(PlanView.StrategyProjection projection) {
            List<RungResponse> rungs = new ArrayList<>(projection.rungs().size());
            for (PlanView.Rung rung : projection.rungs()) {
                rungs.add(RungResponse.of(rung));
            }
            return new StrategyResponse(
                    projection.strategy(),
                    month(projection.debtFreeMonth()),
                    month(projection.firstWinMonth()),
                    plainAmount(projection.totalInterest()),
                    projection.reason(),
                    List.copyOf(rungs),
                    seriesOf(projection.series()),
                    projection.seriesMonthStride(),
                    ReturnedResponse.of(projection.returned()));
        }

        /** Redacted. */
        @Override
        public String toString() {
            return "StrategyResponse[strategy=" + strategy + "]";
        }
    }

    /** One debt's place in the ladder, and what the plan allocates it in the first month. */
    public record RungResponse(
            int rung,
            UUID debtId,
            String name,
            String kind,
            String servicer,
            BigDecimal balance,
            BigDecimal apr,
            boolean aprDerivable,
            BigDecimal minimum,
            BigDecimal extra,
            BigDecimal monthlyAmount,
            String payoffMonth,
            BigDecimal totalInterest,
            String type,
            InterestSavedResponse interestSaved,
            boolean noRollOver,
            RollOverResponse rollOver) {

        static RungResponse of(PlanView.Rung rung) {
            return new RungResponse(
                    rung.rung(),
                    rung.debtId(),
                    rung.name(),
                    rung.kind(),
                    rung.servicer(),
                    plainAmount(rung.balance()),
                    rung.apr(),
                    rung.aprDerivable(),
                    plainAmount(rung.minimum()),
                    plainAmount(rung.extra()),
                    plainAmount(rung.monthlyAmount()),
                    month(rung.payoffMonth()),
                    plainAmount(rung.totalInterest()),
                    rung.type(),
                    InterestSavedResponse.of(rung.interestSaved()),
                    rung.noRollOver(),
                    RollOverResponse.of(rung.rollOver()));
        }

        /** Redacted — a rung is a name, a balance and a rate in one line. */
        @Override
        public String toString() {
            return "RungResponse[rung=" + rung + ", debtId=" + debtId + "]";
        }
    }

    /** A solved term set, with the one field that was derived named. */
    public record SolvedTermsResponse(
            String currency,
            BigDecimal balance,
            BigDecimal apr,
            BigDecimal payment,
            Integer monthsLeft,
            String payoffMonth,
            BigDecimal totalInterest,
            String solvedField,
            String reason,
            List<SeriesPointResponse> series,
            int seriesMonthStride,
            int bisectionSteps) {

        static SolvedTermsResponse of(SolvedTermsView solved) {
            return new SolvedTermsResponse(
                    solved.balance().currency().getCurrencyCode(),
                    plainAmount(solved.balance()),
                    solved.apr(),
                    plainAmount(solved.payment()),
                    solved.monthsLeft(),
                    month(solved.payoffMonth()),
                    plainAmount(solved.totalInterest()),
                    solved.solvedField(),
                    solved.reason(),
                    seriesOf(solved.series()),
                    solved.seriesMonthStride(),
                    solved.bisectionSteps());
        }

        /** Redacted. */
        @Override
        public String toString() {
            return "SolvedTermsResponse[solvedField=" + solvedField + "]";
        }
    }

    // ------------------------------------------------------------------------------- internals

    private static List<SeriesPointResponse> seriesOf(List<PlanView.SeriesPoint> points) {
        List<SeriesPointResponse> series = new ArrayList<>(points.size());
        for (PlanView.SeriesPoint point : points) {
            series.add(
                    new SeriesPointResponse(
                            point.month().toString(), plainAmount(point.balance())));
        }
        return List.copyOf(series);
    }

    /** A null amount stays null: an absent figure is not a zero (see {@code never-clears}). */
    private static BigDecimal plainAmount(Money money) {
        return money == null ? null : money.amount();
    }

    private static String month(YearMonth month) {
        return month == null ? null : month.toString();
    }
}
