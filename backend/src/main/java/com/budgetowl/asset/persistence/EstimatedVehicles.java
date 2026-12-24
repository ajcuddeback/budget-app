package com.budgetowl.asset.persistence;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Which vehicles the estimate job keeps on their curve (#151): every one, in any household, whose
 * {@code estimate} is {@code DEPRECIATION}. The job's only question across households, and it reads
 * ids alone; each asset is then loaded by {@code (id, householdId)}, as everywhere.
 */
@Component
public class EstimatedVehicles {

    /** An asset and its household, nothing else. */
    public record Ref(UUID assetId, UUID householdId) {}

    private final JdbcTemplate jdbc;

    public EstimatedVehicles(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** In a stable order, at most {@code limit}. */
    public List<Ref> forJob(int limit) {
        return jdbc.query(
                """
                SELECT id, household_id FROM assets
                 WHERE estimate = 'DEPRECIATION' AND kind = 'VEHICLE'
                 ORDER BY id
                 LIMIT ?
                """,
                (row, index) ->
                        new Ref(
                                row.getObject("id", UUID.class),
                                row.getObject("household_id", UUID.class)),
                limit);
    }
}
