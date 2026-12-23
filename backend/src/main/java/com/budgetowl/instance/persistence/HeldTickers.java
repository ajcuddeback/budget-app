package com.budgetowl.instance.persistence;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Which tickers the price feed may ask about (ADR-0071): those held today, by any household, in a
 * USD investment valued from its holdings. The feed's only question of household data, and it reads
 * the tickers alone: no household, quantity or name leaves this query.
 */
@Component
public class HeldTickers {

    private final JdbcTemplate jdbc;

    public HeldTickers(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Distinct tickers, in a stable order, at most {@code limit}. */
    public List<String> forFeed(int limit) {
        return jdbc.queryForList(
                """
                SELECT DISTINCT p.symbol FROM investment_positions p
                  JOIN assets a ON a.id = p.asset_id AND a.household_id = p.household_id
                 WHERE p.symbol IS NOT NULL
                   AND p.quantity > 0
                   AND a.kind = 'INVESTMENT'
                   AND a.valuation = 'HOLDINGS'
                   AND a.currency = 'USD'
                   AND a.sold_on IS NULL
                 ORDER BY p.symbol
                 LIMIT ?
                """,
                String.class,
                limit);
    }
}
