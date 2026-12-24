package com.budgetowl.instance.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Closing prices refused against a reference that may be wrong (ADR-0071): a typed or bank price
 * standing in for a ticker's first price, or the latest stored one after a gap. Kept so the feed
 * can show the reference was the mistake: three that agree, on three days, override it. Instance
 * data with no household; nothing here values anything.
 */
@Component
public class SecurityPriceCandidates {

    private final JdbcTemplate jdbc;

    public SecurityPriceCandidates(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Keeps one refused price for its day; a later one the same day replaces it. */
    public void keep(String symbol, LocalDate day, BigDecimal price, Instant fetchedAt) {
        jdbc.update(
                """
                INSERT INTO security_price_candidates (symbol, price_day, price, fetched_at)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (symbol, price_day)
                DO UPDATE SET price = EXCLUDED.price, fetched_at = EXCLUDED.fetched_at
                """,
                symbol,
                day,
                price,
                OffsetDateTime.ofInstant(fetchedAt, ZoneOffset.UTC));
    }

    /** The refused prices dated {@code since} or later, newest day first. */
    public List<BigDecimal> since(String symbol, LocalDate since) {
        return jdbc.queryForList(
                "SELECT price FROM security_price_candidates WHERE symbol = ? AND price_day >= ?"
                        + " ORDER BY price_day DESC",
                BigDecimal.class,
                symbol,
                since);
    }

    /** Forgets them, once a price for the ticker is stored. */
    public void forget(String symbol) {
        jdbc.update("DELETE FROM security_price_candidates WHERE symbol = ?", symbol);
    }
}
