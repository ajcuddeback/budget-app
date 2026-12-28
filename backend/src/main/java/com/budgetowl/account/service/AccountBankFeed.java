package com.budgetowl.account.service;

import com.budgetowl.account.domain.Account;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The bank's side of linked accounts, implemented by the bank connections feature. */
public interface AccountBankFeed {

    /**
     * Only linked accounts appear.
     *
     * @param viewerId the member looking, for what is new to them (rule 33d)
     */
    Map<UUID, AccountBank> linked(UUID householdId, UUID viewerId, List<Account> accounts);

    boolean isLinked(UUID householdId, UUID accountId);
}
