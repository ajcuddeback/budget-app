package com.budgetowl.planner.service;

import com.budgetowl.common.NotFoundException;
import com.budgetowl.envelope.service.EnvelopeService;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.period.service.PeriodSummaryService;
import com.budgetowl.period.service.PlanInputs;
import com.budgetowl.planner.domain.Scenario;
import com.budgetowl.planner.domain.ScenarioChange;
import com.budgetowl.planner.domain.TargetType;
import com.budgetowl.planner.persistence.ScenarioChangeRepository;
import com.budgetowl.planner.persistence.ScenarioRepository;
import com.budgetowl.planner.service.ChangePayloads.Payload;
import jakarta.validation.Validator;
import java.time.Clock;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Reads a scenario for the planner's services: the rows, each payload bound again, and the plan the
 * changes make. Every lookup names the caller's household (ADR-0008, ADR-0017); an id that is not
 * the household's is the same {@code 404} as one that does not exist.
 *
 * <p>Not transactional itself: the planner's services call it from inside their own transaction.
 */
@Component
class ScenarioReader {

    private final MembershipService memberships;
    private final ScenarioRepository scenarios;
    private final ScenarioChangeRepository changes;
    private final PeriodSummaryService summaries;
    private final EnvelopeService envelopes;
    private final Validator validator;
    private final Clock clock;

    ScenarioReader(
            MembershipService memberships,
            ScenarioRepository scenarios,
            ScenarioChangeRepository changes,
            PeriodSummaryService summaries,
            EnvelopeService envelopes,
            Validator validator,
            Clock clock) {
        this.memberships = memberships;
        this.scenarios = scenarios;
        this.changes = changes;
        this.summaries = summaries;
        this.envelopes = envelopes;
        this.validator = validator;
        this.clock = clock;
    }

    /** A scenario and its changes. */
    record Loaded(HouseholdMember membership, Scenario scenario, List<ScenarioChange> changes) {}

    Loaded load(HouseholdMember membership, UUID scenarioId, boolean lock) {
        UUID householdId = membership.household().id();
        Scenario scenario =
                (lock
                                ? scenarios.findByIdAndHouseholdIdForUpdate(scenarioId, householdId)
                                : scenarios.findByIdAndHouseholdId(scenarioId, householdId))
                        .orElseThrow(() -> new NotFoundException("no such scenario"));
        return new Loaded(
                membership, scenario, changes.findAllForScenario(householdId, scenario.id()));
    }

    /** Each change's payload, bound and validated now; empty where it no longer reads. */
    Map<UUID, Optional<Payload>> payloads(List<ScenarioChange> found) {
        Map<UUID, Optional<Payload>> bound = new HashMap<>();
        for (ScenarioChange change : found) {
            bound.put(
                    change.id(),
                    ChangePayloads.tryRead(
                            change.targetType(), change.kind(), change.payload(), validator));
        }
        return bound;
    }

    /** The plan for {@code month} as it is, loaded once for the caller's household. */
    PlanInputs real(UUID actorId, YearMonth month) {
        return summaries.load(actorId, month);
    }

    /** The changes laid over {@code real}. */
    ScenarioOverlay.Result overlay(
            UUID actorId, HouseholdMember membership, PlanInputs real, List<ScenarioChange> found) {
        Set<UUID> envelopeIds = new HashSet<>();
        for (ScenarioChange change : found) {
            if (change.targetType() == TargetType.ENVELOPE) {
                envelopeIds.add(change.targetId());
            }
        }
        Map<UUID, Long> versions = new HashMap<>();
        envelopes
                .targetsOf(actorId, envelopeIds)
                .forEach((id, target) -> versions.put(id, target.version()));
        return ScenarioOverlay.apply(
                real, found, payloads(found), versions, membership.household(), clock.instant());
    }

    YearMonth currentMonth() {
        return YearMonth.now(clock);
    }
}
