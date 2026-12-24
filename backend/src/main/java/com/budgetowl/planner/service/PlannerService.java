package com.budgetowl.planner.service;

import com.budgetowl.bill.service.BillService;
import com.budgetowl.bill.service.BillView;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.debt.service.PayoffPlanService;
import com.budgetowl.envelope.service.EnvelopeService;
import com.budgetowl.goal.service.GoalService;
import com.budgetowl.goal.service.GoalViews.GoalView;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.income.service.IncomeService;
import com.budgetowl.income.service.IncomeView;
import com.budgetowl.period.service.PlanInputs;
import com.budgetowl.planner.domain.ChangeKind;
import com.budgetowl.planner.domain.Scenario;
import com.budgetowl.planner.domain.ScenarioChange;
import com.budgetowl.planner.domain.TargetType;
import com.budgetowl.planner.persistence.ScenarioChangeRepository;
import com.budgetowl.planner.persistence.ScenarioRepository;
import com.budgetowl.planner.service.ChangePayloads.Payload;
import jakarta.validation.Validator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The planner's scenarios and their changes: who may read and write them, and the limits (ADR-0061,
 * docs/features/planner.md).
 *
 * <p>A scenario is shared with the household. Any member reads; a {@code VIEWER} never writes. The
 * household is the caller's verified membership and never a request field, and every lookup names
 * it, so another household's scenario, change or target is a {@code 404}. This service writes
 * nothing to the live plan: that is {@link ApplyService}, through the real write methods.
 *
 * <p>No scenario name, item name, amount or payload is logged. Lines carry ids, {@code kind} and
 * {@code targetType}.
 */
@Service
public class PlannerService {

    /** Scenarios a household may hold. */
    public static final int MAXIMUM_SCENARIOS = 10;

    /** Changes one scenario may hold. */
    public static final int MAXIMUM_CHANGES = 100;

    private static final Logger log = LoggerFactory.getLogger(PlannerService.class);

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final MembershipService memberships;
    private final ScenarioRepository scenarios;
    private final ScenarioChangeRepository changes;
    private final ScenarioReader reader;
    private final BillService bills;
    private final IncomeService income;
    private final EnvelopeService envelopes;
    private final PayoffPlanService plans;
    private final GoalService goals;
    private final Validator validator;
    private final ComparisonRateLimiter limiter;

    public PlannerService(
            MembershipService memberships,
            ScenarioRepository scenarios,
            ScenarioChangeRepository changes,
            ScenarioReader reader,
            BillService bills,
            IncomeService income,
            EnvelopeService envelopes,
            PayoffPlanService plans,
            GoalService goals,
            Validator validator,
            ComparisonRateLimiter limiter) {
        this.memberships = memberships;
        this.scenarios = scenarios;
        this.changes = changes;
        this.reader = reader;
        this.bills = bills;
        this.income = income;
        this.envelopes = envelopes;
        this.plans = plans;
        this.goals = goals;
        this.validator = validator;
        this.limiter = limiter;
    }

    /** What a caller asks to add. */
    public record NewChange(
            ChangeKind kind, TargetType targetType, UUID targetId, JsonNode payload) {

        /** Redacted: the payload is the household's plan. */
        @Override
        public String toString() {
            return "NewChange[kind=" + kind + ", targetType=" + targetType + "]";
        }
    }

    // ------------------------------------------------------------------------------- scenarios

    /**
     * The household's scenarios with how many changes each holds and how many need a look.
     *
     * @throws com.budgetowl.common.ForbiddenException if the caller is not a member. A {@code
     *     VIEWER} may read this
     */
    @Transactional(readOnly = true)
    public List<ScenarioView> list(UUID actorId) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        limiter.requireAllowed(actorId.toString());
        UUID householdId = membership.household().id();
        List<Scenario> found = scenarios.findAllForHousehold(householdId);
        if (found.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<ScenarioChange>> byScenario = new HashMap<>();
        for (ScenarioChange change :
                changes.findAllForScenarios(
                        householdId, found.stream().map(Scenario::id).toList())) {
            byScenario.computeIfAbsent(change.scenarioId(), id -> new ArrayList<>()).add(change);
        }
        PlanInputs real = reader.real(actorId, reader.currentMonth());
        List<ScenarioView> views = new ArrayList<>(found.size());
        for (Scenario scenario : found) {
            List<ScenarioChange> mine = byScenario.getOrDefault(scenario.id(), List.of());
            ScenarioOverlay.Result result = reader.overlay(actorId, membership, real, mine);
            views.add(view(scenario, mine, result, false));
        }
        return List.copyOf(views);
    }

