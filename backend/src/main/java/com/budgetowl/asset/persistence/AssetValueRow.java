package com.budgetowl.asset.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * What the value history reads of an entry (#102): no entity, so a read of many entries loads four
 * columns each and nothing is tracked.
 */
public record AssetValueRow(UUID assetId, LocalDate day, BigDecimal value, Instant createdAt) {

    @Override
    public String toString() {
        return "AssetValueRow[assetId=" + assetId + "]";
    }
}
