package com.budgetowl.asset.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.account.domain.AccountType;
import com.budgetowl.asset.service.NetWorthRules.AccountItem;
import com.budgetowl.asset.service.NetWorthRules.DebtItem;
import com.budgetowl.common.Money;
import com.budgetowl.debt.domain.DebtType;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** What a debt held at an account counts for in net worth (#176, G6). */
class NetWorthRulesTest {

    private static final Currency GBP = Currency.getInstance("GBP");

    private static final UUID CHECKING = UUID.fromString("00000000-0000-4000-8000-0000000000c1");
    private static final UUID CARD = UUID.fromString("00000000-0000-4000-8000-0000000000c2");

    private static final List<AccountItem> ACCOUNTS =
            List.of(
                    new AccountItem(CHECKING, "Checking", AccountType.CHECKING, money("5000")),
                    new AccountItem(CARD, "Visa", AccountType.CREDIT_CARD, money("-300")));

    @Test
    void a_debt_held_at_checking_is_still_owed() {
        DebtItem mortgage = debt("Mortgage", DebtType.MORTGAGE, CHECKING, "200000");

        NetWorthRules.Counted counted =
                NetWorthRules.count(GBP, List.of(), ACCOUNTS, List.of(mortgage));

        assertThat(counted.debts().amount()).isEqualByComparingTo("200000");
        assertThat(counted.netWorth().amount()).isEqualByComparingTo("-195300");
    }

    @Test
    void a_debt_held_at_a_card_is_counted_once_through_the_card() {
        DebtItem visa = debt("Visa", DebtType.CREDIT_CARD, CARD, "300");

        NetWorthRules.Counted counted =
                NetWorthRules.count(GBP, List.of(), ACCOUNTS, List.of(visa));

        assertThat(counted.debts().amount()).isEqualByComparingTo("0");
        assertThat(counted.netWorth().amount()).isEqualByComparingTo("4700");
    }

    private static DebtItem debt(String name, DebtType type, UUID accountId, String balance) {
        return new DebtItem(UUID.randomUUID(), name, type, accountId, false, money(balance));
    }

    private static Money money(String amount) {
        return Money.of(new java.math.BigDecimal(amount), GBP);
    }
}
