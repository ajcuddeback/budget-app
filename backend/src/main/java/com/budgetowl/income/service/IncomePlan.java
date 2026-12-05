package com.budgetowl.income.service;

import com.budgetowl.common.Money;
import com.budgetowl.common.schedule.Projection;
import com.budgetowl.common.schedule.ScheduleKind;
import com.budgetowl.income.domain.IncomeReceipt;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;

/**
 * The compute half of the income read, from {@link IncomeInputs} alone (ADR-0061). {@code
 * IncomeService} loads and calls this; the planner calls it on an overlaid copy.
 */
public final class IncomePlan {

    private IncomePlan() {}

    /**
     * One month's income sources, each with its paychecks, plus the total.
     *
     * <p>A retired source is listed whenever it has a paycheck in the month, asked for or not: its
     * paychecks count, and a total made of sources the list does not show would not add up.
     */
    public static IncomeForPeriod forPeriod(IncomeInputs inputs, boolean includeInactive) {
        List<IncomeView> views = new ArrayList<>();
        Money total = Money.zero(inputs.currency());
        for (IncomeView view : views(inputs, inputs.sources())) {
            // A one-time source belongs to its own month: listed there, and nowhere else (#104).
            boolean elsewhere =
                    inputs.period() != null
                            && view.recurrence().kind() == ScheduleKind.ONE_TIME
                            && view.paychecks().isEmpty();
            if (elsewhere) {
                continue;
            }
            if (view.active() || includeInactive || !view.paychecks().isEmpty()) {
                views.add(view);
            }
            total = total.plus(view.expectedForPeriod());
        }
        return new IncomeForPeriod(List.copyOf(views), total);
    }

    /** Every source in {@code shown} as a view, in the order given. */
    public static List<IncomeView> views(IncomeInputs inputs, List<IncomeSourceRow> shown) {
        YearMonth period = inputs.period();
        Currency currency = inputs.currency();
        List<IncomeView> views = new ArrayList<>(shown.size());
        for (IncomeSourceRow source : shown) {
            List<IncomeTermRow> sourceTerms = inputs.terms().getOrDefault(source.id(), List.of());
            List<PaycheckView> paychecks = new ArrayList<>();
            if (period != null) {
                for (Projection.Slot<IncomeReceipt> slot :
                        Projection.merge(
                                source.payDatesIn(period),
                                inputs.receipts().getOrDefault(source.id(), List.of()),
                                IncomeReceipt::payDate)) {
                    // A receipt paired with a moved pay date is reported at its own date: that is
                    // the date the API addresses it at.
                    LocalDate date =
                            slot.recorded() == null ? slot.date() : slot.recorded().payDate();
                    Money planned =
                            IncomeTermRow.inEffectOn(sourceTerms, date)
                                    .paycheck(source.recurrence(), currency);
                    paychecks.add(paycheck(source, date, planned, slot.recorded(), currency));
                }
            }
            Money expected = Money.zero(currency);
            List<LocalDate> dates = new ArrayList<>(paychecks.size());
            for (PaycheckView paycheck : paychecks) {
                expected = expected.plus(paycheck.counted());
                dates.add(paycheck.payDate());
            }

            IncomeTermRow shownTerms =
                    period == null
                            ? IncomeTermRow.latest(sourceTerms)
                            : IncomeTermRow.inEffectOn(sourceTerms, period.atEndOfMonth());
            views.add(
                    new IncomeView(
                            source.id(),
                            source.name(),
                            shownTerms.paycheck(source.recurrence(), currency),
                            shownTerms.maxPaycheck(source.recurrence(), currency).orElse(null),
                            shownTerms.payKind(),
                            shownTerms.hourlyRate() == null
                                    ? null
                                    : Money.of(shownTerms.hourlyRate(), currency),
                            shownTerms.minHours(),
                            shownTerms.maxHours(),
                            source.recurrence(),
                            source.accountId(),
                            source.accountId() == null
                                    ? null
                                    : inputs.accountNames().get(source.accountId()),
                            source.sourceOfTruth(),
                            source.active(),
                            source.startDate(),
                            source.endDate(),
                            List.copyOf(dates),
                            List.copyOf(paychecks),
                            expected,
                            source.createdAt(),
                            source.updatedAt(),
                            source.version()));
        }
        return views;
    }

    static PaycheckView paycheck(
            IncomeSourceRow source,
            LocalDate payDate,
            Money planned,
            IncomeReceipt receipt,
            Currency currency) {
        return new PaycheckView(
                source.id(),
                payDate,
                planned,
                receipt == null ? null : Money.of(receipt.receivedAmount(), currency),
                receipt == null ? null : receipt.transactionId().orElse(null),
                receipt != null,
                receipt != null && receipt.recordedTransaction());
    }
}
