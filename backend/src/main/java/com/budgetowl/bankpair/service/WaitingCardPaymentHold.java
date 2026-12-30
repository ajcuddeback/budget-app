package com.budgetowl.bankpair.service;

import com.budgetowl.bankpair.domain.PairMatcher;
import com.budgetowl.period.service.HeldOutOfSpending;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * The bank's side of a card payment waiting for a linked card's side stays out of "Not in plan" and
 * What's left until it pairs (the owner's decision, ADR-0082 amended 2026-12-30). Only while the
 * matcher says so, which is at most {@link PairMatcher#WINDOW_DAYS} days after its date and only
 * for a line that plainly pays a linked card ({@link PairMatcher#paysALinkedCard}); after that it
 * counts as before, and once paired it is a transfer and counts as one. Read-only.
 */
@Component
public class WaitingCardPaymentHold implements HeldOutOfSpending {

    private final BankPairService pairs;

    public WaitingCardPaymentHold(BankPairService pairs) {
        this.pairs = pairs;
    }

    @Override
    public Set<UUID> heldOut(UUID householdId) {
        return pairs.snapshot(householdId).outcome().waiting().stream()
                .map(PairMatcher.Unmatched::row)
                .filter(row -> !row.card() && !row.arriving())
                .map(PairMatcher.Row::id)
                .collect(Collectors.toUnmodifiableSet());
    }
}
