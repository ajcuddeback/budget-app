package com.budgetowl.planlink.service;

import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.household.domain.Household;
import com.budgetowl.planlink.persistence.PlanLinkRepository;
import com.budgetowl.transaction.domain.Transaction;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Whether a transaction may be attached to a bill or a paycheck at all. One answer for the
 * candidates, the hand attach and the automatic one, so the three cannot drift apart. Read-only,
 * household-scoped look-ups; no transaction of its own.
 */
@Component
public class PlanLinkGate {

    /** Why not. {@code ALREADY_PLANNED} is the only one that can change by detaching. */
    public enum Refusal {
        TRANSFER,
        BALANCE_CORRECTION,
        FOREIGN_CURRENCY,
        ALREADY_PLANNED
    }

    private final AccountRepository accounts;
    private final PlanLinkRepository links;

    public PlanLinkGate(AccountRepository accounts, PlanLinkRepository links) {
        this.accounts = accounts;
        this.links = links;
    }

    public Optional<Refusal> refusal(Household household, Transaction transaction) {
        Optional<Refusal> structural = structuralRefusal(household, transaction);
        if (structural.isPresent()) {
            return structural;
        }
        if (links.isOwned(household.id(), transaction.id())) {
            return Optional.of(Refusal.ALREADY_PLANNED);
        }
        return Optional.empty();
    }

    /**
     * The part of {@link #refusal} that does not depend on who owns the row: half of a transfer, or
     * in an account that is not in the household's currency. One answer for every route that links
     * an existing transaction to a plan item (the hand attach, the form, the paycheck {@code PUT}),
     * so they cannot drift apart (#115). Returns {@code TRANSFER}, {@code BALANCE_CORRECTION} or
     * {@code FOREIGN_CURRENCY}.
     */
    public Optional<Refusal> structuralRefusal(Household household, Transaction transaction) {
        if (transaction.isTransfer()) {
            return Optional.of(Refusal.TRANSFER);
        }
        // Neither income nor spending, so no bill, paycheck or charge rule may claim it (#133).
        if (transaction.isBalanceCorrection()) {
            return Optional.of(Refusal.BALANCE_CORRECTION);
        }
        boolean inBaseCurrency =
                accounts.findByIdAndHouseholdId(transaction.accountId(), household.id())
                        .filter(account -> account.currency().equals(household.baseCurrency()))
                        .isPresent();
        if (!inBaseCurrency) {
            return Optional.of(Refusal.FOREIGN_CURRENCY);
        }
        return Optional.empty();
    }
}
