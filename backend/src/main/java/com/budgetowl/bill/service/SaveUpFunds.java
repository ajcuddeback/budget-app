package com.budgetowl.bill.service;

import com.budgetowl.bill.domain.Bill;
import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.bill.domain.OccurrenceStatus;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.common.Money;
import com.budgetowl.goal.service.BillFunds;
import com.budgetowl.goal.service.PlanStep;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * The load half of a saving-up bill's figures (ADR-0093): its fund, through {@link BillFunds}, and
 * the bill's occurrences since the fund began, as {@link SaveUpPlan} reads them. Also the one place
 * that stores what a fund covered of a payment (D7, N1): every way a bill date is paid saves
 * through {@code BillService}, which asks here before it saves.
 */
@Component
public class SaveUpFunds {

    /**
     * Resolved on use: {@code BillFunds} reaches {@code GoalService}, whose transfers reach card
     * payments, which reach {@code BillService}, which reads this. A constructor reference would
     * make that a cycle.
     */
    private final ObjectProvider<BillFunds> fundsProvider;

    private final BillOccurrenceRepository occurrences;
    private final BillTermsHistoryService termHistory;

    public SaveUpFunds(
            ObjectProvider<BillFunds> funds,
            BillOccurrenceRepository occurrences,
            BillTermsHistoryService termHistory) {
        this.fundsProvider = funds;
        this.occurrences = occurrences;
        this.termHistory = termHistory;
    }

    /** The fund counting in {@code month} for each of these bills that has one. */
    public Map<UUID, SaveUpPlan.Fund> activeIn(
            UUID householdId, Collection<UUID> billIds, YearMonth month, Currency currency) {
        List<BillFunds.Fund> found = new ArrayList<>();
        for (BillFunds.Fund fund : fundsProvider.getObject().activeIn(householdId, month)) {
            if (billIds.contains(fund.billId())) {
                found.add(fund);
            }
        }
        return plans(householdId, found, currency);
    }

    /** Every fund one bill has had, as plans, newest first. */
    public List<SaveUpPlan.Fund> forBill(UUID householdId, UUID billId, Currency currency) {
        List<BillFunds.Fund> found = fundsProvider.getObject().forBill(householdId, billId);
        Map<UUID, List<BillOccurrence>> recorded = recordedSince(householdId, found);
        List<SaveUpPlan.Fund> plans = new ArrayList<>(found.size());
        for (BillFunds.Fund fund : found) {
            plans.add(plan(fund, recorded.getOrDefault(fund.billId(), List.of()), currency));
        }
        return plans;
    }

    /** The bill's fund that counts in the month of {@code day}, if any. */
    public Optional<SaveUpPlan.Fund> forMonth(
            UUID householdId, UUID billId, LocalDate day, Currency currency) {
        YearMonth month = YearMonth.from(day);
        return forBill(householdId, billId, currency).stream()
                .filter(fund -> fund.activeIn(month))
                .findFirst();
    }

    /**
     * Stores what the bill's fund pays of a payment, when the bill was saving up in its due month
     * and nothing is stored yet (D7): {@code max(0, min(A, held + setAside))} at this moment. A
     * stored figure is kept, never more than what was paid. Not paid: nothing.
     */
    public void storeCovered(Bill bill, BillOccurrence occurrence, Currency currency) {
        if (occurrence.status() != OccurrenceStatus.PAID) {
            return;
        }
        if (occurrence.fundCovered().isPresent()) {
            occurrence.fundCovered(occurrence.fundCovered().get());
            return;
        }
        coveredIfPaid(
                        bill,
                        occurrence.dueDate(),
                        occurrence.actualAmount().orElse(BigDecimal.ZERO),
                        currency)
                .ifPresent(covered -> occurrence.fundCovered(covered.amount()));
    }

