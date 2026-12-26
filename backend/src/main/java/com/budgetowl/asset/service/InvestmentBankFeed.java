package com.budgetowl.asset.service;

import com.budgetowl.common.BankCheck;
import java.util.Map;
import java.util.UUID;

/**
 * The bank's side of bank-valued investments, implemented by the bank connections feature (#174),
 * as {@code AccountBankFeed} is for accounts: the live state of a connection is the bank's to say.
 */
public interface InvestmentBankFeed {

    /**
     * The household's investments that a bank values, each with when its connection last reached
     * the bank and whether it is failing to now. Only linked investments appear.
     */
    Map<UUID, BankCheck> checks(UUID householdId);
}
