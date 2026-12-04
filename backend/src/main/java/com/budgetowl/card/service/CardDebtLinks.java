package com.budgetowl.card.service;

import com.budgetowl.common.Money;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.persistence.DebtRepository;
import com.budgetowl.debt.service.DebtTermsHistoryService;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Which debts a card is linked to, for the card page and for a card payment's side effects
 * (docs/features/money-flow.md, "Pay a card").
 *
 * <p>A card's debts are the ones held at its account: the card's own ledger debt, when it was added
 * to the plan, and any manually tracked debt linked to it. Every look-up names the household, which
 * the caller took from the caller's verified membership.
 */
@Component
public class CardDebtLinks {

    private final DebtRepository debts;
    private final DebtTermsHistoryService termHistory;

    public CardDebtLinks(DebtRepository debts, DebtTermsHistoryService termHistory) {
        this.debts = debts;
        this.termHistory = termHistory;
    }

    /**
     * The debts held at the card that are still in play: not archived. The card's ledger debt comes
     * first, then the manual ones, oldest first.
     */
    @Transactional(readOnly = true)
    public List<Debt> inPlay(UUID householdId, UUID cardId) {
        return debts.findHeldAt(householdId, cardId).stream()
                .filter(debt -> !debt.isArchived())
                .toList();
    }

    /**
     * The manually tracked debt a card payment is logged on: linked to the card, not taking its
     * balance from it, not archived, not paid off. The oldest, when there are several. None when
     * the card is in the plan: its ledger debt counts the payment, and a payment row beside it
     * would count it twice.
     */
    @Transactional(readOnly = true)
    public Optional<Debt> manualDebt(UUID householdId, UUID cardId) {
        List<Debt> linked = inPlay(householdId, cardId);
        if (linked.stream().anyMatch(Debt::isBalanceFromAccount)) {
            // The card's own ledger already counts every payment into it. A manual debt held at the
            // same card (made before the card joined the plan) would count it a second time.
            return Optional.empty();
        }
        return linked.stream().filter(debt -> !debt.isPaidOff()).findFirst();
    }

    /**
     * The minimum payment in force in {@code month} of the debt the card is linked to, through the
     * terms history (ADR-0056): the ledger debt's when the card is in the plan, else the manual
     * debt's. Empty when it is linked to none.
     */
    @Transactional(readOnly = true)
    public Optional<Money> minimumPayment(UUID householdId, UUID cardId, YearMonth month) {
        List<Debt> linked = inPlay(householdId, cardId);
        Optional<Debt> debt =
                linked.stream()
                        .filter(Debt::isBalanceFromAccount)
                        .findFirst()
                        .or(
                                () ->
                                        linked.stream()
                                                .filter(candidate -> !candidate.isPaidOff())
                                                .findFirst());
        return debt.map(
                found ->
                        termHistory
                                .timeline(householdId, List.of(found.id()))
                                .inMonth(found, month)
                                .minimumPayment());
    }
}
