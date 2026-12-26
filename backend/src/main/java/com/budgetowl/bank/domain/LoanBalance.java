package com.budgetowl.bank.domain;

import com.budgetowl.common.Money;
import java.util.Objects;

/**
 * What a bank says is owed on a loan (rule 32b).
 *
 * <p>Banks disagree on the sign: SimpleFIN's protocol gives a liability's balance as negative (what
 * the account holds), and some banks send what is owed as a positive figure. Either way the debt
 * owes the size of it, so the sign is dropped. A loan the bank shows at zero is paid off.
 */
public final class LoanBalance {

    private LoanBalance() {}

    /** The amount owed, never negative, in the bank's currency. */
    public static Money owed(Money bankBalance) {
        Objects.requireNonNull(bankBalance, "bankBalance");
        return bankBalance.isNegative() ? bankBalance.negated() : bankBalance;
    }
}
