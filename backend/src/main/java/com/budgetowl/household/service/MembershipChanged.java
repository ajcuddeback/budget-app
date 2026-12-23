package com.budgetowl.household.service;

import java.util.UUID;

/**
 * A member was removed or their role changed. Published inside that change's transaction, so what
 * follows from it commits or rolls back with it.
 */
public record MembershipChanged(UUID householdId, UUID userId) {}
