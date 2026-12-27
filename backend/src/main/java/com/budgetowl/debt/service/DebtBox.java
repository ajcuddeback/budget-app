package com.budgetowl.debt.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.debt.domain.Debt;
import java.util.Collection;
import java.util.Currency;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Whether <i>"Also record this against {debt}"</i> applies to a bill that pays this debt: <b>the
 * one rule the server tells both clients</b> (#176, phase-1 security review L6), so neither guesses
 * from {@code debtId} alone and offers a box the server then refuses.
 *
 * <p>It applies to a debt in the plan (not paid off, not archived, in the household's base
 * currency, the check-in's own test) that is kept by hand and paid by its own payments: not a card
 * the plan reads from its account, whose payments are transfers into the card, and not a manually
 * tracked debt held at a card, whose payment is made with <i>Pay a card</i> (#176, G3; the server
 * refuses the box there with {@code pay-the-card}).
 *
 * <p>Household-scoped reads only; no transaction of its own (called inside the caller's).
 */
@Component
public class DebtBox {

    private final AccountRepository accounts;

    public DebtBox(AccountRepository accounts) {
        this.accounts = accounts;
    }

    /** One debt, read on its own. */
    public boolean applies(UUID householdId, Debt debt, Currency base) {
        return inPlanByItsOwnPayments(debt, base)
                && debt.accountId().map(held -> !isCard(householdId, held)).orElse(true);
    }

    /** One debt the clients read ({@code DebtView}), by the same rule. */
    public boolean applies(UUID householdId, DebtView debt, Currency base) {
        return debt.paidOffAt() == null
                && !debt.archived()
                && base.getCurrencyCode().equals(debt.currency())
                && !debt.balanceFromAccount()
                && (debt.accountId() == null || !isCard(householdId, debt.accountId()));
    }

    /**
     * The same rule for many debts at once (a list of bills): the cards among their accounts are
     * read in one query.
     */
    public Rule forDebts(UUID householdId, Collection<Debt> debts, Currency base) {
        Set<UUID> held = new HashSet<>();
        for (Debt debt : debts) {
            debt.accountId().ifPresent(held::add);
        }
        Set<UUID> cards = new HashSet<>();
        if (!held.isEmpty()) {
            for (Account account : accounts.findAllByHouseholdIdAndIdIn(householdId, held)) {
                if (account.isCard()) {
                    cards.add(account.id());
                }
            }
        }
        return debt ->
                inPlanByItsOwnPayments(debt, base)
                        && debt.accountId().map(id -> !cards.contains(id)).orElse(true);
    }

    /** The rule with the household's cards already read. */
    @FunctionalInterface
    public interface Rule {
        boolean applies(Debt debt);
    }

    private static boolean inPlanByItsOwnPayments(Debt debt, Currency base) {
        return !debt.isPaidOff()
                && !debt.isArchived()
                && debt.currency().equals(base)
                && !debt.isBalanceFromAccount();
    }

    private boolean isCard(UUID householdId, UUID accountId) {
        return accounts.findAllByHouseholdIdAndIdIn(householdId, List.of(accountId)).stream()
                .anyMatch(Account::isCard);
    }
}
