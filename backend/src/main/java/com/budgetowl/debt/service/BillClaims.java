package com.budgetowl.debt.service;

import com.budgetowl.bill.domain.Bill;
import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.bill.persistence.BillRepository;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.domain.DebtPayment;
import com.budgetowl.debt.persistence.DebtPaymentRepository;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * <b>Which bill date a payment pays</b>: the one rule every check that a debt is paid down once
 * asks (#176, the phase-2 review's first follow-up). Calendar months leaked because the statement
 * matcher answers a due date in a window around the row, from ten days before it to five after
 * (StatementMatch): the lender's pull on 2 January pays the 1 January date, and a payment logged by
 * hand on 31 December may be that same payment. So a payment is keyed on the occurrence it pays,
 * never on its month.
 *
 * <ul>
 *   <li>A payment the bill logged (statement name, charge rule, Needs you, Bills, the check-in)
 *       names its occurrence ({@code bill_occurrence_id}).
 *   <li>A payment logged by hand on a debt that has a bill <b>claims</b> one: the {@code
 *       billDueDate} sent with it, or else the bill's date nearest the payment within the same
 *       window mirrored (the due date from {@value #BEFORE} days before the payment to {@value
 *       #AFTER} days after), preferring one nothing has paid yet. Derived on every read, never
 *       stored, so an existing install's payments claim at once and nothing is backfilled.
 *   <li>A payment counted toward a planned extra never claims a date: an extra is on top of the
 *       regular payment (follow-up 4).
 * </ul>
 *
 * <p>Household-scoped reads; no transaction of its own (it runs in its caller's).
 */
@Component
public class BillClaims {

    /** How many days before a payment the date it pays may fall: paid up to five days early. */
    public static final int BEFORE = 5;

    /** How many days after a payment the date it pays may fall: paid up to ten days late. */
    public static final int AFTER = 10;

    private final BillRepository bills;
    private final BillOccurrenceRepository occurrences;
    private final DebtPaymentRepository payments;

    public BillClaims(
            BillRepository bills,
            BillOccurrenceRepository occurrences,
            DebtPaymentRepository payments) {
        this.bills = bills;
        this.occurrences = occurrences;
        this.payments = payments;
    }

    /**
     * The bill date a payment logged by hand pays, or empty: the debt has no bill, the payment
     * counts toward a planned extra, or no date of the bill falls in the window.
     *
     * @param explicit the {@code billDueDate} the person chose, or null
     */
    public Optional<LocalDate> claimedDue(
            UUID householdId,
            Debt debt,
            LocalDate paidDate,
            LocalDate explicit,
            boolean towardAPlannedExtra) {
        if (towardAPlannedExtra || debt.billId().isEmpty() || paidDate == null) {
            return Optional.empty();
        }
        if (explicit != null) {
            return Optional.of(explicit);
        }
        Bill bill = bills.findByIdAndHouseholdId(debt.billId().get(), householdId).orElse(null);
        if (bill == null) {
            return Optional.empty();
        }
        List<LocalDate> dates =
                datesBetween(bill, paidDate.minusDays(BEFORE), paidDate.plusDays(AFTER));
        if (dates.isEmpty()) {
            return Optional.empty();
        }
        List<LocalDate> open =
                dates.stream().filter(date -> !paid(householdId, bill.id(), date)).toList();
        Comparator<LocalDate> nearest =
                Comparator.comparingLong(
                                (LocalDate date) ->
                                        Math.abs(ChronoUnit.DAYS.between(paidDate, date)))
                        .thenComparing(Comparator.naturalOrder());
        return (open.isEmpty() ? dates : open).stream().min(nearest);
    }

    /** {@link #claimedDue} of a payment already saved. */
    public Optional<LocalDate> claimedDue(UUID householdId, Debt debt, DebtPayment payment) {
        if (payment.billOccurrenceId().isPresent()) {
            return payment.billOccurrenceId()
                    .flatMap(id -> occurrences.findByIdAndHouseholdId(id, householdId))
                    .map(BillOccurrence::dueDate);
        }
        return claimedDue(
                householdId, debt, payment.paidDate(), null, payment.plannedExtraId().isPresent());
    }

    /**
     * A payment logged by hand, answering no bill and toward no planned extra, that claims this
     * bill date: what the automatic pay-down and the "already logged" note ask (follow-ups 1 and
     * 3). Newest first.
     */
    public Optional<DebtPayment> handPaymentFor(UUID householdId, Debt debt, LocalDate dueDate) {
        if (debt.billId().isEmpty()) {
            return Optional.empty();
        }
        for (DebtPayment payment :
                payments.findLoggedOutsideBills(
                        householdId,
                        debt.id(),
                        dueDate.minusDays(AFTER),
                        dueDate.plusDays(BEFORE))) {
            if (payment.plannedExtraId().isEmpty()
                    && claimedDue(householdId, debt, payment.paidDate(), null, false)
                            .filter(dueDate::equals)
                            .isPresent()) {
                return Optional.of(payment);
            }
        }
        return Optional.empty();
    }

    /**
     * The payment the debt's bill logged for this date (by the bank, a charge rule, Needs you,
     * Bills or the check-in): not one a person logged that marked the bill, nor a card payment's.
     * What M1 asks of the date a hand payment would claim.
     */
    public Optional<DebtPayment> billPaymentFor(UUID householdId, Debt debt, LocalDate dueDate) {
        return debt.billId()
                .flatMap(billId -> occurrences.findOne(householdId, billId, dueDate))
                .flatMap(
                        occurrence ->
                                payments
                                        .findLoggedByItsBillFor(
                                                householdId, debt.id(), occurrence.id())
                                        .stream()
                                        .findFirst());
    }

    /** Whether something already pays this date: a payment naming its occurrence. */
    private boolean paid(UUID householdId, UUID billId, LocalDate date) {
        return occurrences
                .findOne(householdId, billId, date)
                .map(row -> payments.existsForOccurrence(householdId, row.id()))
                .orElse(false);
    }

    /** The bill's dates from {@code from} to {@code to}, both included, in order. */
    static List<LocalDate> datesBetween(Bill bill, LocalDate from, LocalDate to) {
        List<LocalDate> found = new ArrayList<>();
        for (YearMonth month = YearMonth.from(from);
                !month.isAfter(YearMonth.from(to));
                month = month.plusMonths(1)) {
            for (LocalDate date : bill.datesIn(month)) {
                if (!date.isBefore(from) && !date.isAfter(to)) {
                    found.add(date);
                }
            }
        }
        return found;
    }
}
