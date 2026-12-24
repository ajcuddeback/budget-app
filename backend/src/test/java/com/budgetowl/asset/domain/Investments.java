package com.budgetowl.asset.domain;

import com.budgetowl.domain.Ids;
import com.budgetowl.household.domain.Household;
import java.util.Currency;
import java.util.UUID;

/** Saved investments and positions with fixed ids, for the position, entry and price tests. */
final class Investments {

    static final Currency USD = Currency.getInstance("USD");
    static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    static final UUID INVESTMENT = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    static final UUID POSITION = UUID.fromString("00000000-0000-0000-0000-00000000000c");

    private Investments() {}

    static Asset anInvestment() {
        return Ids.withId(
                Asset.of(
                        Ids.withId(Household.named("Rivera Household", USD), HOUSEHOLD),
                        "Brokerage",
                        AssetKind.INVESTMENT,
                        USD),
                INVESTMENT);
    }

    static InvestmentPosition aSavedPosition(String symbol) {
        return Ids.withId(
                InvestmentPosition.of(anInvestment(), symbol, SecurityType.STOCK), POSITION);
    }

    static InvestmentPosition aSavedCashLine() {
        return Ids.withId(InvestmentPosition.cash(anInvestment()), POSITION);
    }
}
