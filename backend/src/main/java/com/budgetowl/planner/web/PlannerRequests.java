package com.budgetowl.planner.web;

import com.budgetowl.planner.domain.ChangeKind;
import com.budgetowl.planner.domain.Scenario;
import com.budgetowl.planner.domain.TargetType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/** The planner's request bodies. Unknown fields are refused by the application's mapper. */
public final class PlannerRequests {

    private PlannerRequests() {}

    /**
     * @param copyOf another scenario of the household whose changes the new one starts with;
     *     without it the scenario is the real plan
     */
    public record CreateScenarioRequest(
            @NotBlank @Size(max = Scenario.NAME_MAX_LENGTH) String name, UUID copyOf) {

        @Override
        public String toString() {
            return "CreateScenarioRequest[redacted]";
        }
    }

    public record RenameScenarioRequest(
            @NotBlank @Size(max = Scenario.NAME_MAX_LENGTH) String name, @NotNull Long version) {

        @Override
        public String toString() {
            return "RenameScenarioRequest[redacted]";
        }
    }

    /**
     * @param targetId the real item an edit or removal names; absent for an add, which the server
     *     gives an id to, and for the debt plan
     * @param payload what the change sets, in the planner's shape for that kind of change, with
     *     amounts as strings
     */
    public record CreateChangeRequest(
            @NotNull ChangeKind kind,
            @NotNull TargetType targetType,
            UUID targetId,
            @NotNull JsonNode payload) {

        @Override
        public String toString() {
            return "CreateChangeRequest[kind=" + kind + ", targetType=" + targetType + "]";
        }
    }

    /**
     * @param targetVersion the real item's version the confirmation showed; required for an edit or
     *     a removal, ignored for an add
     * @param today the client's date, for a write the real plan dates by today
     */
    public record ApplyChangeRequest(Long targetVersion, java.time.LocalDate today) {}

    public record ReplaceChangeRequest(@NotNull JsonNode payload) {

        @Override
        public String toString() {
            return "ReplaceChangeRequest[redacted]";
        }
    }
}
