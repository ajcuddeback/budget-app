package com.budgetowl.planner.service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A scenario as the planner shows it.
 *
 * @param createdBy the member who made it, or null once they have been removed
 * @param changeCount how many changes it holds
 * @param needsLookCount how many of them are not {@code APPLIES}: changed since, gone, or
 *     unreadable
 * @param changes the changes in the order they were made; empty in a list
 */
public record ScenarioView(
        UUID id,
        String name,
        UUID createdBy,
        int changeCount,
        int needsLookCount,
        Instant createdAt,
        Instant updatedAt,
        long version,
        List<ChangeView> changes) {

    public ScenarioView {
        changes = List.copyOf(changes);
    }

    /** Redacted: a scenario's name is the household's own words. */
    @Override
    public String toString() {
        return "ScenarioView[id=" + id + "]";
    }
}
