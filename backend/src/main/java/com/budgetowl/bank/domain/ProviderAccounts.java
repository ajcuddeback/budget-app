package com.budgetowl.bank.domain;

import java.util.List;

/**
 * A provider's checked answer.
 *
 * @param messages the provider's own error texts, capped and cleaned: shown to the household, never
 *     logged
 * @param unreadableAccounts accounts left out: no usable id, a repeated one, or rows that are not a
 *     list
 */
public record ProviderAccounts(
        List<String> messages, List<ProviderAccount> accounts, int unreadableAccounts) {

    public ProviderAccounts {
        messages = List.copyOf(messages);
        accounts = List.copyOf(accounts);
    }

    @Override
    public String toString() {
        return "ProviderAccounts[accounts=" + accounts.size() + "]";
    }
}
