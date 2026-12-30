package com.budgetowl.period.service;

import java.util.Set;
import java.util.UUID;

/**
 * Rows the one definition of unplanned spending leaves out for now, because another part of the app
 * already knows they are not spending yet: the bank's side of a card payment waiting for the card's
 * side (ADR-0082, amended 2026-12-30), for at most the pairing window. Implemented where that is
 * known; the period package reads it without depending on it.
 */
public interface HeldOutOfSpending {

    /**
     * @param householdId already resolved from the caller's verified membership
     * @return ids of the household's rows held out today; never another household's
     */
    Set<UUID> heldOut(UUID householdId);
}