    /**
     * What the bill's fund would pay of {@code paid} for the date {@code dueDate} if it were paid
     * now: the figure {@link #storeCovered} stores, for a read that says what Mark paid would move
     * back. Empty when no fund counts in the due month.
     */
    public Optional<Money> coveredIfPaid(
            Bill bill, LocalDate dueDate, BigDecimal paid, Currency currency) {
        Optional<SaveUpPlan.Fund> fund = forMonth(bill.householdId(), bill.id(), dueDate, currency);
        if (fund.isEmpty()) {
            return Optional.empty();
        }
        BillRow row = BillRow.of(bill);
        BillTermRow.History terms =
                BillTermRow.History.of(
                        termHistory.timeline(bill.householdId()), List.of(bill.id()));
        // The plan reads every other occurrence; this one is the payment being covered.
        List<BillOccurrence> others = new ArrayList<>();
        for (BillOccurrence other : fund.get().recorded()) {
            if (!other.dueDate().equals(dueDate)) {
                others.add(other);
            }
        }
        SaveUpPlan.Fund withoutThis =
                new SaveUpPlan.Fund(
                        fund.get().fundId(),
                        fund.get().accountId(),
                        fund.get().startingAmount(),
                        fund.get().savingFrom(),
                        fund.get().savingUntil(),
                        fund.get().steps(),
                        fund.get().setAsides(),
                        others);
        Currency fundCurrency = fund.get().startingAmount().currency();
        return Optional.of(
                SaveUpPlan.coveredAtPayment(
                        row,
                        terms,
                        fundCurrency,
                        withoutThis,
                        dueDate,
                        Money.of(paid, fundCurrency)));
    }

    private Map<UUID, SaveUpPlan.Fund> plans(
            UUID householdId, List<BillFunds.Fund> found, Currency currency) {
        Map<UUID, SaveUpPlan.Fund> plans = new HashMap<>();
        if (found.isEmpty()) {
            return plans;
        }
        Map<UUID, List<BillOccurrence>> recorded = recordedSince(householdId, found);
        for (BillFunds.Fund fund : found) {
            plans.put(
                    fund.billId(),
                    plan(fund, recorded.getOrDefault(fund.billId(), List.of()), currency));
        }
        return plans;
    }

    private Map<UUID, List<BillOccurrence>> recordedSince(
            UUID householdId, List<BillFunds.Fund> found) {
        Map<UUID, List<BillOccurrence>> byBill = new HashMap<>();
        if (found.isEmpty()) {
            return byBill;
        }
        YearMonth earliest = found.getFirst().savingFrom();
        List<UUID> billIds = new ArrayList<>();
        for (BillFunds.Fund fund : found) {
            billIds.add(fund.billId());
            if (fund.savingFrom().isBefore(earliest)) {
                earliest = fund.savingFrom();
            }
        }
        for (BillOccurrence row :
                occurrences.findForBillsSince(householdId, billIds, earliest.atDay(1))) {
            byBill.computeIfAbsent(row.billId(), id -> new ArrayList<>()).add(row);
        }
        return byBill;
    }

    static SaveUpPlan.Fund plan(
            BillFunds.Fund fund, List<BillOccurrence> recorded, Currency wanted) {
        // A fund is in the household's base currency; null reads it from the fund itself.
        Currency currency = wanted == null ? fund.startingAmount().currency() : wanted;
        List<SaveUpPlan.Step> steps = new ArrayList<>(fund.steps().size());
        for (PlanStep step : fund.steps()) {
            steps.add(new SaveUpPlan.Step(step.fromPeriod(), step.monthlyAmount()));
        }
        List<BillOccurrence> own = new ArrayList<>();
        for (BillOccurrence row : recorded) {
            if (!YearMonth.from(row.dueDate()).isBefore(fund.savingFrom())) {
                own.add(row);
            }
        }
        Map<YearMonth, Money> setAsides = new HashMap<>();
        for (Map.Entry<YearMonth, Money> month : fund.setAsides().entrySet()) {
            setAsides.put(month.getKey(), Money.of(month.getValue().amount(), currency));
        }
        return new SaveUpPlan.Fund(
                fund.fundId(),
                fund.accountId(),
                Money.of(fund.startingAmount().amount(), currency),
                fund.savingFrom(),
                fund.savingUntil(),
                steps,
                setAsides,
                own);
    }
}
