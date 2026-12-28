package com.budgetowl.planlink.service;

import com.budgetowl.bill.domain.BillOccurrence;
import com.budgetowl.bill.domain.OccurrenceStatus;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.bill.service.BillView;
import com.budgetowl.bill.service.BillsForPeriod;
import com.budgetowl.bill.service.OccurrenceView;
import com.budgetowl.billmatch.domain.StatementMatch;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.persistence.DebtPaymentRepository;
import com.budgetowl.debt.service.BillClaims;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.planlink.service.OpenBillOccurrences.Open;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * A bank row linked to a date of its bill that it is not near, while a nearer date of the same bill
 * is still open (0.8.2, the Tesla loan): the date the Bills screen offers to move it to.
 *
 * <p>The owner's $886.79 paid on 25 December was linked to 7 January from a list that offered 24
 * December, 7 January and 21 January alike. Nothing is moved here: the screen says <i>"This looks
 * like the Dec 24 payment"</i> and <b>Move it</b> does it ({@link PlanLinkService#movePayment}).
 *
 * <p>The rule is the statement matcher's window ({@link StatementMatch#inWindow}: a due date from
 * ten days before the payment to five after it). A payment whose own date is in that window is
 * where it belongs. One that is outside it belongs on the open date of the same bill nearest the
 * payment inside the window (the earlier on a tie, so an overdue date wins over a future one); with
 * none there, nothing is offered. A payment the bill recorded itself ("Paid from") was dated by the
 * person on that very date and is never offered. Read-only.
 */
@Component
public class MisplacedPayments {

    private final MembershipService memberships;
    private final OpenBillOccurrences openBills;
    private final PlanLinkDebts debts;
    private final BillOccurrenceRepository occurrences;
    private final DebtPaymentRepository payments;
    private final BillClaims claims;

    MisplacedPayments(
            MembershipService memberships,
            OpenBillOccurrences openBills,
            PlanLinkDebts debts,
            BillOccurrenceRepository occurrences,
            DebtPaymentRepository payments,
            BillClaims claims) {
        this.memberships = memberships;
        this.openBills = openBills;
        this.debts = debts;
        this.occurrences = occurrences;
        this.payments = payments;
        this.claims = claims;
    }

    /** One bill date, as a key. */
    public record DateKey(UUID billId, LocalDate dueDate) {}

    /**
     * For every paid occurrence in {@code found} that its linked row is not near, the open date the
     * row belongs on. Empty for most months: it reads more only when a paid date is far from its
     * payment.
     */
    @Transactional(readOnly = true)
    public Map<DateKey, LocalDate> belongsOn(UUID actorId, BillsForPeriod found) {
        Map<DateKey, LocalDate> moves = new HashMap<>();
        UUID householdId = null;
        Map<YearMonth, BillsForPeriod> months = new HashMap<>();
        for (BillView bill : found.bills()) {
            for (OccurrenceView occurrence : bill.occurrences()) {
                if (!farFromItsPayment(occurrence)) {
                    continue;
                }
                if (householdId == null) {
                    householdId = memberships.requireMembership(actorId).household().id();
                }
                LocalDate paidOn = occurrence.paidDate();
                nearestOpen(actorId, householdId, bill.id(), paidOn, months)
                        .filter(date -> !date.equals(occurrence.dueDate()))
                        .ifPresent(
                                date ->
                                        moves.put(
                                                new DateKey(bill.id(), occurrence.dueDate()),
                                                date));
            }
        }
        return moves;
    }

