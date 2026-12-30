package com.budgetowl.planlink.service;

import com.budgetowl.bill.service.BillService;
import com.budgetowl.common.HouseholdDay;
import com.budgetowl.common.Money;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.service.BillClaims;
import com.budgetowl.debt.service.DebtPaymentService;
import com.budgetowl.debt.service.NewDebtPayment;
import com.budgetowl.household.domain.Household;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * A bill marked paid by Nightjar Budget itself, by a statement name (ADR-0083) or a charge rule
 * (#112): <b>the one path both automations go through</b>, so what follows from the mark is decided
 * once (#176).
 *
 * <p>The bill is marked with the row through {@link BillService#autoAttached}, as before. When the
 * bill pays a debt Nightjar Budget can be sure about ({@link PlanLinkDebts#paidByItsBill}), the one
 * rule finds nothing on the loan for this row ({@link BillClaims#verdict}, as every hand link asks
 * it) and the mark paid a due occurrence, the payment on the debt is logged too, exactly as <i>Mark
 * paid</i>'s ticked box logs it: linked to the occurrence and naming the row, writing no
 * transaction, so no account moves twice (ADR-0045). Undoing the mark, or detaching the row, takes
 * that payment back and nothing else ({@code PlanLinkService#detach}).
 *
 * <p>An occurrence that was already paid with no transaction is only filled in: the person marked
 * it, and whether they logged the debt payment then is theirs to say.
 *
 * <p><b>Locks:</b> the caller holds the row; the debt is taken here before the bill, the order
 * every attach uses (rows, then debts, then bills). Whether the debt is paid down is decided again
 * once its lock is held, so a payment a person logs on it at the same moment is never doubled.
 */
@Component
public class AutomaticBillPayment {

    private static final Logger log = LoggerFactory.getLogger(AutomaticBillPayment.class);

    private final BillService bills;
    private final PlanLinkDebts debts;
    private final DebtPaymentService debtPayments;
    private final Clock clock;

    AutomaticBillPayment(
            BillService bills, PlanLinkDebts debts, DebtPaymentService debtPayments, Clock clock) {
        this.bills = bills;
        this.debts = debts;
        this.debtPayments = debtPayments;
        this.clock = clock;
    }

    /**
     * Whether the bill pays a card's debt (#176, G4): the debt of a card in the plan, or a debt
     * kept by hand held at a card. Such a bill is never marked by a statement name or a charge
     * rule: the card payment marks it when the bank side pairs with the card's row ({@code
     * CardPaymentEffects}), and claiming the bank side first would leave the card unpaid.
     */
    @Transactional(readOnly = true)
    public boolean paysACard(UUID householdId, UUID billId) {
        return debts.linkedTo(householdId, billId)
                .filter(debt -> debt.isBalanceFromAccount() || debts.heldAtACard(householdId, debt))
                .isPresent();
    }

    /**
     * Marks the bill paid with the row, and pays down the debt behind it when that is certain.
     *
     * @param charge what the row paid, positive, in the household's currency
     * @return what the mark did, or empty when nothing applied and nothing was written
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<BillService.AutoAttached> mark(
            UUID actorId,
            Household household,
            UUID billId,
            LocalDate dueDate,
            Money charge,
            LocalDate paidOn,
            UUID transactionId) {
        Debt payable =
                debts.paidByItsBill(household.id(), billId, household.baseCurrency()).orElse(null);
        if (payable != null) {
            debtPayments.lockInOrder(actorId, List.of(payable.id()));
            // Decided again under the debt's lock (#176 review, M2): a person logging the month's
            // payment on the debt at this moment has committed, and is seen here, or waits.
            UUID locked = payable.id();
            payable =
                    debts.paidByItsBill(household.id(), billId, household.baseCurrency())
                            .filter(again -> again.id().equals(locked))
                            .orElse(null);
        }
        // The one rule, as every hand link asks it (ADR-0086, decisions 10 and 14): a payment that
        // answers this date, or may be this row's real payment, holds the pay-down back, and the
        // date says so (V95), so Needs you asks however long ago it was and deleting that payment
        // records this one (the review of 84ae9df9, M2 and M3). Only nothing on the loan pays.
        boolean held =
                payable != null
                        && debts.verdict(
                                                household.id(),
                                                payable,
                                                billId,
                                                dueDate,
                                                paidOn,
                                                transactionId,
                                                charge.amount())
                                        .answer()
                                != BillClaims.Answer.NONE;
        Debt debt = held ? null : payable;
        Optional<BillService.AutoAttached> attached =
                bills.autoAttached(actorId, billId, dueDate, charge, paidOn, transactionId);
        if (payable == null || attached.isEmpty() || attached.get().filled()) {
            return attached;
        }
        UUID occurrenceId = bills.recordedOccurrenceId(actorId, billId, dueDate);
        if (debtPayments.hasPaymentForOccurrence(actorId, occurrenceId)) {
            return attached;
        }
        if (held) {
            bills.holdDebtPayment(actorId, occurrenceId);
            log.info(
                    "debt payment held for a payment logged by hand householdId={} billId={}"
                            + " debtId={}",
                    household.id(),
                    billId,
                    payable.id());
            return attached;
        }
        LocalDate paid =
                HouseholdDay.of(null, clock.instant(), LocalDate.now(clock))
                        .noLaterThanToday(paidOn);
        boolean logged =
                debtPayments.logForPlanLink(
                                actorId,
                                debt.id(),
                                new NewDebtPayment(
                                        paid,
                                        charge.amount().toPlainString(),
                                        null,
                                        occurrenceId,
                                        null,
                                        null),
                                household.baseCurrency(),
                                transactionId)
                        != null;
        log.info(
                "debt payment logged with an automatic bill mark householdId={} billId={}"
                        + " debtId={} logged={}",
                household.id(),
                billId,
                debt.id(),
                logged);
        return attached;
    }
}
