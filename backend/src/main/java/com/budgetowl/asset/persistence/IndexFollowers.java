package com.budgetowl.asset.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Which homes follow the house price index, in every household (ADR-0072): what the monthly refresh
 * walks. <b>The one read of assets without a household</b>, so it is not on a repository: it reads
 * ids alone, and the refresh then takes each home by {@link
 * AssetRepository#findByIdAndHouseholdIdForUpdate} with the household found here, as the bank sync
 * does.
 */
@Component
public class IndexFollowers {

    private final JdbcTemplate jdbc;

    public IndexFollowers(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** A home that follows the index, and its household. */
    public record Follower(UUID householdId, UUID assetId) {}

    /** Every unsold home that follows the index, in a stable order. */
    public List<Follower> all() {
        return jdbc.query(
                """
                SELECT household_id, id FROM assets
                 WHERE estimate = 'HOUSE_PRICE_INDEX' AND sold_on IS NULL
                 ORDER BY household_id, id
                """,
                (row, n) ->
                        new Follower(
                                row.getObject("household_id", UUID.class),
                                row.getObject("id", UUID.class)));
    }
}
