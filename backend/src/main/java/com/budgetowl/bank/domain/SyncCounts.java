package com.budgetowl.bank.domain;

/** What one sync did. Counts only: nothing here says what any row was. */
public record SyncCounts(int written, int skipped, int held, int rejected) {

    public static final SyncCounts NONE = new SyncCounts(0, 0, 0, 0);

    public SyncCounts plus(SyncCounts other) {
        return new SyncCounts(
                written + other.written,
                skipped + other.skipped,
                held + other.held,
                rejected + other.rejected);
    }
}
