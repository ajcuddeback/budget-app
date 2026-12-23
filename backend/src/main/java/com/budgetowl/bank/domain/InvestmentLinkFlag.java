package com.budgetowl.bank.domain;

/** Why an investment link's last sync did not record the bank's value (rule 32a). */
public enum InvestmentLinkFlag {
    /** The bank's answer did not include the account. */
    MISSING,
    CURRENCY_MISMATCH,
    /** A balance below zero is not a market value an asset can hold. */
    NEGATIVE_BALANCE
}
