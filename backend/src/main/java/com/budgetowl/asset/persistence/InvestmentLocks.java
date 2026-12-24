package com.budgetowl.asset.persistence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * A bound on how long a bank sync waits for an investment's rows (#99). Within the transaction it
 * is called in, any lock wait longer than {@link #SYNC_WAIT} fails instead of waiting: a sync then
 * skips the investment and counts it, rather than hang behind a member's write.
 */
@Component
public class InvestmentLocks {

    /** As Postgres reads it. A member's write holds an investment's row for milliseconds. */
    static final String SYNC_WAIT = "2s";

    private final JdbcTemplate jdbc;

    public InvestmentLocks(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** {@code SET LOCAL}: it ends with the current transaction, and touches no other. */
    public void waitBrieflyInThisTransaction() {
        jdbc.execute("SET LOCAL lock_timeout = '" + SYNC_WAIT + "'");
    }
}
