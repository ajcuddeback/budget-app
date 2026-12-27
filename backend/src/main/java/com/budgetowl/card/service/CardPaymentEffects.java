package com.budgetowl.card.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.bill.service.BillService;
import com.budgetowl.card.domain.CardPaymentGroup;
import com.budgetowl.card.persistence.CardItemPaymentRepository;
import com.budgetowl.card.persistence.CardPaymentGroupRepository;
import com.budgetowl.common.Money;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.persistence.DebtPaymentRepository;
import com.budgetowl.debt.service.DebtLocks;
import com.budgetowl.debt.service.DebtPaymentService;
import com.budgetowl.debt.service.DebtPaymentService.CardPaymentOutcome;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * What paying a card does besides moving the money (ADR-0058, docs/features/money-flow.md, "Pay a
 * card"), and what undoing it takes back. One service for every way of paying a card, so the new
 * endpoint and <b>Pay from</b> cannot drift apart, and always inside the payment's own database
 * transaction ({@link Propagation#MANDATORY}): the transfer, the debt payment and the bill's paid
 * status commit together or not at all.
 *
 * <ul>
 *   <li>a debt payment on the manually tracked debt linked to the card, with the interest split a
 *       logged payment gets. A debt that refuses it does not undo the card payment: the outcome
 *       says why;
 *   <li>the bill that pays off the card's debt, marked paid for the payment's month when its
 *       occurrence is not already paid or skipped.
 * </ul>
 *
 * <p><b>Lock order is cards, then debts, then planned extras, then bills.</b> The caller holds
 * every card's row lock before calling; the debts are then locked for all the payments, in card id
 * order, and only then the bills. Two lump sums sharing a card are serialised by the card, so the
 * debts and bills after it can only be waited for, never deadlocked over.
 */
@Service
public class CardPaymentEffects {

    private final CardDebtLinks links;
    private final DebtPaymentService debtPayments;
    private final BillService bills;
    private final CardPaymentGroupRepository groups;
    private final CardItemPaymentRepository cardItems;
    private final DebtPaymentRepository debtPaymentRows;
    private final BillOccurrenceRepository occurrences;
    private final CardPaymentExtras extras;

    public CardPaymentEffects(
            CardDebtLinks links,
            DebtPaymentService debtPayments,
            BillService bills,
            CardPaymentGroupRepository groups,
            CardItemPaymentRepository cardItems,
            DebtPaymentRepository debtPaymentRows,
            BillOccurrenceRepository occurrences,
            CardPaymentExtras extras) {
        this.extras = extras;
        this.links = links;
        this.debtPayments = debtPayments;
        this.bills = bills;
        this.groups = groups;
        this.cardItems = cardItems;
        this.debtPaymentRows = debtPaymentRows;
        this.occurrences = occurrences;
    }

    /**
     * One card's payment, for its effects.
     *
     * @param card the card, its row lock held by the caller
     * @param transferGroupId the payment's transfer
     * @param amount what arrived on the card
     */
    public record Paid(
            Account card, UUID transferGroupId, Money amount, LocalDate date, UUID fromAccountId) {

        @Override
        public String toString() {
            return "Paid[transferGroupId=" + transferGroupId + "]";
        }
    }

    /**
     * What a payment's effects came to.
     *
     * @param debtPaymentId the debt payment logged, or null
     * @param debtNotUpdated why a debt refused the payment, or null
     * @param billPaid the bill marked paid, or null
     * @param counted what it counts toward the month's planned extra (#172), or null
     */
    public record Effects(
            UUID debtPaymentId,
            String debtNotUpdated,
            BillService.AutoPaid billPaid,
            CardPaymentExtras.Counted counted) {

        @Override
        public String toString() {
            return "Effects[debtPaymentId=" + debtPaymentId + "]";
        }
    }

    /**
     * Runs the effects of {@code payments}, which the caller has already recorded and whose cards
     * it has locked. Returns one {@link Effects} per payment, in the order given.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Effects> apply(UUID actorId, UUID householdId, List<Paid> payments) {
        return apply(actorId, householdId, payments, Map.of());
    }

    /**
     * The same, and each payment that {@code requested} names counts toward the month's planned
     * extra, or records the "No" a Pay a card sheet left off (#172). The planned extras are locked
     * after the debts and before the bills.
     *
     * @param requested by transfer; a payment it does not name says nothing, as before
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Effects> apply(
            UUID actorId,
            UUID householdId,
            List<Paid> payments,
            Map<UUID, CardPaymentExtras.Requested> requested) {
        List<Paid> byCard =
                payments.stream().sorted(Comparator.comparing(paid -> paid.card().id())).toList();

        // Debts, all of them, before any bill: every one locked once, up front, in the one global
        // order, so two payments sharing debts can only wait for each other. A card's ledger debt
        // is locked too when its payment says anything about a planned extra.
        Map<UUID, Paid> byDebt = new HashMap<>();
        Map<UUID, Debt> manualDebts = new HashMap<>();
        Map<UUID, Debt> ledgerDebts = new HashMap<>();
        for (Paid paid : byCard) {
            links.manualDebt(householdId, paid.card().id())
                    .ifPresent(
                            debt -> {
                                byDebt.put(debt.id(), paid);
                                manualDebts.put(paid.transferGroupId(), debt);
                            });
            if (requested.containsKey(paid.transferGroupId())) {
                extras.ledgerDebt(householdId, paid.card().id())
                        .ifPresent(debt -> ledgerDebts.put(paid.transferGroupId(), debt));
            }
        }
        Set<UUID> toLock = new HashSet<>(byDebt.keySet());
        ledgerDebts.values().forEach(debt -> toLock.add(debt.id()));
        List<UUID> debtOrder = DebtLocks.lockOrder(toLock);
        debtPayments.lockInOrder(actorId, debtOrder);
        Map<UUID, CardPaymentOutcome> debtOutcomes = new HashMap<>();
        for (UUID debtId : debtOrder) {
            Paid paid = byDebt.get(debtId);
            if (paid == null) {
                continue;
            }
            CardPaymentOutcome outcome =
                    debtPayments.logFromCardPayment(
                            actorId,
                            debtId,
                            paid.amount(),
                            paid.date(),
                            paid.transferGroupId(),
                            paid.fromAccountId());
            if (outcome != null) {
                debtOutcomes.put(paid.transferGroupId(), outcome);
            }
        }

        // Planned extras after the debts, before the bills.
        Map<UUID, CardPaymentExtras.Counted> counted = Map.of();
        if (!requested.isEmpty()) {
            List<CardPaymentExtras.Pending> pending = new ArrayList<>();
            for (Paid paid : byCard) {
                CardPaymentExtras.Requested asked = requested.get(paid.transferGroupId());
                if (asked == null) {
                    continue;
                }
                CardPaymentOutcome outcome = debtOutcomes.get(paid.transferGroupId());
                Debt debt = ledgerDebts.get(paid.transferGroupId());
                if (debt == null) {
                    debt = manualDebts.get(paid.transferGroupId());
                }
                pending.add(
                        new CardPaymentExtras.Pending(
                                paid, debt, outcome == null ? null : outcome.paymentId(), asked));
            }
            counted = extras.countOnPay(actorId, pending);
        }

        Map<UUID, BillService.AutoPaid> billOutcomes = new HashMap<>();
        for (Paid paid : byCard) {
            for (Debt debt : links.inPlay(householdId, paid.card().id())) {
                if (debt.billId().isEmpty()) {
                    continue;
                }
                Optional<BillService.AutoPaid> marked =
                        bills.markPaidByCardPayment(
                                actorId,
                                debt.billId().get(),
                                paid.amount(),
                                paid.date(),
                                paid.transferGroupId());
                if (marked.isPresent()) {
                    billOutcomes.put(paid.transferGroupId(), marked.get());
                    break;
                }
            }
        }

        List<Effects> result = new ArrayList<>(payments.size());
        for (Paid paid : payments) {
            CardPaymentOutcome debt = debtOutcomes.get(paid.transferGroupId());
            result.add(
                    new Effects(
                            debt == null ? null : debt.paymentId(),
                            debt == null ? null : debt.notUpdated(),
                            billOutcomes.get(paid.transferGroupId()),
                            counted.get(paid.transferGroupId())));
        }
        return List.copyOf(result);
    }

    /**
     * Whether this card payment did anything a change of its amount or date would leave behind: a
     * debt payment it logged, a bill it marked paid, or a count toward a planned extra (#172).
     *
     * @param legIds the transfer's rows
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean hasEffects(UUID householdId, UUID transferGroupId, Collection<UUID> legIds) {
        return debtPaymentRows
                        .findDebtIdLoggedByCardPayment(householdId, transferGroupId)
                        .isPresent()
                || occurrences.findByCardPayment(householdId, transferGroupId).isPresent()
                || extras.counts(householdId, legIds);
    }

    /**
     * Undo, before the transfer's rows are deleted or split: takes back the debt payment and
     * returns the auto-matched bill to unpaid. Idempotent, and a no-op for a transfer that was not
     * a card payment. The caller holds the card's lock; this takes the debt's, then the bill's.
     *
     * @return the bill returned to unpaid, to be passed to {@link #rematch} once the transfer's
     *     rows are gone
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<BillService.Reverted> undo(UUID actorId, UUID transferGroupId) {
        debtPayments.undoCardPayment(actorId, transferGroupId);
        return bills.undoCardPayment(actorId, transferGroupId);
    }

    /**
     * After an undo, once the transfer's rows are gone: if another payment into the card still
     * stands in the month the bill was returned to unpaid in, the oldest of them marks it, as it
     * would have had it been the only payment. {@code cardIds} are the undone transfer's accounts
     * that are cards.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void rematch(
            UUID actorId, UUID householdId, BillService.Reverted reverted, Set<UUID> cardIds) {
        for (UUID cardId : cardIds) {
            Debt paying =
                    links.inPlay(householdId, cardId).stream()
                            .filter(
                                    debt ->
                                            debt.billId()
                                                    .filter(reverted.billId()::equals)
                                                    .isPresent())
                            .findFirst()
                            .orElse(null);
            if (paying == null) {
                continue;
            }
            for (var payment :
                    cardItems.incomingBetween(
                            householdId,
                            cardId,
                            reverted.month().atDay(1),
                            reverted.month().atEndOfMonth())) {
                Optional<BillService.AutoPaid> marked =
                        bills.markPaidByCardPayment(
                                actorId,
                                reverted.billId(),
                                Money.of(payment.amount(), paying.currency()),
                                payment.date(),
                                payment.transferGroupId().orElseThrow());
                if (marked.isPresent()) {
                    return;
                }
            }
        }
    }

    /**
     * After a transfer left its lump sum (undone, or split): the group's total follows what is
     * left, and the group goes with its last transfer. No group, no work. The group is locked after
     * the cards, so two undos of one lump sum's cards queue here.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void settleGroup(UUID householdId, UUID groupId) {
        if (groupId == null) {
            return;
        }
        Optional<CardPaymentGroup> group =
                groups.findByIdAndHouseholdIdForUpdate(groupId, householdId);
        if (group.isEmpty()) {
            return;
        }
        BigDecimal remaining = groups.remainingTotal(householdId, groupId);
        if (remaining == null || remaining.signum() <= 0) {
            groups.deleteByIdAndHouseholdId(groupId, householdId);
            return;
        }
        if (remaining.compareTo(group.get().total()) != 0) {
            group.get().totalling(remaining);
            groups.saveAndFlush(group.get());
        }
    }
}
