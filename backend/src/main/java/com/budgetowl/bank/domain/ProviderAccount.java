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
 * @param holdings a brokerage's holdings (#99, rule 32a): empty when the account carried no {@code
 *     holdings} list at all, which is not the same as an empty list
 * @param holdingsSkipped holdings in the list that could not be read, and were left out
 * @param pending rows the bank still marks pending (rule 18d), checked as posted rows are: shown
 *     outside the ledger, never written to it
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
        boolean tooManyRows,
        Optional<List<ProviderHolding>> holdings,
        int holdingsSkipped,
        List<ProviderTransaction> pending) {

    public ProviderAccount {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(bankName, "bankName");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(currency, "currency");
        Objects.requireNonNull(balance, "balance");
        Objects.requireNonNull(balanceAt, "balanceAt");
        transactions = List.copyOf(transactions);
        rejected = List.copyOf(rejected);
        holdings = Objects.requireNonNull(holdings, "holdings").map(List::copyOf);
        pending = List.copyOf(pending);
    }

    /** An account with no pending rows. */
    public ProviderAccount(
            String id,
            String bankName,
            String name,
            Optional<Currency> currency,
            Optional<Money> balance,
            Optional<Instant> balanceAt,
            List<ProviderTransaction> transactions,
            List<RejectedRow> rejected,
            boolean tooManyRows,
            Optional<List<ProviderHolding>> holdings,
            int holdingsSkipped) {
        this(
                id,
                bankName,
                name,
                currency,
                balance,
                balanceAt,
                transactions,
                rejected,
                tooManyRows,
                holdings,
                holdingsSkipped,
                List.of());
    }

    /** An account with no holdings list: what every bank account is. */
    public ProviderAccount(
            String id,
            String bankName,
            String name,
            Optional<Currency> currency,
            Optional<Money> balance,
            Optional<Instant> balanceAt,
            List<ProviderTransaction> transactions,
            List<RejectedRow> rejected,
            boolean tooManyRows) {
        this(
                id,
                bankName,
                name,
                currency,
                balance,
                balanceAt,
                transactions,
                rejected,
                tooManyRows,
                Optional.empty(),
                0,
                List.of());
    }

    public boolean isSyncable() {
        return currency.isPresent();
    }

    @Override
    public String toString() {
        return "ProviderAccount[redacted]";
    }
}