    /**
     * One scenario with its changes and what each comes to now. It loads the whole plan, so it is
     * under the same per-person limit as the comparison.
     */
    @Transactional(readOnly = true)
    public ScenarioView get(UUID actorId, UUID scenarioId) {
        memberships.requireMembership(actorId);
        limiter.requireAllowed(actorId.toString());
        return read(actorId, scenarioId);
    }

    /**
     * The same read for a write's own answer, which is not a read the person asked for. Called
     * <b>after</b> the write has committed, in a read-only transaction of its own.
     */
    @Transactional(readOnly = true)
    public ScenarioView readAfterWrite(UUID actorId, UUID scenarioId) {
        return read(actorId, scenarioId);
    }

    private ScenarioView read(UUID actorId, UUID scenarioId) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        ScenarioReader.Loaded loaded = reader.load(membership, scenarioId, false);
        ScenarioOverlay.Result result =
                reader.overlay(
                        actorId,
                        membership,
                        reader.real(actorId, reader.currentMonth()),
                        loaded.changes());
        return view(loaded.scenario(), loaded.changes(), result, true);
    }

    /**
     * A new scenario. With {@code copyOf} it starts with that scenario's changes; without, it is
     * the real plan.
     *
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws ConflictException {@code scenario-limit-reached}, {@code scenario-name-taken}
     * @throws NotFoundException if {@code copyOf} is not this household's scenario
     */
    @Transactional
    public ScenarioView create(UUID actorId, String name, UUID copyOf) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        scenarios.lockHousehold(householdId);
        if (scenarios.countByHouseholdId(householdId) >= MAXIMUM_SCENARIOS) {
            throw new ConflictException(
                    ErrorCode.SCENARIO_LIMIT_REACHED,
                    "a household is limited to " + MAXIMUM_SCENARIOS + " scenarios");
        }
        List<ScenarioChange> source =
                copyOf == null ? List.of() : reader.load(membership, copyOf, false).changes();
        requireNameFree(householdId, name, new UUID(0, 0));
        Scenario scenario = saveDistinctly(Scenario.of(householdId, name, actorId));
        int seq = 0;
        List<ScenarioChange> copies = new ArrayList<>();
        for (ScenarioChange original : source) {
            copies.add(
                    changes.saveAndFlush(
                            ScenarioChange.of(
                                    householdId,
                                    scenario.id(),
                                    ++seq,
                                    original.kind(),
                                    original.targetType(),
                                    original.targetId(),
                                    original.targetVersion(),
                                    original.targetName(),
                                    original.payload())));
        }
        log.info(
                "scenario created householdId={} scenarioId={} copiedChanges={} byUserId={}",
                householdId,
                scenario.id(),
                copies.size(),
                actorId);
        return read(actorId, scenario.id());
    }

    /**
     * @throws ConflictException {@code stale-version}, {@code scenario-name-taken}
     */
    @Transactional
    public ScenarioView rename(UUID actorId, UUID scenarioId, String name, long version) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Scenario scenario = reader.load(membership, scenarioId, false).scenario();
        if (scenario.version() != version) {
            throw new ConflictException(
                    ErrorCode.STALE_VERSION, "the scenario changed since it was read");
        }
        requireNameFree(membership.household().id(), name, scenario.id());
        scenario.rename(name);
        saveDistinctly(scenario);
        log.info(
                "scenario renamed householdId={} scenarioId={} byUserId={}",
                membership.household().id(),
                scenario.id(),
                actorId);
        return read(actorId, scenarioId);
    }

    /** Deletes the scenario and its changes. Nothing live is touched. */
    @Transactional
    public void delete(UUID actorId, UUID scenarioId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Scenario scenario = reader.load(membership, scenarioId, true).scenario();
        scenarios.delete(scenario);
        log.info(
                "scenario deleted householdId={} scenarioId={} byUserId={}",
                membership.household().id(),
                scenarioId,
                actorId);
    }

    // --------------------------------------------------------------------------------- changes

    /**
     * Adds a change.
     *
     * <p>An edit or a removal names a real item, which has to be this household's (a {@code 404}
     * otherwise, as the live endpoint would answer); an add is given an id by the server, so later
     * reads and applies can refer to it. A scenario changes an item once: a second change to it is
     * {@code scenario-change-exists} naming the first.
     *
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws InvalidRequestException {@code validation-failed} naming {@code payload}, {@code
     *     kind} or {@code targetId}
     * @throws ConflictException {@code scenario-change-limit-reached}, {@code
     *     scenario-change-exists}
     */
    @Transactional
    public ChangeView addChange(UUID actorId, UUID scenarioId, NewChange requested) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        scenarios.lockHousehold(householdId);
        Scenario scenario = reader.load(membership, scenarioId, false).scenario();

        Payload payload = bind(requested.targetType(), requested.kind(), requested.payload());
        if (changes.countInScenario(householdId, scenario.id()) >= MAXIMUM_CHANGES) {
            throw new ConflictException(
                    ErrorCode.SCENARIO_CHANGE_LIMIT_REACHED,
                    "a scenario is limited to " + MAXIMUM_CHANGES + " changes");
        }
        Target target = resolve(actorId, householdId, requested, payload);
        if (requested.kind() != ChangeKind.ADD) {
            Optional<ScenarioChange> existing =
                    requested.targetType().hasId()
                            ? changes.findForTarget(
                                    householdId, scenario.id(), requested.targetType(), target.id())
                            : changes.findPlanChange(householdId, scenario.id());
            existing.ifPresent(
                    change -> {
                        throw new ConflictException(
                                ErrorCode.SCENARIO_CHANGE_EXISTS,
                                "the scenario already changes that item",
                                Map.of("changeId", change.id().toString()));
                    });
        }
        ScenarioChange saved;
        try {
            saved =
                    changes.saveAndFlush(
                            ScenarioChange.of(
                                    householdId,
                                    scenario.id(),
                                    changes.highestSeq(householdId, scenario.id()) + 1,
                                    requested.kind(),
                                    requested.targetType(),
                                    target.id(),
                                    target.version(),
                                    target.name(),
                                    requested.payload().toString()));
        } catch (DataIntegrityViolationException violation) {
            if (mentions(violation, "ux_scenario_changes_")) {
                throw new ConflictException(
                        ErrorCode.SCENARIO_CHANGE_EXISTS, "the scenario already changes that item");
            }
            throw violation;
        }
        scenario.touch();
        scenarios.saveAndFlush(scenario);
        log.info(
                "scenario change added householdId={} scenarioId={} changeId={} kind={}"
                        + " targetType={} byUserId={}",
                householdId,
                scenario.id(),
                saved.id(),
                saved.kind(),
                saved.targetType(),
                actorId);
        return changeView(saved, ChangeStatus.APPLIES);
    }

    /**
     * Replaces what a change sets. The change is re-made against the real item as it is now, so its
     * recorded version moves on and it stops reading as stale.
     */
    @Transactional
    public ChangeView replaceChange(
            UUID actorId, UUID scenarioId, UUID changeId, JsonNode newPayload) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        Scenario scenario = reader.load(membership, scenarioId, true).scenario();
        ScenarioChange change =
                changes.findByIdInScenario(householdId, scenario.id(), changeId)
                        .orElseThrow(() -> new NotFoundException("no such change"));
        JsonNode kept = keepDatedFields(change, newPayload);
        Payload payload = bind(change.targetType(), change.kind(), kept);
        change.replacePayload(kept.toString());
        if (change.kind() != ChangeKind.ADD) {
            Target target =
                    resolve(
                            actorId,
                            householdId,
                            new NewChange(
                                    change.kind(), change.targetType(), change.targetId(), kept),
                            payload);
            change.retarget(target.version(), target.name());
        }
        ScenarioChange saved = changes.saveAndFlush(change);
        scenario.touch();
        scenarios.saveAndFlush(scenario);
        log.info(
                "scenario change replaced householdId={} scenarioId={} changeId={} byUserId={}",
                householdId,
                scenario.id(),
                saved.id(),
                actorId);
        return changeView(saved, ChangeStatus.APPLIES);
    }

    /** Undoes a change in the scenario. The real plan is not touched. */
    @Transactional
    public void deleteChange(UUID actorId, UUID scenarioId, UUID changeId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        Scenario scenario = reader.load(membership, scenarioId, true).scenario();
        ScenarioChange change =
                changes.findByIdInScenario(householdId, scenario.id(), changeId)
                        .orElseThrow(() -> new NotFoundException("no such change"));
        changes.delete(change);
        scenario.touch();
        scenarios.saveAndFlush(scenario);
        log.info(
                "scenario change deleted householdId={} scenarioId={} changeId={} byUserId={}",
                householdId,
                scenario.id(),
                changeId,
                actorId);
    }

    // --------------------------------------------------------------------------------- internals

    /** The dated fields of a bill change that a replacement keeps unless it names them (#85). */
    private static final List<String> BILL_DATED_FIELDS = List.of("effectiveFrom", "endDate");

    /**
     * A bill change's {@code effectiveFrom} and {@code endDate}, carried over from the stored
     * change when the replacement leaves them out (#85). A phone that predates them builds its
     * payload without them, and replacing the change must not quietly drop a date it cannot see:
     * the real bill's {@code endDate} is kept the same way. Only an explicit {@code null} clears
     * one. A date the amount took effect from is kept only beside an amount, which is the only
     * place it means anything.
     */
    private static JsonNode keepDatedFields(ScenarioChange change, JsonNode replacement) {
        if (change.targetType() != TargetType.BILL
                || replacement == null
                || !replacement.isObject()) {
            return replacement;
        }
        JsonNode stored = JSON.readTree(change.payload());
        ObjectNode merged = (ObjectNode) replacement.deepCopy();
        for (String field : BILL_DATED_FIELDS) {
            JsonNode was = stored.get(field);
            boolean meaningful = !"effectiveFrom".equals(field) || merged.has("expectedAmount");
            if (!merged.has(field) && was != null && !was.isNull() && meaningful) {
                merged.set(field, was);
            }
        }
        return merged;
    }

    /** What a change targets, as it is in the real plan now. */
    private record Target(UUID id, Long version, String name) {}

    private Payload bind(TargetType type, ChangeKind kind, JsonNode payload) {
        if (payload == null || !payload.isObject()) {
            throw refuse("payload", "the payload is an object");
        }
        String text = payload.toString();
        if (ScenarioChange.utf8Length(text) > ScenarioChange.MAXIMUM_PAYLOAD_LENGTH) {
            throw refuse("payload", "the payload is too large");
        }
        return ChangePayloads.parseForWrite(type, kind, text, validator);
    }

    /**
     * The real item an edit or removal names, in this household, or the id an added item is given.
     *
     * @throws NotFoundException if the item is not this household's
     */
    private Target resolve(UUID actorId, UUID householdId, NewChange requested, Payload payload) {
        TargetType type = requested.targetType();
        if (requested.kind() == ChangeKind.ADD) {
            if (requested.targetId() != null) {
                throw refuse("targetId", "an added item is given its id by the server");
            }
            return new Target(type.hasId() ? UUID.randomUUID() : null, null, nameIn(payload));
        }
        if (type.hasId() != (requested.targetId() != null)) {
            throw refuse("targetId", type.hasId() ? "name the item" : "the plan has no id");
        }
        return switch (type) {
            case BILL -> {
                BillView bill = bills.get(actorId, requested.targetId(), null);
                yield new Target(bill.id(), bill.version(), bill.name());
            }
            case INCOME -> {
                IncomeView source = income.get(actorId, requested.targetId(), null);
                yield new Target(source.id(), source.version(), source.name());
            }
            case ENVELOPE -> {
                EnvelopeService.EnvelopeTarget envelope =
                        envelopes
                                .targetsOf(actorId, List.of(requested.targetId()))
                                .get(requested.targetId());
                if (envelope == null) {
                    throw new NotFoundException("no such envelope");
                }
                yield new Target(envelope.id(), envelope.version(), envelope.name());
            }
            case DEBT_PLAN ->
                    new Target(
                            null,
                            plans.planOf(householdId).map(plan -> plan.version()).orElse(0L),
                            "");
            case GOAL -> {
                GoalView goal = goals.get(actorId, requested.targetId());
                requireGoalPlanCanBeChanged(actorId, goal, (ChangePayloads.GoalEdit) payload);
                yield new Target(goal.id(), goal.version(), goal.name());
            }
        };
    }

    /**
     * A goal's plan can be changed in a scenario only where it counts: not archived, and in the
     * base currency (the term leaves other currencies out), with an amount at the goal currency's
     * own decimal places, as the real write holds it to.
     */
    private void requireGoalPlanCanBeChanged(
            UUID actorId, GoalView goal, ChangePayloads.GoalEdit edit) {
        if (goal.archived()) {
            throw new ConflictException(
                    ErrorCode.GOAL_ARCHIVED, "an archived goal is not part of the plan");
        }
        if (!goal.currency()
                .equals(memberships.requireMembership(actorId).household().baseCurrency())) {
            throw refuse("targetId", "only a goal in your base currency is part of the plan");
        }
        try {
            GoalService.planAmount(edit.monthlyAmount(), goal.currency());
        } catch (InvalidRequestException tooPrecise) {
            throw refuse("payload", "the amount has too many decimal places for this goal");
        }
    }

    private static String nameIn(Payload payload) {
        return switch (payload) {
            case ChangePayloads.BillAdd add -> add.name().strip();
            case ChangePayloads.IncomeAdd add -> add.name().strip();
            case ChangePayloads.EnvelopeAdd add -> add.name().strip();
            default -> "";
        };
    }

    private void requireNameFree(UUID householdId, String name, UUID exceptId) {
        String trimmed = name == null ? "" : name.strip();
        if (trimmed.isEmpty() || trimmed.length() > Scenario.NAME_MAX_LENGTH) {
            throw refuse("name", "a scenario name is 1 to 80 characters");
        }
        if (scenarios.countNamed(householdId, trimmed, exceptId) > 0) {
            throw new ConflictException(
                    ErrorCode.SCENARIO_NAME_TAKEN, "a scenario with this name already exists");
        }
    }

    private Scenario saveDistinctly(Scenario scenario) {
        try {
            return scenarios.saveAndFlush(scenario);
        } catch (DataIntegrityViolationException violation) {
            if (mentions(violation, "ux_scenarios_household_name")) {
                throw new ConflictException(
                        ErrorCode.SCENARIO_NAME_TAKEN, "a scenario with this name already exists");
            }
            throw violation;
        }
    }

    private ScenarioView view(
            Scenario scenario,
            List<ScenarioChange> held,
            ScenarioOverlay.Result result,
            boolean withChanges) {
        Map<UUID, ScenarioOverlay.Resolved> byId = new HashMap<>();
        for (ScenarioOverlay.Resolved resolved : result.changes()) {
            byId.put(resolved.change().id(), resolved);
        }
        List<ChangeView> views = new ArrayList<>(held.size());
        int needsLook = 0;
        for (ScenarioChange change : held) {
            ScenarioOverlay.Resolved resolved = byId.get(change.id());
            // An empty scenario was not run through the overlay: every change of it is APPLIES.
            ChangeStatus status = resolved == null ? ChangeStatus.APPLIES : resolved.status();
            ScenarioOverlay.DebtRef debt = resolved == null ? null : resolved.debtRemoved();
            if (status != ChangeStatus.APPLIES) {
                needsLook++;
            }
            if (withChanges) {
                views.add(changeView(change, status, debt));
            }
        }
        return new ScenarioView(
                scenario.id(),
                scenario.name(),
                scenario.createdBy(),
                held.size(),
                needsLook,
                scenario.createdAt(),
                scenario.updatedAt(),
                scenario.version(),
                views);
    }

    static ChangeView changeView(ScenarioChange change, ChangeStatus status) {
        return changeView(change, status, null);
    }

    static ChangeView changeView(
            ScenarioChange change, ChangeStatus status, ScenarioOverlay.DebtRef debt) {
        return new ChangeView(
                change.id(),
                change.seq(),
                change.kind(),
                change.targetType(),
                change.targetId(),
                change.targetName(),
                status,
                JSON.readTree(change.payload()),
                change.createdAt(),
                debt == null ? null : new ChangeView.DebtRemoved(debt.id(), debt.name()));
    }

    private static InvalidRequestException refuse(String field, String detail) {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED, detail, Map.of("field", field));
    }

    /** Matched on our own constraint name, not on message text, as the other services do. */
    private static boolean mentions(DataIntegrityViolationException violation, String constraint) {
        for (Throwable cause = violation; cause != null; cause = cause.getCause()) {
            String message = cause.getMessage();
            if (message != null && message.contains(constraint)) {
                return true;
            }
        }
        return false;
    }
}
