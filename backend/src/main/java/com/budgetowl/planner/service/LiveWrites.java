package com.budgetowl.planner.service;

import com.budgetowl.bill.service.BillChanges;
import com.budgetowl.bill.service.BillService;
import com.budgetowl.bill.service.BillView;
import com.budgetowl.bill.service.NewBill;
import com.budgetowl.common.Change;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.debt.service.BillDebts;
import com.budgetowl.debt.service.PayoffPlanService;
import com.budgetowl.debt.service.PlanChanges;
import com.budgetowl.envelope.service.EnvelopeChanges;
import com.budgetowl.envelope.service.EnvelopeService;
import com.budgetowl.envelope.service.NewEnvelope;
import com.budgetowl.goal.service.GoalService;
import com.budgetowl.goal.service.GoalViews.GoalView;
import com.budgetowl.income.service.IncomeChanges;
import com.budgetowl.income.service.IncomeService;
import com.budgetowl.income.service.IncomeView;
import com.budgetowl.income.service.NewIncome;
import com.budgetowl.income.service.PayTermsText;
import com.budgetowl.planner.domain.TargetType;
import com.budgetowl.planner.service.ChangePayloads.Payload;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * The one place a scenario change becomes a write to the real plan, and it is only ever a call to
 * the real write method with the caller's own identity (ADR-0061).
 *
 * <p>So authorization (a {@code VIEWER} is refused again here), validation, locks, limits and every
 * {@code 409} are the live ones. There is no new way of writing into the live tables, and no bulk
 * form: one change per call.
 *
 * <p>Not transactional itself: {@link ApplyService} calls it inside the transaction that also
 * removes the change.
 */
@Component
class LiveWrites {

    private final BillService bills;
    private final BillDebts billDebts;
    private final IncomeService income;
    private final EnvelopeService envelopes;
    private final PayoffPlanService plans;
    private final GoalService goals;

    LiveWrites(
            BillService bills,
            BillDebts billDebts,
            IncomeService income,
            EnvelopeService envelopes,
            PayoffPlanService plans,
            GoalService goals) {
        this.bills = bills;
        this.billDebts = billDebts;
        this.income = income;
        this.envelopes = envelopes;
        this.plans = plans;
        this.goals = goals;
    }

    /** The real item's version now, or empty if it is gone (or not this household's). */
    Optional<Long> versionOf(UUID actorId, UUID householdId, TargetType type, UUID targetId) {
        try {
            return switch (type) {
                case BILL -> {
                    BillView bill = bills.get(actorId, targetId, null);
                    yield Optional.of(bill.version());
                }
                case INCOME -> {
                    IncomeView source = income.get(actorId, targetId, null);
                    yield Optional.of(source.version());
                }
                case ENVELOPE ->
                        Optional.ofNullable(
                                        envelopes
                                                .targetsOf(actorId, List.of(targetId))
                                                .get(targetId))
                                .map(EnvelopeService.EnvelopeTarget::version);
                case DEBT_PLAN ->
                        Optional.of(plans.planOf(householdId).map(p -> p.version()).orElse(0L));
                case GOAL -> {
                    // An archived goal is out of the plan: the change has nothing left to apply to.
                    GoalView goal = goals.get(actorId, targetId);
                    yield goal.archived() ? Optional.empty() : Optional.of(goal.version());
                }
            };
        } catch (NotFoundException gone) {
            return Optional.empty();
        }
    }

