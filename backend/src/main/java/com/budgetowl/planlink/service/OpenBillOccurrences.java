package com.budgetowl.planlink.service;

import com.budgetowl.bill.domain.BillTerms;
import com.budgetowl.bill.domain.OccurrenceStatus;
import com.budgetowl.bill.service.BillService;
import com.budgetowl.bill.service.BillTermsHistoryService;
import com.budgetowl.bill.service.BillTermsTimeline;
import com.budgetowl.bill.service.BillView;
import com.budgetowl.bill.service.BillsForPeriod;
import com.budgetowl.bill.service.OccurrenceView;
import com.budgetowl.common.Money;
import com.budgetowl.common.schedule.ScheduleKind;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * The bill occurrences still unpaid around a date, read through the same {@link BillService#list}
 * that Bills &amp; Income and the weekly check-in read, so what is offered cannot disagree with
 * what those pages show. No transaction of its own: it joins the caller's.
 */
@Component
public class OpenBillOccurrences {

    /**
     * One unpaid occurrence.
     *
     * @param tolerance the terms in force on the due date, null for a bill with a fixed amount
     * @param gapDays how far the due date is from the date asked about, never negative
     * @param paidWithoutTransaction already {@code PAID} with nothing recording it (#115); {@code
     *     expected} is then what it was paid at
     */
    public record Open(
            UUID billId,
            String billName,
            LocalDate dueDate,
            Money expected,
            BigDecimal tolerance,
            boolean overdue,
            long gapDays,
            UUID debtId,
            String debtName,
            boolean paidWithoutTransaction) {}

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
     * <p>An unpaid occurrence is {@code DUE} with no transaction. One that is {@code PAID} with
     * none (#115: marked paid before anything recorded it; a card payment's match is not that) is
     * offered too, because a transaction may fill it in. An {@code IRREGULAR} bill projects
     * nothing, so it offers one occurrence on {@code date} itself, which attaching brings into
     * being (docs/features/bills-and-income.md), unless something is already recorded there.
     */
    public List<Open> around(UUID actorId, UUID householdId, LocalDate date, int sides) {
        return around(actorId, householdId, date, sides, new HashMap<>());
    }

    /**
     * {@link #around(UUID, UUID, LocalDate, int)}, reading each month's bills at most once across
     * the calls that share {@code months}: one request asking about many dates (#163).
     */
    public List<Open> around(
            UUID actorId,
            UUID householdId,
            LocalDate date,
            int sides,
            Map<YearMonth, BillsForPeriod> months) {
        YearMonth month = YearMonth.from(date);
        List<Pending> found = new ArrayList<>();
        Set<UUID> billIds = new HashSet<>();
        for (int offset = -sides; offset <= sides; offset++) {
            YearMonth each = month.plusMonths(offset);
            for (BillView bill :
                    months.computeIfAbsent(each, m -> bills.list(actorId, m, false)).bills()) {
                if (!bill.active()) {
                    continue;
                }
                boolean irregular = bill.recurrence().kind() == ScheduleKind.IRREGULAR;
                if (irregular && offset == 0 && irregularIsFreeOn(bill, date)) {
                    found.add(new Pending(bill, date, null, false, false));
                    billIds.add(bill.id());
                }
                for (OccurrenceView occurrence : bill.occurrences()) {
                    // An irregular bill projects nothing, so only what was recorded is listed.
                    boolean unpaid =
                            occurrence.status() == OccurrenceStatus.DUE
                                    && occurrence.transactionId() == null;
                    boolean fillable = occurrence.paidWithoutTransaction();
                    if (irregular && !fillable) {
                        continue;
                    }
                    if ((unpaid || fillable)
                            && !occurrence.beforeStart()
                            && !occurrence.afterEnd()) {
                        found.add(
                                new Pending(
                                        bill,
                                        occurrence.dueDate(),
                                        fillable && occurrence.actualAmount() != null
                                                ? occurrence.actualAmount()
                                                : occurrence.expectedAmount(),
                                        occurrence.overdue(),
                                        fillable));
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
                            each.bill().debt() == null ? null : each.bill().debt().name(),
                            each.paidWithoutTransaction()));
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
        if (bill.endDate() != null && date.isAfter(bill.endDate())) {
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

    private record Pending(
            BillView bill,
            LocalDate dueDate,
            Money expected,
            boolean overdue,
            boolean paidWithoutTransaction) {}
}
