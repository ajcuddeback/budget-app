package com.budgetowl.bill.service;

import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.bill.domain.OccurrenceStatus;
import com.budgetowl.bill.domain.StatusSource;
import com.budgetowl.common.Money;
import com.budgetowl.common.MonthTerm;
import com.budgetowl.common.schedule.ScheduleKind;
import com.budgetowl.transaction.persistence.TransactionAccount;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Currency;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The compute half of the bills read: a month's bills from {@link BillInputs}, with no repository
 * and no clock (ADR-0061). {@code BillService} loads and calls this; the planner calls it on an
 * overlaid copy of the same inputs.
 */
public final class BillPlan {

    private BillPlan() {}

    /** One month's bills, each with the occurrences its schedule implies, plus the totals. */
    public static BillsForPeriod forPeriod(BillInputs inputs, boolean includeInactive) {
        List<BillRow> shown = new ArrayList<>();
        for (BillRow bill : inputs.bills()) {
            if (includeInactive || bill.active()) {
                shown.add(bill);
            }
        }
        List<BillView> views = byFirstDueDate(views(inputs, shown));
        if (inputs.period() != null) {
            // A one-time bill belongs to its own month: listed there, and nowhere else (#104).
            views.removeIf(
                    view ->
                            view.recurrence().kind() == ScheduleKind.ONE_TIME
                                    && view.occurrences().isEmpty()
                                    // Saving up for it, it counts its share every month.
                                    && view.saveUp() == null);
        }

        Currency currency = inputs.currency();
        Money total = Money.zero(currency);
        Money outstanding = Money.zero(currency);
        Money overdue = Money.zero(currency);
        for (BillView view : views) {
            if (view.saveUp() != null) {
                // A bill saving up counts its share, in place of its occurrences (ADR-0093). Still
                // to pay: what is left to set aside, and in the due month what the fund cannot
                // cover while the payment is due.
                SaveUpPlan.Figures share = view.saveUp().figures();
                total = total.plus(share.counts());
                Money owing = share.toSetAside();
                if (share.dueThisMonth() && !share.paidThisCycle()) {
                    owing = owing.plus(share.uncovered());
                    if (view.occurrences().stream().anyMatch(OccurrenceView::overdue)) {
                        overdue = overdue.plus(share.uncovered());
                    }
                }
                outstanding = outstanding.plus(owing);
                continue;
            }
            // A RETIRED bill contributes nothing to the month's figures even when the caller asked
            // to see it. It projects no occurrences, so in practice its only rows are the ones
            // recorded before it was retired — and a period where it was genuinely paid keeps
            // counting it, which is why this is a loop over occurrences and not over bills.
            for (OccurrenceView occurrence : view.occurrences()) {
                switch (occurrence.status()) {
                    case SKIPPED -> {
                        // It did not apply. Not an unpaid bill and not a gap.
                    }
                    case PAID -> total = total.plus(occurrence.actualAmount());
                    case DUE -> {
                        total = total.plus(occurrence.expectedAmount());
                        outstanding = outstanding.plus(occurrence.expectedAmount());
                        if (occurrence.overdue()) {
                            overdue = overdue.plus(occurrence.expectedAmount());
                        }
                    }
                }
            }
        }
        return new BillsForPeriod(views, total, outstanding, overdue, byAccount(views, currency));
    }

    /** The retired bills, by name: a month's bills line says they count nothing (ADR-0049). */
    public static List<MonthTerm.NotCounted> retired(List<BillRow> bills) {
        List<MonthTerm.NotCounted> found = new ArrayList<>();
        for (BillRow bill : bills) {
            if (!bill.active()) {
                found.add(
                        new MonthTerm.NotCounted(
                                bill.id(), bill.name(), MonthTerm.Reason.ARCHIVED));
            }
        }
        return found;
    }