    /**
     * The paid dates in {@code found} whose bank row never reached the loan behind the bill (0.8.2,
     * the Tesla loan, ADR-0086's amendment): a bill that pays down its debt by itself ({@link
     * PlanLinkDebts#paidByItsBill}: an installment debt kept by hand, in the plan), paid by a row,
     * after the debt's balance was last set (a payment before that is already in the balance), with
     * no debt payment answering the date and none logged by hand that claims it or may ({@link
     * BillClaims#loggedFor}, so a payment the person typed on the debt's page is never doubled).
     * The Bills screen offers <i>Record it on {debt}</i>, whatever the distance from the row to the
     * date, unless <i>Move it</i> is offered for the date (the move carries the loan) or a payment
     * on the loan already answers this real payment ({@link PlanLinkDebts#alreadyPaidNear}).
     */
    @Transactional(readOnly = true)
    public Set<DateKey> loanNotPaidDown(UUID actorId, BillsForPeriod found) {
        Set<DateKey> missing = new HashSet<>();
        Household household = null;
        for (BillView bill : found.bills()) {
            if (bill.debt() == null) {
                continue;
            }
            for (OccurrenceView occurrence : bill.occurrences()) {
                if (occurrence.status() != OccurrenceStatus.PAID
                        || occurrence.transactionId() == null
                        || occurrence.paidByCardPayment() != null) {
                    continue;
                }
                if (household == null) {
                    household = memberships.requireMembership(actorId).household();
                }
                if (notPaidDown(household, bill.id(), occurrence)) {
                    missing.add(new DateKey(bill.id(), occurrence.dueDate()));
                }
            }
        }
        return missing;
    }

    private boolean notPaidDown(Household household, UUID billId, OccurrenceView occurrence) {
        return debtNotPaidDown(household, billId, occurrence.dueDate(), occurrence.paidDate())
                .isPresent();
    }

    /**
     * The debt a paid, linked bill date should have paid down and did not ({@link
     * #loanNotPaidDown}'s rule for one date), or empty. Read again by the writer under the debt's
     * lock.
     */
    Optional<Debt> debtNotPaidDown(
            Household household, UUID billId, LocalDate dueDate, LocalDate paidDate) {
        UUID householdId = household.id();
        Debt debt = debts.paidByItsBill(householdId, billId, household.baseCurrency()).orElse(null);
        if (debt == null || paidDate == null || !paidDate.isAfter(debt.anchorDate())) {
            return Optional.empty();
        }
        BillOccurrence paid =
                occurrences
                        .findOne(householdId, billId, dueDate)
                        .filter(row -> row.status() == OccurrenceStatus.PAID)
                        .filter(row -> row.transactionId().isPresent())
                        .orElse(null);
        if (paid == null
                || payments.existsForOccurrence(householdId, paid.id())
                || debts.alreadyPaidNear(
                                householdId,
                                debt,
                                billId,
                                dueDate,
                                paidDate,
                                paid.transactionId().orElse(null))
                        .isPresent()) {
            return Optional.empty();
        }
        return Optional.of(debt);
    }

    /**
     * The open date the row paying {@code dueDate} belongs on, as {@link #belongsOn} reads it for
     * the list: <i>Move it</i>'s date, for the writer that must refuse <i>Record it</i> meanwhile.
     */
    @Transactional(readOnly = true)
    public Optional<LocalDate> belongsOn(
            UUID actorId, UUID billId, LocalDate dueDate, LocalDate paidDate, boolean recorded) {
        if (recorded || paidDate == null || StatementMatch.inWindow(dueDate, paidDate)) {
            return Optional.empty();
        }
        UUID householdId = memberships.requireMembership(actorId).household().id();
        return nearestOpen(actorId, householdId, billId, paidDate, new HashMap<>())
                .filter(date -> !date.equals(dueDate));
    }

    /** A paid date linked to a row whose date is outside the window around the due date. */
    static boolean farFromItsPayment(OccurrenceView occurrence) {
        return occurrence.status() == OccurrenceStatus.PAID
                && occurrence.transactionId() != null
                && !occurrence.recordedTransaction()
                && occurrence.paidDate() != null
                && !StatementMatch.inWindow(occurrence.dueDate(), occurrence.paidDate());
    }

    private Optional<LocalDate> nearestOpen(
            UUID actorId,
            UUID householdId,
            UUID billId,
            LocalDate paidOn,
            Map<YearMonth, BillsForPeriod> months) {
        List<Open> open = openBills.around(actorId, householdId, paidOn, 1, months);
        return open.stream()
                .filter(each -> each.billId().equals(billId))
                .filter(each -> !each.paidWithoutTransaction())
                .map(Open::dueDate)
                .filter(due -> StatementMatch.inWindow(due, paidOn))
                .min(
                        Comparator.comparingLong(
                                        (LocalDate due) ->
                                                Math.abs(ChronoUnit.DAYS.between(due, paidOn)))
                                .thenComparing(Comparator.naturalOrder()));
    }
}