    /**
     * Makes the change in the real plan.
     *
     * @param version the real item's version the caller confirmed; ignored for an add
     * @param today the client's date, for the income write that dates by it; null for the server's
     * @return the id of the real item, which for an add is the one just created
     */
    UUID apply(
            UUID actorId,
            TargetType type,
            UUID targetId,
            Payload payload,
            long version,
            LocalDate today) {
        return switch (payload) {
            case ChangePayloads.BillAdd add ->
                    billDebts
                            .create(
                                    actorId,
                                    new NewBill(
                                            add.name(),
                                            add.expectedAmount(),
                                            add.schedule().toRecurrence(),
                                            null,
                                            false,
                                            null,
                                            add.startDate(),
                                            null,
                                            null,
                                            add.endDate()),
                                    null)
                            .id();
            case ChangePayloads.BillEdit edit ->
                    billDebts
                            .update(
                                    actorId,
                                    targetId,
                                    new BillChanges(
                                            edit.name(),
                                            edit.expectedAmount(),
                                            edit.schedule() == null
                                                    ? null
                                                    : edit.schedule().toRecurrence(),
                                            Change.unchanged(),
                                            null,
                                            null,
                                            null,
                                            edit.startDate() == null
                                                    ? Change.unchanged()
                                                    : Change.setTo(edit.startDate()),
                                            Change.unchanged(),
                                            Change.unchanged(),
                                            // The dated term and the end date are written as
                                            // the bill form writes them (#85).
                                            edit.effectiveFrom(),
                                            version,
                                            edit.endDate() == null
                                                    ? Change.unchanged()
                                                    : Change.setTo(edit.endDate())),
                                    null)
                            .id();
            case ChangePayloads.IncomeAdd add ->
                    income.create(
                                    actorId,
                                    new NewIncome(
                                            add.name(),
                                            PayTermsText.fixed(add.amount()),
                                            add.schedule().toRecurrence(),
                                            null,
                                            add.startDate()))
                            .id();
            case ChangePayloads.IncomeEdit edit ->
                    income.update(
                                    actorId,
                                    targetId,
                                    new IncomeChanges(
                                            edit.name(),
                                            edit.amount() == null
                                                    ? null
                                                    : PayTermsText.fixed(edit.amount()),
                                            edit.effectiveFrom(),
                                            edit.schedule() == null
                                                    ? null
                                                    : edit.schedule().toRecurrence(),
                                            Change.unchanged(),
                                            Change.unchanged(),
                                            null,
                                            null,
                                            today,
                                            version))
                            .id();
            case ChangePayloads.IncomeRemove remove ->
                    income.update(
                                    actorId,
                                    targetId,
                                    new IncomeChanges(
                                            null,
                                            null,
                                            null,
                                            null,
                                            Change.unchanged(),
                                            Change.unchanged(),
                                            Boolean.FALSE,
                                            remove.endDate(),
                                            today,
                                            version))
                            .id();
            case ChangePayloads.EnvelopeAdd add ->
                    envelopes
                            .create(
                                    actorId,
                                    new NewEnvelope(
                                            add.name(), add.month(), add.amount(), null, false))
                            .id();
            case ChangePayloads.EnvelopeEdit edit ->
                    envelopes
                            .update(
                                    actorId,
                                    targetId,
                                    new EnvelopeChanges(
                                            null,
                                            edit.amount(),
                                            Change.unchanged(),
                                            version,
                                            false))
                            .id();
            case ChangePayloads.GoalEdit edit -> {
                // The real contribution-plan write: its own checks, its own refusals
                // (goal-plan-period-past among them), the goal's own version.
                goals.setPlan(actorId, targetId, edit.fromPeriod(), edit.monthlyAmount(), version);
                yield targetId;
            }
            case ChangePayloads.DebtPlanEdit edit -> {
                plans.update(
                        actorId, new PlanChanges(null, null, edit.extraAmount(), null, version));
                yield null;
            }
            case ChangePayloads.Nothing nothing ->
                    removeWithNoPayload(actorId, type, targetId, version);
        };
    }

    /** A bill is retired and an envelope deleted: the two removals that say nothing more. */
    private UUID removeWithNoPayload(UUID actorId, TargetType type, UUID targetId, long version) {
        switch (type) {
            case BILL ->
                    billDebts.update(
                            actorId,
                            targetId,
                            new BillChanges(
                                    null,
                                    null,
                                    null,
                                    Change.unchanged(),
                                    null,
                                    null,
                                    Boolean.FALSE,
                                    Change.unchanged(),
                                    Change.unchanged(),
                                    Change.unchanged(),
                                    null,
                                    version),
                            null);
            case ENVELOPE -> envelopes.deleteAtVersion(actorId, targetId, version);
            default -> throw new IllegalStateException("no removal without a payload for " + type);
        }
        return targetId;
    }
}
