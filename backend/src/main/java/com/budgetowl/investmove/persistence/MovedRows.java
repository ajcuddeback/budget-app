package com.budgetowl.investmove.persistence;

/**
 * The one predicate every sum of the ledger uses to leave out money moved to or from an investment
 * (#161, ADR-0079), as it leaves out a transfer leg. Written once so no total can disagree with
 * another about which rows are filed.
 *
 * <p>For a query whose row is {@code t} and which binds {@code :householdId}. The native form is
 * for a query on {@code transactions t}; it reads the household from the row itself.
 */
public final class MovedRows {

    private MovedRows() {}

    /** JPQL: the row is not money moved. */
    public static final String NOT_MOVED =
            """
             not exists (select 1 from InvestmentMove v
                         where v.householdId = :householdId and v.transactionId = t.id)
            """;

    /** SQL: the row is not money moved. */
    public static final String NOT_MOVED_SQL =
            """
             NOT EXISTS (SELECT 1 FROM investment_moves v
                          WHERE v.household_id = t.household_id AND v.transaction_id = t.id)
            """;
}
