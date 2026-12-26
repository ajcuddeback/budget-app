package com.budgetowl.asset.persistence;

import com.budgetowl.common.BankCheck;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Which of a household's investments a bank connection values (V75, rule 32a). Read here, by the
 * asset side, without depending on the bank package that owns the links: the question is only "is
 * this one valued by its bank?", and the answer decides whether it may follow its holdings. Its
 * connection's sync times are read the same way, for the line that says when the bank was last
 * reached (#174).
 */
@Component
public class InvestmentLinkLookup {

    private final JdbcTemplate jdbc;

    public InvestmentLinkLookup(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean isLinked(UUID householdId, UUID assetId) {
        Integer found =
                jdbc.queryForObject(
                        "SELECT count(*) FROM bank_investment_links"
                                + " WHERE household_id = ? AND asset_id = ?",
                        Integer.class,
                        householdId,
                        assetId);
        return found != null && found > 0;
    }

    /**
     * The household's investments that a bank values, each with when its connection last reached
     * the bank and whether it is failing to now (#174). One query.
     */
    public Map<UUID, BankCheck> checks(UUID householdId, Instant now) {
        Map<UUID, BankCheck> found = new HashMap<>();
        jdbc.query(
                """
                SELECT i.asset_id, c.status, c.last_sync_at, c.last_success_at
                  FROM bank_investment_links i
                  JOIN bank_connections c
                    ON c.id = i.connection_id AND c.household_id = i.household_id
                 WHERE i.household_id = ?
                """,
                row -> {
                    found.put(
                            row.getObject("asset_id", UUID.class),
                            BankCheck.of(
                                    row.getString("status"),
                                    instant(row.getTimestamp("last_sync_at")),
                                    instant(row.getTimestamp("last_success_at")),
                                    now));
                },
                householdId);
        return found;
    }

    private static Instant instant(Timestamp at) {
        return at == null ? null : at.toInstant();
    }
}
