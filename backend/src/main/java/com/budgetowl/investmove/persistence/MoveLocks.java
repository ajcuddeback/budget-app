package com.budgetowl.investmove.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The investment's row lock, taken without waiting (#161).
 *
 * <p>A member's move takes the investment, then the account, then the row (ADR-0079), the order a
 * sale already uses. A bank sync or an import already holds its accounts when its rules file rows,
 * so waiting there for an investment a member holds would take the two in the other order. {@code
 * SKIP LOCKED} never waits: a sync that cannot have the investment at once leaves that row for a
 * person, as if no rule had named it, and nothing can deadlock.
 */
@Component
public class MoveLocks {

    private final JdbcTemplate jdbc;

    public MoveLocks(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Whether this household's investment is now held by the caller's database transaction. */
    public boolean tryLockInvestment(UUID householdId, UUID assetId) {
        List<UUID> held =
                jdbc.queryForList(
                        "SELECT id FROM assets WHERE id = ? AND household_id = ?"
                                + " AND kind = 'INVESTMENT' FOR UPDATE SKIP LOCKED",
                        UUID.class,
                        assetId,
                        householdId);
        return !held.isEmpty();
    }
}
