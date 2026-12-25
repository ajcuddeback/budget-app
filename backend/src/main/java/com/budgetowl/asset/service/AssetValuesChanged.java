package com.budgetowl.asset.service;

import java.util.UUID;

/**
 * A typed value of an asset was added, replaced or deleted, inside the writer's transaction and
 * with the asset's row lock held. Money moved to an investment builds its value entries on the
 * typed ones before them (#161, ADR-0079), so they are worked out again from this.
 */
public record AssetValuesChanged(UUID householdId, UUID assetId) {}
