package com.budgetowl.advice.service;

import com.budgetowl.advice.domain.CashRunway;
import com.budgetowl.advice.domain.CashRunway.Kind;
import com.budgetowl.advice.domain.CashRunway.Movement;
import com.budgetowl.bill.domain.OccurrenceStatus;
import com.budgetowl.bill.service.BillService;
import com.budgetowl.bill.service.BillView;
import com.budgetowl.bill.service.BillsForPeriod;
import com.budgetowl.bill.service.OccurrenceView;
import com.budgetowl.income.service.IncomeForPeriod;
import com.budgetowl.income.service.IncomeService;
import com.budgetowl.income.service.IncomeView;
import com.budgetowl.income.service.PaycheckView;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * The bills and pay expected in a checking account between today and a date, for {@link CashRunway}
 * (docs/features/money-flow.md, "Tips", "What counts before a due date").
 *
 * <ul>
 *   <li><b>A bill</b> counts when it is still due (not paid, not skipped), falls on or before the
 *       date, and is paid from this account or from no account named. One that is overdue this
 *       month counts today. A bill paid from another account or charged to a card does not, and
 *       neither does a bill that pays the card being paid: paying the card in full pays it.
 *   <li><b>Pay</b> counts when it is not yet received, falls between today and the date, and lands
 *       in this account, at its plan figure (the low end for hourly pay, ADR-0044). Pay with no
 *       account named counts only when the household has one checking account.
 * </ul>
 */
@Service
public class CheckingForecasts {

    private final BillService bills;
    private final IncomeService incomes;

    public CheckingForecasts(BillService bills, IncomeService incomes) {
        this.bills = bills;
        this.incomes = incomes;
    }

    /** A forecast for one read: each month's bills and pay are loaded once, when first needed. */
    Forecast start(UUID actorId, LocalDate today, boolean singleChecking) {
        return new Forecast(actorId, today, singleChecking);
    }

    /** One read's bills and pay, by month. */
    final class Forecast {

        private final UUID actorId;
        private final LocalDate today;
        private final boolean singleChecking;
        private final Map<YearMonth, BillsForPeriod> billsByMonth = new HashMap<>();
        private final Map<YearMonth, IncomeForPeriod> incomeByMonth = new HashMap<>();

        private Forecast(UUID actorId, LocalDate today, boolean singleChecking) {
            this.actorId = actorId;
            this.today = today;
            this.singleChecking = singleChecking;
        }

        /**
         * @param accountId the checking account
         * @param cardDebts the debts the card being paid is held as: their bills are not counted
         * @param until the card's due date, today or later
         */
        List<Movement> movements(UUID accountId, Set<UUID> cardDebts, LocalDate until) {
            List<Movement> movements = new ArrayList<>();
            YearMonth first = YearMonth.from(today);
            for (YearMonth month = first;
                    !month.isAfter(YearMonth.from(until));
                    month = month.plusMonths(1)) {
                YearMonth asked = month;
                for (BillView bill :
                        billsByMonth
                                .computeIfAbsent(asked, m -> bills.list(actorId, m, false))
                                .bills()) {
                    if (!paysFrom(bill, accountId) || paysTheCard(bill, cardDebts)) {
                        continue;
                    }
                    for (OccurrenceView occurrence : bill.occurrences()) {
                        LocalDate due = occurrence.dueDate();
                        boolean overdueThisMonth =
                                due.isBefore(today) && YearMonth.from(due).equals(first);
                        if (occurrence.status() == OccurrenceStatus.DUE
                                && !due.isAfter(until)
                                && (overdueThisMonth || !due.isBefore(today))) {
                            movements.add(
                                    new Movement(
                                            overdueThisMonth ? today : due,
                                            Kind.BILL,
                                            occurrence.expectedAmount().amount()));
                        }
                    }
                }
                for (IncomeView source :
                        incomeByMonth
                                .computeIfAbsent(asked, m -> incomes.list(actorId, m, false))
                                .sources()) {
                    if (!landsIn(source, accountId)) {
                        continue;
                    }
                    for (PaycheckView paycheck : source.paychecks()) {
                        LocalDate on = paycheck.payDate();
                        if (!paycheck.received()
                                && !on.isBefore(today)
                                && !on.isAfter(until)
                                && paycheck.plannedAmount().amount().signum() > 0) {
                            movements.add(
                                    new Movement(
                                            on, Kind.INCOME, paycheck.plannedAmount().amount()));
                        }
                    }
                }
            }
            return List.copyOf(movements);
        }

        private boolean paysFrom(BillView bill, UUID accountId) {
            return bill.paidFrom() == null || bill.paidFrom().accountId().equals(accountId);
        }

        private boolean paysTheCard(BillView bill, Set<UUID> cardDebts) {
            return bill.debt() != null && cardDebts.contains(bill.debt().debtId());
        }

        private boolean landsIn(IncomeView source, UUID accountId) {
            return source.accountId() == null
                    ? singleChecking
                    : source.accountId().equals(accountId);
        }

        @Override
        public String toString() {
            return "Forecast[today=" + today + "]";
        }
    }
}
