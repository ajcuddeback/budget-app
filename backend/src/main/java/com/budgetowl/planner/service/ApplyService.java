package com.budgetowl.planner.service;

import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.planner.domain.ChangeKind;
import com.budgetowl.planner.domain.Scenario;
import com.budgetowl.planner.domain.ScenarioChange;
import com.budgetowl.planner.domain.TargetType;
import com.budgetowl.planner.persistence.ScenarioChangeRepository;
import com.budgetowl.planner.persistence.ScenarioRepository;
import com.budgetowl.planner.service.ChangePayloads.Payload;
import jakarta.validation.Validator;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies one change of a scenario to the real plan (ADR-0061, docs/features/planner.md).
 *
 * <p><b>One change per request, each confirmed, and never a bulk form.</b> The write is the real
 * write method's, called with the caller's own identity, so a {@code VIEWER} is refused twice (here
 * and by the live service) and every live rule and {@code 409} applies. The request carries the
 * real item's version the confirmation showed: a different one is {@code stale-version} and nothing
 * is written.
 *
 * <p>The change is deleted in the same transaction as the live write, under a lock on the
 * scenario's row, so a retry or a double tap finds no change ({@code 404}) and cannot write twice.
 * A payload is bound and validated again here: it is not trusted because it was valid once.
 *
 * <p>No scenario name, item name, amount or payload is logged.
 */
@Service
public class ApplyService {

    private static final Logger log = LoggerFactory.getLogger(ApplyService.class);

    private final MembershipService memberships;
    private final ScenarioReader reader;
    private final ScenarioRepository scenarios;
    private final ScenarioChangeRepository changes;
    private final LiveWrites live;
    private final PlannerService planner;
    private final Validator validator;

    public ApplyService(
            MembershipService memberships,
            ScenarioReader reader,
            ScenarioRepository scenarios,
            ScenarioChangeRepository changes,
            LiveWrites live,
            PlannerService planner,
            Validator validator) {
        this.memberships = memberships;
        this.reader = reader;
        this.scenarios = scenarios;
        this.changes = changes;
        this.live = live;
        this.planner = planner;
        this.validator = validator;
    }

    /**
     * What was applied: the real item it made or changed, and the scenario now.
     *
     * @param targetId the real item's id; null for the debt plan
     */
    public record Applied(
            ChangeKind kind, TargetType targetType, UUID targetId, ScenarioView scenario) {}

    /**
     * @param targetVersion the real item's version the confirmation showed; required for an edit or
     *     a removal and ignored for an add
     * @param today the client's date, for a write that dates by today; null for the server's
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException if the scenario or the change is not this household's, or the
     *     change was already applied
     * @throws ConflictException {@code stale-version}; or the live write's own {@code 409}, in
     *     which case nothing is written and the change stays
     * @throws InvalidRequestException {@code scenario-change-not-applicable} ({@code 422}) for a
     *     change whose target is gone or whose payload no longer reads
     */
    @Transactional
    public Applied apply(
            UUID actorId, UUID scenarioId, UUID changeId, Long targetVersion, LocalDate today) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        Scenario scenario = reader.load(membership, scenarioId, true).scenario();
        ScenarioChange change =
                changes.findByIdInScenario(householdId, scenario.id(), changeId)
                        .orElseThrow(() -> new NotFoundException("no such change"));

        Optional<Payload> bound =
                ChangePayloads.tryRead(
                        change.targetType(), change.kind(), change.payload(), validator);
        if (bound.isEmpty()) {
            throw notApplicable("the change was made by a newer version and cannot be read");
        }
        long version = 0;
        if (change.kind() != ChangeKind.ADD) {
            version =
                    live.versionOf(actorId, householdId, change.targetType(), change.targetId())
                            .orElseThrow(() -> notApplicable("the real item is gone"));
            if (targetVersion == null) {
                throw new InvalidRequestException(
                        ErrorCode.VALIDATION_FAILED,
                        "send the version the confirmation showed",
                        Map.of("field", "targetVersion"));
            }
            if (targetVersion != version) {
                throw new ConflictException(
                        ErrorCode.STALE_VERSION, "the real item changed since it was shown");
            }
        }

        UUID appliedId =
                live.apply(
                        actorId,
                        change.targetType(),
                        change.targetId(),
                        bound.get(),
                        version,
                        today);
        changes.delete(change);
        scenario.touch();
        scenarios.saveAndFlush(scenario);
        log.info(
                "scenario change applied householdId={} scenarioId={} changeId={} kind={}"
                        + " targetType={} byUserId={}",
                householdId,
                scenario.id(),
                changeId,
                change.kind(),
                change.targetType(),
                actorId);
        return new Applied(
                change.kind(), change.targetType(), appliedId, planner.get(actorId, scenarioId));
    }

    private static InvalidRequestException notApplicable(String detail) {
        return new InvalidRequestException(
                ErrorCode.SCENARIO_CHANGE_NOT_APPLICABLE, detail, Map.of());
    }
}