    /** Every bill in {@code shown} as a view, in the order given. */
    public static List<BillView> views(BillInputs inputs, List<BillRow> shown) {
        YearMonth period = inputs.period();
        Currency currency = inputs.currency();
        LocalDate today = inputs.today();
        BillTermRow.History terms = inputs.terms();
        List<BillView> views = new ArrayList<>(shown.size());
        for (BillRow bill : shown) {
            List<ProjectedOccurrence> merged =
                    period == null
                            ? List.of()
                            : occurrencesOf(
                                    bill,
                                    period,
                                    inputs.recorded().getOrDefault(bill.id(), List.of()));

            List<OccurrenceView> occurrenceViews = new ArrayList<>(merged.size());
            for (ProjectedOccurrence occurrence : merged) {
                occurrenceViews.add(
                        occurrenceView(
                                bill, occurrence, currency, today, inputs.paidFrom(), terms));
            }

            BillInputs.CategoryRef category =
                    bill.categoryId() == null ? null : inputs.categories().get(bill.categoryId());
            String parentName =
                    category == null || category.parentId() == null
                            ? null
                            : Optional.ofNullable(inputs.categories().get(category.parentId()))
                                    .map(BillInputs.CategoryRef::name)
                                    .orElse(null);
            BillTermRow now = terms.inForce(bill.id(), today);
            BillView.LinkedDebt linked = inputs.linkedDebts().get(bill.id());
            views.add(
                    new BillView(
                            bill.id(),
                            bill.name(),
                            category == null ? null : category.id(),
                            category == null ? null : category.name(),
                            parentName,
                            Money.of(now.expectedAmount(), currency),
                            bill.recurrence(),
                            now.amountVaries(),
                            now.tolerance(),
                            bill.active(),
                            bill.startDate(),
                            bill.endDate(),
                            bill.endedBy(today),
                            bill.paidFromAccountId() == null
                                    ? null
                                    : inputs.payingAccounts().get(bill.paidFromAccountId()),
                            linked,
                            bill.payUrl(),
                            // A linked bill and debt share an address when only one has it.
                            bill.payUrl() != null
                                    ? bill.payUrl()
                                    : linked == null ? null : linked.payUrl(),
                            List.copyOf(occurrenceViews),
                            bill.createdAt(),
                            bill.updatedAt(),
                            terms.nextChange(bill.id(), today).orElse(null),
                            bill.version(),
                            saveUp(inputs, bill)));
        }
        return views;
    }

    /**
     * The bill's fund and this month's share, when a fund counts in the period (or, for a write's
     * view with no period, this month). Null otherwise.
     */
    private static BillView.SaveUp saveUp(BillInputs inputs, BillRow bill) {
        SaveUpPlan.Fund fund = inputs.funds().get(bill.id());
        if (fund == null) {
            return null;
        }
        YearMonth month =
                inputs.period() == null ? YearMonth.from(inputs.today()) : inputs.period();
        if (!fund.activeIn(month)) {
            return null;
        }
        BillView.PaidFrom account = inputs.payingAccounts().get(fund.accountId());
        return new BillView.SaveUp(
                fund.fundId(),
                fund.accountId(),
                account == null ? null : account.accountName(),
                account != null && account.archived(),
                fund.savingUntil() == null,
                SaveUpPlan.figures(bill, inputs.terms(), inputs.currency(), fund, month));
    }

    /**
     * The period's occurrences. A row recorded before the start date or after the end date is kept
     * on its own date and never takes the slot of an occurrence the bill is actually due on.
     */
    public static List<ProjectedOccurrence> occurrencesOf(
            BillRow bill, YearMonth period, List<BillOccurrence> recorded) {
        List<BillOccurrence> kept = new ArrayList<>();
        List<BillOccurrence> rest = new ArrayList<>();
        for (BillOccurrence row : recorded) {
            boolean outside = bill.beforeStart(row.dueDate()) || bill.afterEnd(row.dueDate());
            (outside ? kept : rest).add(row);
        }
        List<ProjectedOccurrence> merged =
                new ArrayList<>(
                        OccurrenceProjection.merge(
                                // A retired bill projects nothing. Its recorded rows still
                                // appear, so a month it was genuinely paid in reads correctly.
                                bill.active() ? bill.datesIn(period) : List.of(), rest));
        if (kept.isEmpty()) {
            return merged;
        }
        for (BillOccurrence row : kept) {
            merged.add(new ProjectedOccurrence(row.dueDate(), row));
        }
        merged.sort(Comparator.comparing(ProjectedOccurrence::dueDate));
        return merged;
    }

    /**
     * The month's bills in the order they fall due: by each bill's first occurrence in the month. A
     * bill with none this month comes last. Ties keep the name order the query gave.
     */
    static List<BillView> byFirstDueDate(List<BillView> views) {
        List<BillView> sorted = new ArrayList<>(views);
        sorted.sort(
                Comparator.comparing(
                        (BillView view) ->
                                view.occurrences().stream()
                                        .map(OccurrenceView::dueDate)
                                        .min(Comparator.naturalOrder())
                                        .orElse(null),
                        Comparator.nullsLast(Comparator.naturalOrder())));
        return sorted;
    }

