package com.budgetowl.planlink.service;

import com.budgetowl.bill.domain.BillTerms;
import com.budgetowl.bill.domain.OccurrenceStatus;
import com.budgetowl.bill.service.BillService;
import com.budgetowl.bill.service.BillTermsHistoryService;
import com.budgetowl.bill.service.BillTermsTimeline;
import com.budgetowl.bill.service.BillView;
import com.budgetowl.bill.service.OccurrenceView;
import com.budgetowl.common.Money;
import com.budgetowl.common.schedule.ScheduleKind;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * The bill occurrences still unpaid around a date, read through the same {@link BillService#list}
 * that Bills &amp; Income and the weekly check-in read, so what is offered cannot disagree with
 * what those pages show. No transaction of its own: it joins the caller's.
 */
@Component
class OpenBillOccurrences {

    /**
     * One unpaid occurrence.
     *
     * @param tolerance the terms in force on the due date, null for a bill with a fixed amount
     * @param gapDays how far the due date is from the date asked about, never negative
     */
    record Open(
            UUID billId,
            String billName,
            LocalDate dueDate,
            Money expected,
            BigDecimal tolerance,
            boolean overdue,
            long gapDays,
            UUID debtId,
            String debtName) {}

    private final BillService bills;
    private final BillTermsHistoryService termHistory;

    OpenBillOccurrences(BillService bills, BillTermsHistoryService termHistory) {
        this.bills = bills;
        this.termHistory = termHistory;
    }

    /**
     * Unpaid occurrences of active bills in the month of {@code date} and {@code sides} months
     * either way, nearest the date first (ties: the earlier due date, then the bill's name).
     *
     * <p>An unpaid occurrence is {@code DUE} with no transaction. An {@code IRREGULAR} bill
     * projects nothing, so it offers one occurrence on {@code date} itself, which attaching brings
     * into being (docs/features/bills-and-income.md), unless something is already recorded there.
     */
    List<Open> around(UUID actorId, UUID householdId, LocalDate date, int sides) {
        YearMonth month = YearMonth.from(date);
        List<Pending> found = new ArrayList<>();
        Set<UUID> billIds = new HashSet<>();
        for (int offset = -sides; offset <= sides; offset++) {
            YearMonth each = month.plusMonths(offset);
            for (BillView bill : bills.list(actorId, each, false).bills()) {
                if (!bill.active()) {
                    continue;
                }
                if (bill.recurrence().kind() == ScheduleKind.IRREGULAR) {
                    if (offset == 0 && irregularIsFreeOn(bill, date)) {
                        found.add(new Pending(bill, date, null, false));
                        billIds.add(bill.id());
                    }
                    continue;
                }
                for (OccurrenceView occurrence : bill.occurrences()) {
                    if (occurrence.status() == OccurrenceStatus.DUE
                            && occurrence.transactionId() == null
                            && !occurrence.beforeStart()) {
                        found.add(
                                new Pending(
                                        bill,
                                        occurrence.dueDate(),
                                        occurrence.expectedAmount(),
                                        occurrence.overdue()));
                        billIds.add(bill.id());
                    }
                }
            }
        }
        if (found.isEmpty()) {
            return List.of();
        }
        BillTermsTimeline terms = termHistory.timeline(householdId, billIds);
        List<Open> open = new ArrayList<>(found.size());
        for (Pending each : found) {
            BillTerms inForce = terms.inForce(each.bill().id(), each.dueDate());
            Money expected =
                    each.expected() != null
                            ? each.expected()
                            : Money.of(
                                    inForce.expectedAmount(),
                                    each.bill().expectedAmount().currency());
            open.add(
                    new Open(
                            each.bill().id(),
                            each.bill().name(),
                            each.dueDate(),
                            expected,
                            inForce.amountVaries() ? inForce.tolerance().orElse(null) : null,
                            each.overdue(),
                            Math.abs(ChronoUnit.DAYS.between(each.dueDate(), date)),
                            each.bill().debt() == null ? null : each.bill().debt().debtId(),
                            each.bill().debt() == null ? null : each.bill().debt().name()));
        }
        open.sort(
                Comparator.comparingLong(Open::gapDays)
                        .thenComparing(Open::dueDate)
                        .thenComparing(open1 -> open1.billName().toLowerCase())
                        .thenComparing(Open::billId));
        return List.copyOf(open);
    }

    private static boolean irregularIsFreeOn(BillView bill, LocalDate date) {
        if (bill.startDate() != null && date.isBefore(bill.startDate())) {
            return false;
        }
        for (OccurrenceView occurrence : bill.occurrences()) {
            if (occurrence.dueDate().equals(date)
                    && (occurrence.status() != OccurrenceStatus.DUE
                            || occurrence.transactionId() != null)) {
                return false;
            }
        }
        return true;
    }

    private record Pending(BillView bill, LocalDate dueDate, Money expected, boolean overdue) {}
}
