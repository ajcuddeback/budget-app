package com.budgetowl.transaction.service;

import java.time.LocalDate;
import java.util.UUID;

/**
 * What to narrow the ledger by. Every field is optional; all null is "everything, newest first".
 *
 * @param uncategorisedOnly the one filter that is not simply a value: a null {@code categoryId}
 *     already means "any category", so "has no category" needs its own flag. It is also the filter
 *     a person actually acts on — the work queue that turns a pile of transactions into a budget
 * @param tagId only the rows carrying this tag (#96)
 * @param search matched case-insensitively against the note and the payee's name
 * @param source only the rows the bank sent, or only the rest; null for both (0.9.0)
 * @param payeeId only this payee's rows, which the caller has checked is the household's (0.9.0)
 * @param newFromBankOnly only the rows a bank sync wrote since the caller last looked (#184,
 *     bank-connections.md rule 33d)
 */
public record LedgerFilter(
        UUID accountId,
        UUID categoryId,
        boolean uncategorisedOnly,
        UUID tagId,
        LocalDate from,
        LocalDate to,
        String search,
        LedgerSource source,
        UUID payeeId,
        boolean newFromBankOnly) {

    /** Before 0.8.2 and 0.9.0: no source, payee or New filter. */
    public LedgerFilter(
            UUID accountId,
            UUID categoryId,
            boolean uncategorisedOnly,
            UUID tagId,
            LocalDate from,
            LocalDate to,
            String search) {
        this(accountId, categoryId, uncategorisedOnly, tagId, from, to, search, null, null, false);
    }

    /**
     * The open lower and upper bounds, used when the caller named no date range.
     *
     * <p>Real dates rather than nulls because the query cannot take a null date bound at all —
     * {@code TransactionRepository}'s class note has the reason. They are far outside any range a
     * household will record, and well inside what a PostgreSQL {@code date} can hold.
     */
    public static final LocalDate EARLIEST = LocalDate.of(1, 1, 1);

    public static final LocalDate LATEST = LocalDate.of(9999, 12, 31);

    public static LedgerFilter everything() {
        return new LedgerFilter(null, null, false, null, null, null, null);
    }

    /** The work queue alone: "Needs a category", over every account and date. */
    public static LedgerFilter uncategorised() {
        return new LedgerFilter(null, null, true, null, null, null, null);
    }

    /** True when only the bank's rows are wanted. */
    public boolean bankOnly() {
        return source == LedgerSource.BANK;
    }

    /** True when only the rows the bank did not send are wanted. */
    public boolean handOnly() {
        return source == LedgerSource.HAND;
    }

    /** The lower bound to query with: what the caller asked for, or the open bound. */
    public LocalDate fromOrEarliest() {
        return from == null ? EARLIEST : from;
    }

    public LocalDate toOrLatest() {
        return to == null ? LATEST : to;
    }
}