    private static List<BillsForPeriod.AccountBills> byAccount(
            List<BillView> views, Currency currency) {
        Map<UUID, List<BillView>> grouped = new LinkedHashMap<>();
        for (BillView view : views) {
            if (view.paidFrom() != null) {
                grouped.computeIfAbsent(view.paidFrom().accountId(), id -> new ArrayList<>())
                        .add(view);
            }
        }
        List<BillsForPeriod.AccountBills> found = new ArrayList<>(grouped.size());
        for (List<BillView> paid : grouped.values()) {
            Money sum = Money.zero(currency);
            List<UUID> ids = new ArrayList<>(paid.size());
            for (BillView view : paid) {
                // A retired bill projects nothing, so only what was recorded counts, as in total.
                sum = sum.plus(BillsForPeriod.monthAmount(view));
                ids.add(view.id());
            }
            BillView.PaidFrom account = paid.getFirst().paidFrom();
            found.add(
                    new BillsForPeriod.AccountBills(
                            account.accountId(),
                            account.accountName(),
                            account.archived(),
                            List.copyOf(ids),
                            sum));
        }
        found.sort(Comparator.comparing(BillsForPeriod.AccountBills::accountName));
        return List.copyOf(found);
    }

    /**
     * One occurrence, recorded or merely projected.
     *
     * <p>A projected occurrence takes its expected amount from the terms in force on its due date;
     * a recorded one keeps the figure it was recorded against. That is the whole point of copying
     * it in.
     */
    public static OccurrenceView occurrenceView(
            BillRow bill,
            ProjectedOccurrence occurrence,
            Currency currency,
            LocalDate today,
            Map<UUID, TransactionAccount> paidFrom,
            BillTermRow.History terms) {
        BillOccurrence row = occurrence.recorded();
        if (row == null) {
            // The row in force on the day it falls due, not today's (ADR-0056).
            Money expected =
                    Money.of(
                            terms.inForce(bill.id(), occurrence.dueDate()).expectedAmount(),
                            currency);
            return new OccurrenceView(
                    bill.id(),
                    occurrence.dueDate(),
                    expected,
                    OccurrenceStatus.DUE,
                    null,
                    null,
                    null,
                    null,
                    null,
                    false,
                    StatusSource.MANUAL,
                    false,
                    occurrence.dueDate().isBefore(today),
                    false,
                    false,
                    false,
                    null,
                    null);
        }
        Money expected = Money.of(row.expectedAmount(), currency);
        Money actual = row.actualAmount().map(figure -> Money.of(figure, currency)).orElse(null);
        TransactionAccount account = row.transactionId().map(paidFrom::get).orElse(null);
        return new OccurrenceView(
                bill.id(),
                row.dueDate(),
                expected,
                row.status(),
                actual,
                row.paidDate().orElse(null),
                row.transactionId().orElse(null),
                account == null ? null : account.accountId(),
                account == null ? null : account.accountName(),
                row.recordedTransaction(),
                row.statusSource(),
                true,
                row.isOverdue(today),
                surprising(terms.inForce(bill.id(), row.dueDate()), expected, actual),
                bill.beforeStart(row.dueDate()),
                bill.afterEnd(row.dueDate()),
                row.version(),
                row.cardPaymentTransferGroupId()
                        .map(
                                group ->
                                        new OccurrenceView.PaidByCardPayment(
                                                group, row.paidDate().orElse(null)))
                        .orElse(null),
                row.fundCovered().map(figure -> Money.of(figure, currency)).orElse(null),
                row.fundMoveTransactionId().orElse(null),
                // Recorded (deleted with the payment) or the bank's (only unlinked); none: absent.
                row.fundMoveTransactionId().isPresent() ? row.fundMoveRecorded() : null,
                null);
    }

    /**
     * Whether what was paid is further from what was budgeted than the bill says is unremarkable.
     *
     * <p>A bill with a fixed amount has no tolerance, and any difference at all is worth showing. A
     * bill that varies says how much variation is normal, so that a £134 payment on a £120 phone
     * bill is not flagged and a £300 one is.
     */
    private static boolean surprising(BillTermRow terms, Money expected, Money actual) {
        if (actual == null) {
            return false;
        }
        BigDecimal difference = actual.minus(expected).abs().amount();
        BigDecimal allowed = terms.tolerance() == null ? BigDecimal.ZERO : terms.tolerance();
        return difference.compareTo(allowed) > 0;
    }
}
