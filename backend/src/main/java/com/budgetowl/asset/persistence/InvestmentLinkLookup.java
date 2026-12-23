package com.budgetowl.asset.persistence;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Which of a household's investments a bank connection values (V75, rule 32a). Read here, by the
 * asset side, without depending on the bank package that owns the links: the question is only "is
 * this one valued by its bank?", and the answer decides whether it may follow its holdings.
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

    /** The household's investments that a bank values. */
    public Set<UUID> linked(UUID householdId) {
        List<UUID> found =
                jdbc.queryForList(
                        "SELECT asset_id FROM bank_investment_links WHERE household_id = ?",
                        UUID.class,
                        householdId);
        return new HashSet<>(found);
    }
}
