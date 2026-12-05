package com.budgetowl.asset.persistence;

import com.budgetowl.asset.domain.MetalEntryKind;
import com.budgetowl.asset.domain.MetalMovements.Movement;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Four columns of an entry: all a past day's quantity needs. */
public record MetalMovementRow(
        UUID assetId, LocalDate date, MetalEntryKind kind, BigDecimal quantity) {

    public Movement movement() {
        return new Movement(date, kind.signed(quantity));
    }

    @Override
    public String toString() {
        return "MetalMovementRow[assetId=" + assetId + "]";
    }
}
