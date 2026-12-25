package com.budgetowl.bank.domain;

/** Why a loan link's last sync did not record the bank's balance (rule 32b). */
public enum LoanLinkFlag {
    /** The bank's answer did not include the account, or gave no balance for it. */
    MISSING,
    CURRENCY_MISMATCH,
    /**
     * Recording the balance failed or was not allowed (the debt now takes its balance from a card,
     * was archived, or its row was busy past the lock timeout): nothing of this sync was kept.
     */
    NOT_RECORDED
}
