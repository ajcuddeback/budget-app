package com.budgetowl.admin.domain;

/**
 * The tables whose row counts System health shows, and the only ones it counts.
 *
 * <p>A fixed list, so each count is a whole statement written here and never anything a request
 * carries (docs/features/system-health.md). These are the tables that grow without anybody deciding
 * they should: the ledger, the plan's payment records, the history caches, the price readings, and
 * the two kinds of sign-in. A count is a storage figure, not a view of anybody's money: no amount,
 * no name, no household (ADR-0070).
 */
public enum CountedTable {
    TRANSACTIONS("SELECT count(*) FROM transactions"),
    DEBT_PAYMENTS("SELECT count(*) FROM debt_payments"),
    NET_WORTH_POINTS("SELECT count(*) FROM net_worth_points"),
    METAL_PRICE_READINGS("SELECT count(*) FROM metal_price_readings"),
    WEB_SESSIONS("SELECT count(*) FROM spring_session"),
    PHONE_SIGN_INS("SELECT count(*) FROM auth_tokens");

    private final String countStatement;

    CountedTable(String countStatement) {
        this.countStatement = countStatement;
    }

    /** The whole statement, a literal of this enum: nothing is built from input. */
    public String countStatement() {
        return countStatement;
    }
}
