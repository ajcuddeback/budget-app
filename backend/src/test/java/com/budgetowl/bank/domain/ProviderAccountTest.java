package com.budgetowl.bank.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.common.Money;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ProviderAccountTest {

    private static final Currency USD = Currency.getInstance("USD");

    private static ProviderAccount aBankAccount(Optional<Currency> currency) {
        return new ProviderAccount(
                "ACT-1",
                "First Bank",
                "Checking",
                currency,
                Optional.of(Money.of("1234.56", "USD")),
                Optional.of(Instant.parse("2026-03-10T12:00:00Z")),
                List.of(),
                List.of(),
                false);
    }

    @Test
    void anAccountInACurrencyCanBeSynced() {
        assertThat(aBankAccount(Optional.of(USD)).isSyncable()).isTrue();
    }

    @Test
    void anAccountWithNoCurrencyCannotBeSynced() {
        assertThat(aBankAccount(Optional.empty()).isSyncable()).isFalse();
    }

    @Test
    void aBankAccountCarriesNoHoldingsList() {
        ProviderAccount account = aBankAccount(Optional.of(USD));

        assertThat(account.holdings()).isEmpty();
        assertThat(account.holdingsSkipped()).isZero();
    }

    @Test
    void toStringNeverShowsTheNamesOrBalance() {
        assertThat(aBankAccount(Optional.of(USD))).hasToString("ProviderAccount[redacted]");
    }
}
