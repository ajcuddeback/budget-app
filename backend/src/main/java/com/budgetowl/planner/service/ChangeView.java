package com.budgetowl.planner.service;

import com.budgetowl.planner.domain.ChangeKind;
import com.budgetowl.planner.domain.TargetType;
import java.time.Instant;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/**
 * One change as the planner shows it.
 *
 * @param targetId the real item's id, or for an {@code ADD} the id the item has in the scenario;
 *     null for the debt plan
 * @param targetName what the item was called when the change was made
 * @param payload what the change sets, in the planner's request shape: amounts are strings
 */
public record ChangeView(
        UUID id,
        int seq,
        ChangeKind kind,
        TargetType targetType,
        UUID targetId,
        String targetName,
        ChangeStatus status,
        JsonNode payload,
        Instant createdAt) {

    /** Redacted: the name and the payload are the household's plan. */
    @Override
    public String toString() {
        return "ChangeView[id=" + id + ", kind=" + kind + ", targetType=" + targetType + "]";
    }
}
