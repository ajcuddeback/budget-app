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
class PlanLinkGate {

    /** Why not. {@code ALREADY_PLANNED} is the only one that can change by detaching. */
    enum Refusal {
        TRANSFER,
        FOREIGN_CURRENCY,
        ALREADY_PLANNED
    }

    private final AccountRepository accounts;
    private final PlanLinkRepository links;

    PlanLinkGate(AccountRepository accounts, PlanLinkRepository links) {
        this.accounts = accounts;
        this.links = links;
    }

    Optional<Refusal> refusal(Household household, Transaction transaction) {
        if (transaction.isTransfer()) {
            return Optional.of(Refusal.TRANSFER);
        }
        boolean inBaseCurrency =
                accounts.findByIdAndHouseholdId(transaction.accountId(), household.id())
                        .filter(account -> account.currency().equals(household.baseCurrency()))
                        .isPresent();
        if (!inBaseCurrency) {
            return Optional.of(Refusal.FOREIGN_CURRENCY);
        }
        if (links.isOwned(household.id(), transaction.id())) {
            return Optional.of(Refusal.ALREADY_PLANNED);
        }
        return Optional.empty();
    }
}
