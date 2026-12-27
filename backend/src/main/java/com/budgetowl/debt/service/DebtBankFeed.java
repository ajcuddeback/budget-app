package com.budgetowl.debt.service;

import com.budgetowl.common.BankCheck;
import java.util.Map;
import java.util.UUID;

/**
 * The bank's side of a loan the bank keeps (#174, bank-connections.md rule 33b), implemented by the
 * bank connections feature as {@code InvestmentBankFeed} is for investments: the live state of a
 * connection is the bank's to say.
 */
public interface DebtBankFeed {

    /**
     * The household's debts that a bank keeps, each with when its connection last reached the bank
     * and whether it is failing to now. Only linked loans appear.
     */
    Map<UUID, BankCheck> checks(UUID householdId);
}
