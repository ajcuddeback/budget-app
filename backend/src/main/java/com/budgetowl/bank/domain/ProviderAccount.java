package com.budgetowl.bank.domain;

import com.budgetowl.common.Money;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One account at the provider.
 *
 * @param currency empty for anything that is not an ISO 4217 currency: the account cannot be
 *     synced, and carries no balance and no rows (rule 7)
 * @param balance empty when the provider's figure or its date could not be read
 * @param tooManyRows the answer held more rows than one link may bring, so none are kept (18c)
 */
public record ProviderAccount(
        String id,
        String bankName,
        String name,
        Optional<Currency> currency,
        Optional<Money> balance,
        Optional<Instant> balanceAt,
        List<ProviderTransaction> transactions,
        List<RejectedRow> rejected,
        boolean tooManyRows) {

    public ProviderAccount {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(bankName, "bankName");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(currency, "currency");
        Objects.requireNonNull(balance, "balance");
        Objects.requireNonNull(balanceAt, "balanceAt");
        transactions = List.copyOf(transactions);
        rejected = List.copyOf(rejected);
    }

    public boolean isSyncable() {
        return currency.isPresent();
    }

    @Override
    public String toString() {
        return "ProviderAccount[redacted]";
    }
}
