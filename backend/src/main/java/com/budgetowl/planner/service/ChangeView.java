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
 * @param debtRemoved for the removal of a bill that pays a debt: the debt whose minimum goes with
 *     it in the scenario, and stays in the real plan. Null otherwise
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
        Instant createdAt,
        DebtRemoved debtRemoved) {

    /** The debt a removed bill pays. */
    public record DebtRemoved(UUID debtId, String debtName) {

        @Override
        public String toString() {
            return "DebtRemoved[debtId=" + debtId + "]";
        }
    }

    public ChangeView(
            UUID id,
            int seq,
            ChangeKind kind,
            TargetType targetType,
            UUID targetId,
            String targetName,
            ChangeStatus status,
            JsonNode payload,
            Instant createdAt) {
        this(id, seq, kind, targetType, targetId, targetName, status, payload, createdAt, null);
    }

    /** Redacted: the name and the payload are the household's plan. */
    @Override
    public String toString() {
        return "ChangeView[id=" + id + ", kind=" + kind + ", targetType=" + targetType + "]";
    }
}
