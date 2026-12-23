package com.budgetowl.planner.service;

import com.budgetowl.bill.service.BillInputs;
import com.budgetowl.bill.service.BillRow;
import com.budgetowl.bill.service.BillTermRow;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.schedule.Recurrence;
import com.budgetowl.debt.service.DebtFacts;
import com.budgetowl.debt.service.DebtInputs;
import com.budgetowl.debt.service.PlanRow;
import com.budgetowl.envelope.service.EnvelopeInputs;
import com.budgetowl.goal.service.GoalInputs;
import com.budgetowl.goal.service.GoalLedger;
import com.budgetowl.goal.service.GoalService;
import com.budgetowl.income.domain.SourceOfTruth;
import com.budgetowl.income.service.IncomeInputs;
import com.budgetowl.income.service.IncomeSourceRow;
import com.budgetowl.income.service.IncomeTermRow;
import com.budgetowl.period.service.PlanInputs;
import com.budgetowl.planner.domain.ChangeKind;
import com.budgetowl.planner.domain.ScenarioChange;
import com.budgetowl.planner.domain.TargetType;
import com.budgetowl.planner.service.ChangePayloads.Payload;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Lays a scenario's changes over a real plan, in memory, and returns the plan they make (ADR-0061).
 *
 * <p><b>The only code that builds a modified {@link PlanInputs}</b>, and only the planner's
 * services call it (an architecture rule). It never mutates what it is given: the real inputs are
 * records, so a scenario value cannot reach a live row by dirty checking, and the inputs for the
 * real column of a comparison are the very object the overlay started from.
 *
 * <p>An id is looked up only in the inputs, which were loaded for the caller's household, so an id
 * from another household matches nothing and the change is {@link ChangeStatus#TARGET_GONE}. With
 * no changes it returns the inputs it was given, so an unedited scenario <em>is</em> the real plan.
 */
final class ScenarioOverlay {

    private ScenarioOverlay() {}

    /** How a change shows on a line of the comparison. */
    enum Mark {
        ADDED,
        EDITED,
        REMOVED
    }

    /** One change, read: its payload (if it still binds), its status and what it does. */
    record Resolved(
            ScenarioChange change,
            Optional<Payload> payload,
            ChangeStatus status,
            Mark mark,
            DebtRef debtRemoved) {

        Resolved(ScenarioChange change, Optional<Payload> payload, ChangeStatus status, Mark mark) {
            this(change, payload, status, mark, null);
        }

        boolean applied() {
            return status == ChangeStatus.APPLIES || status == ChangeStatus.TARGET_CHANGED;
        }
    }

    /**
     * The debt a removed bill pays: it goes with the bill in the scenario (#135), and stays in the
     * real plan. The debt is the one linked to the bill in the live data, at most one (a bill pays
     * one debt: {@code ux_debts_bill_id}).
     */
    record DebtRef(UUID id, String name) {}

    /** The overlaid plan and what became of each change. */
    record Result(PlanInputs inputs, List<Resolved> changes) {}

    /**
     * @param changes in the order they were made
     * @param payloads each change's payload, bound; empty where it no longer reads
     * @param envelopeVersions the live version of each of this household's envelopes in any month,
     *     which decides whether an envelope in another month is gone or merely elsewhere
     */
    static Result apply(
            PlanInputs real,
            List<ScenarioChange> changes,
            Map<UUID, Optional<Payload>> payloads,
            Map<UUID, Long> envelopeVersions,
            Instant now) {
        if (changes.isEmpty()) {
            return new Result(real, List.of());
        }
        BillState bills = new BillState(real.bills());
        IncomeState income = new IncomeState(real.income(), real.bills().today());
        EnvelopeState envelopes = new EnvelopeState(real.envelopes());
        GoalState goals = new GoalState(real.goals());
        PlanRow plan = real.debts().plan();
        boolean planChanged = false;
        Set<UUID> goneDebts = new LinkedHashSet<>();
        List<Resolved> resolved = new ArrayList<>(changes.size());
        for (ScenarioChange change : changes) {
            Optional<Payload> payload = payloads.getOrDefault(change.id(), Optional.empty());
            if (payload.isEmpty()) {
                resolved.add(new Resolved(change, payload, ChangeStatus.UNREADABLE, null));
                continue;
            }
            Resolved outcome =
                    switch (change.targetType()) {
                        case BILL -> {
                            Resolved done = bills.apply(change, payload.get(), now);
                            DebtRef debt =
                                    done.applied() && change.kind() == ChangeKind.REMOVE
                                            ? debtPaidBy(real.debts(), change.targetId())
                                            : null;
                            if (debt != null) {
                                goneDebts.add(debt.id());
                                yield new Resolved(
                                        done.change(),
                                        done.payload(),
                                        done.status(),
                                        done.mark(),
                                        debt);
                            }
                            yield done;
                        }
                        case INCOME -> income.apply(change, payload.get(), now);
                        case ENVELOPE -> envelopes.apply(change, payload.get(), envelopeVersions);
                        case GOAL -> goals.apply(change, payload.get());
                        case DEBT_PLAN -> {
                            long version = plan == null ? 0 : plan.version();
                            ChangeStatus status = versionStatus(change, version);
                            yield new Resolved(change, payload, status, Mark.EDITED);
                        }
                    };
            resolved.add(outcome);
            if (outcome.applied() && change.targetType() == TargetType.DEBT_PLAN) {
                plan = planWithExtra(plan, (ChangePayloads.DebtPlanEdit) payload.get(), now);
                planChanged = true;
            }
        }
        DebtInputs debts = planChanged ? real.debts().withPlan(plan) : real.debts();
        if (!goneDebts.isEmpty()) {
            debts = debts.withGoneDebts(goneDebts);
        }
        return new Result(
                new PlanInputs(
                        real.period(),
                        bills.inputs(),
                        income.inputs(),
                        envelopes.inputs(),
                        debts,
                        goals.inputs(),
                        real.unplanned()),
                List.copyOf(resolved));
    }

    /**
     * The debt the bill pays in the live data, if it is still in the plan. A debt that is paid off,
     * archived or never owed has no minimum to drop, so removing its bill is an ordinary removal.
     */
    private static DebtRef debtPaidBy(DebtInputs debts, UUID billId) {
        for (DebtFacts facts : debts.facts()) {
            if (facts.isInThePlan() && facts.debt().billId().filter(billId::equals).isPresent()) {
                return new DebtRef(facts.id(), facts.debt().name());
            }
        }
        return null;
    }

    private static ChangeStatus versionStatus(ScenarioChange change, long live) {
        Long made = change.targetVersion();
        return made == null || made == live ? ChangeStatus.APPLIES : ChangeStatus.TARGET_CHANGED;
    }

    /** The plan with another extra: a value, so there is no plan entity to build or to leak. */
    private static PlanRow planWithExtra(
            PlanRow real, ChangePayloads.DebtPlanEdit edit, Instant now) {
        BigDecimal extra = new BigDecimal(edit.extraAmount());
        return real == null ? new PlanRow("AVALANCHE", extra, now, 0) : real.withExtra(extra);
    }

    // ------------------------------------------------------------------------------------ bills

    private static final class BillState {

        private final BillInputs original;
        private final List<BillRow> rows;
        private final List<BillTermRow> terms;

        BillState(BillInputs original) {
            this.original = original;
            this.rows = new ArrayList<>(original.bills());
            this.terms = new ArrayList<>(original.terms().all());
        }

        BillInputs inputs() {
            return original.with(rows, new BillTermRow.History(terms));
        }

        Resolved apply(ScenarioChange change, Payload payload, Instant now) {
            Optional<Payload> held = Optional.of(payload);
            if (change.kind() == ChangeKind.ADD) {
                ChangePayloads.BillAdd add = (ChangePayloads.BillAdd) payload;
                BillRow row =
                        new BillRow(
                                change.targetId(),
                                add.name().strip(),
                                null,
                                add.schedule().toRecurrence(),
                                true,
                                add.startDate(),
                                add.endDate(),
                                null,
                                null,
                                now,
                                now,
                                0);
                insertByName(rows, row, BillRow::name, BillRow::id);
                terms.add(
                        new BillTermRow(
                                row.id(), null, new BigDecimal(add.expectedAmount()), false, null));
                return new Resolved(change, held, ChangeStatus.APPLIES, Mark.ADDED);
            }
            int at = indexOf(rows, change.targetId(), BillRow::id);
            if (at < 0) {
                return new Resolved(change, held, ChangeStatus.TARGET_GONE, null);
            }
            BillRow row = rows.get(at);
            ChangeStatus status = versionStatus(change, row.version());
            if (change.kind() == ChangeKind.REMOVE) {
                rows.set(at, withActive(row, false));
                return new Resolved(change, held, status, Mark.REMOVED);
            }
            ChangePayloads.BillEdit edit = (ChangePayloads.BillEdit) payload;
            Recurrence schedule =
                    edit.schedule() == null ? row.recurrence() : edit.schedule().toRecurrence();
            rows.set(
                    at,
                    new BillRow(
                            row.id(),
                            edit.name() == null ? row.name() : edit.name().strip(),
                            row.categoryId(),
                            schedule,
                            row.active(),
                            edit.startDate() == null ? row.startDate() : edit.startDate(),
                            // An end date in the scenario (#85): no occurrence after it, by the
                            // real bill's own projection.
                            edit.endDate() == null ? row.endDate() : edit.endDate(),
                            row.paidFromAccountId(),
                            row.payUrl(),
                            row.createdAt(),
                            row.updatedAt(),
                            row.version()));
            if (edit.expectedAmount() != null && edit.effectiveFrom() != null) {
                // From a date, by the real rule (ADR-0056, #85): the rows from that date on are
                // replaced and the months before it keep what they had.
                List<BillTermRow> own =
                        terms.stream().filter(t -> t.billId().equals(row.id())).toList();
                List<BillTermRow> changed =
                        BillTermRow.changedFrom(
                                own,
                                edit.effectiveFrom(),
                                new BigDecimal(edit.expectedAmount()),
                                null,
                                null);
                terms.removeIf(t -> t.billId().equals(row.id()));
                terms.addAll(changed);
            } else if (edit.expectedAmount() != null) {
                // With no date, a scenario amount replaces the bill's dated history with one
                // figure: what every change made before dated changes existed means, kept so a
                // saved scenario reads as it did.
                BillTermRow inForce =
                        BillTermRow.inEffectOn(
                                terms.stream().filter(t -> t.billId().equals(row.id())).toList(),
                                original.today());
                terms.removeIf(t -> t.billId().equals(row.id()));
                terms.add(
                        new BillTermRow(
                                row.id(),
                                null,
                                new BigDecimal(edit.expectedAmount()),
                                inForce.amountVaries(),
                                inForce.tolerance()));
            }
            return new Resolved(change, held, status, Mark.EDITED);
        }

        private static BillRow withActive(BillRow row, boolean active) {
            return new BillRow(
                    row.id(),
                    row.name(),
                    row.categoryId(),
                    row.recurrence(),
                    active,
                    row.startDate(),
                    row.endDate(),
                    row.paidFromAccountId(),
                    row.payUrl(),
                    row.createdAt(),
                    row.updatedAt(),
                    row.version());
        }
    }

    // ----------------------------------------------------------------------------------- income

    private static final class IncomeState {

        private final IncomeInputs original;
        private final java.time.LocalDate today;
        private final List<IncomeSourceRow> rows;
        private final Map<UUID, List<IncomeTermRow>> terms = new HashMap<>();

        IncomeState(IncomeInputs original, java.time.LocalDate today) {
            this.original = original;
            this.today = today;
            this.rows = new ArrayList<>(original.sources());
            original.terms().forEach((id, list) -> terms.put(id, new ArrayList<>(list)));
        }

        IncomeInputs inputs() {
            return original.with(rows, terms);
        }

        Resolved apply(ScenarioChange change, Payload payload, Instant now) {
            Optional<Payload> held = Optional.of(payload);
            if (change.kind() == ChangeKind.ADD) {
                ChangePayloads.IncomeAdd add = (ChangePayloads.IncomeAdd) payload;
                IncomeSourceRow row =
                        new IncomeSourceRow(
                                change.targetId(),
                                add.name().strip(),
                                add.schedule().toRecurrence(),
                                null,
                                SourceOfTruth.MANUAL_ESTIMATE,
                                true,
                                add.startDate(),
                                null,
                                now,
                                now,
                                0);
                insertByName(rows, row, IncomeSourceRow::name, IncomeSourceRow::id);
                terms.put(
                        row.id(),
                        new ArrayList<>(
                                List.of(
                                        IncomeTermRow.fixed(
                                                row.id(), null, new BigDecimal(add.amount())))));
                return new Resolved(change, held, ChangeStatus.APPLIES, Mark.ADDED);
            }
            int at = indexOf(rows, change.targetId(), IncomeSourceRow::id);
            if (at < 0) {
                return new Resolved(change, held, ChangeStatus.TARGET_GONE, null);
            }
            IncomeSourceRow row = rows.get(at);
            ChangeStatus status = versionStatus(change, row.version());
            if (change.kind() == ChangeKind.REMOVE) {
                ChangePayloads.IncomeRemove remove = (ChangePayloads.IncomeRemove) payload;
                rows.set(
                        at,
                        withSchedule(row, row.name(), row.recurrence(), false, remove.endDate()));
                return new Resolved(change, held, status, Mark.REMOVED);
            }
            ChangePayloads.IncomeEdit edit = (ChangePayloads.IncomeEdit) payload;
            rows.set(
                    at,
                    withSchedule(
                            row,
                            edit.name() == null ? row.name() : edit.name().strip(),
                            edit.schedule() == null
                                    ? row.recurrence()
                                    : edit.schedule().toRecurrence(),
                            row.active(),
                            row.endDate()));
            if (edit.amount() != null) {
                List<IncomeTermRow> mine = terms.computeIfAbsent(row.id(), id -> new ArrayList<>());
                // The live write's rule (IncomeService.update): the terms take effect from the
                // given date, or from today. Terms from that date on are replaced; earlier ones
                // and the undated first terms stand.
                java.time.LocalDate from =
                        edit.effectiveFrom() == null ? today : edit.effectiveFrom();
                mine.removeIf(t -> t.effectiveFrom() != null && !t.effectiveFrom().isBefore(from));
                mine.add(IncomeTermRow.fixed(row.id(), from, new BigDecimal(edit.amount())));
            }
            return new Resolved(change, held, status, Mark.EDITED);
        }

        private static IncomeSourceRow withSchedule(
                IncomeSourceRow row,
                String name,
                Recurrence recurrence,
                boolean active,
                java.time.LocalDate endDate) {
            return new IncomeSourceRow(
                    row.id(),
                    name,
                    recurrence,
                    row.accountId(),
                    row.sourceOfTruth(),
                    active,
                    row.startDate(),
                    endDate,
                    row.createdAt(),
                    row.updatedAt(),
                    row.version());
        }
    }

    // --------------------------------------------------------------------------------- envelopes

    private static final class EnvelopeState {

        private final EnvelopeInputs original;
        private final List<EnvelopeInputs.EnvelopeRow> month;
        private final List<EnvelopeInputs.SeriesRow> unfilled;

        EnvelopeState(EnvelopeInputs original) {
            this.original = original;
            this.month = new ArrayList<>(original.month());
            this.unfilled = new ArrayList<>(original.unfilled());
        }

        EnvelopeInputs inputs() {
            return original.with(month, unfilled);
        }

        Resolved apply(ScenarioChange change, Payload payload, Map<UUID, Long> envelopeVersions) {
            Optional<Payload> held = Optional.of(payload);
            if (change.kind() == ChangeKind.ADD) {
                ChangePayloads.EnvelopeAdd add = (ChangePayloads.EnvelopeAdd) payload;
                if (add.month().equals(original.period())) {
                    String name = add.name().strip();
                    month.add(
                            new EnvelopeInputs.EnvelopeRow(
                                    change.targetId(),
                                    name,
                                    new BigDecimal(add.amount()),
                                    false,
                                    null,
                                    BigDecimal.ZERO));
                    // A real envelope of that name stops its repeat being copied into the month,
                    // and the repeat counts once: the live query's own rule.
                    unfilled.removeIf(series -> series.name().equalsIgnoreCase(name));
                }
                return new Resolved(change, held, ChangeStatus.APPLIES, Mark.ADDED);
            }
            Long live = envelopeVersions.get(change.targetId());
            if (live == null) {
                return new Resolved(change, held, ChangeStatus.TARGET_GONE, null);
            }
            ChangeStatus status = versionStatus(change, live);
            int at = indexOf(month, change.targetId(), EnvelopeInputs.EnvelopeRow::id);
            Mark mark = change.kind() == ChangeKind.REMOVE ? Mark.REMOVED : Mark.EDITED;
            if (at >= 0) {
                EnvelopeInputs.EnvelopeRow row = month.get(at);
                if (change.kind() == ChangeKind.REMOVE) {
                    // Removing an envelope stops it setting money aside; it does not undo what was
                    // already spent from it, so the row stays as archived and its spending counts
                    // in full as over plan (ADR-0064).
                    month.set(
                            at,
                            new EnvelopeInputs.EnvelopeRow(
                                    row.id(),
                                    row.name(),
                                    row.amount(),
                                    true,
                                    row.categoryId(),
                                    row.spent()));
                } else {
                    month.set(
                            at,
                            new EnvelopeInputs.EnvelopeRow(
                                    row.id(),
                                    row.name(),
                                    new BigDecimal(
                                            ((ChangePayloads.EnvelopeEdit) payload).amount()),
                                    row.archived(),
                                    row.categoryId(),
                                    row.spent()));
                }
            }
            return new Resolved(change, held, status, mark);
        }
    }

    // ----------------------------------------------------------------------------------- goals

    /**
     * A goal's plan from a month on, applied by the goal domain's own {@link GoalLedger#stepsWith}:
     * the one place a plan change is defined, which {@code PUT
     * /api/goals/{id}/contribution-plan/{fromPeriod}} stores. What the goal then contributes to a
     * month is the ledger's {@code monthContribution}, so the figure is the live one for that plan.
     */
    private static final class GoalState {

        private final GoalInputs original;
        private final List<GoalInputs.GoalRow> rows;

        GoalState(GoalInputs original) {
            this.original = original;
            this.rows = new ArrayList<>(original.goals());
        }

        GoalInputs inputs() {
            return original.with(rows);
        }

        Resolved apply(ScenarioChange change, Payload payload) {
            Optional<Payload> held = Optional.of(payload);
            int at = indexOf(rows, change.targetId(), GoalInputs.GoalRow::id);
            if (at < 0) {
                return new Resolved(change, held, ChangeStatus.TARGET_GONE, null);
            }
            GoalInputs.GoalRow row = rows.get(at);
            // An archived goal is out of the plan, and one in another currency has no ledger here:
            // neither has a set-aside to change, so the change has nothing to apply to.
            if (row.archived() || row.ledger() == null) {
                return new Resolved(change, held, ChangeStatus.TARGET_GONE, null);
            }
            ChangePayloads.GoalEdit edit = (ChangePayloads.GoalEdit) payload;
            ChangeStatus status = versionStatus(change, row.version());
            GoalLedger ledger = row.ledger();
            try {
                ledger =
                        ledger.withSteps(
                                ledger.stepsWith(
                                        edit.fromPeriod(),
                                        GoalService.planAmount(
                                                edit.monthlyAmount(), row.currency())));
            } catch (InvalidRequestException tooPrecise) {
                // More decimal places than the goal's currency has: the real write would refuse it.
                return new Resolved(change, held, ChangeStatus.UNREADABLE, null);
            }
            rows.set(
                    at,
                    new GoalInputs.GoalRow(
                            row.id(), row.name(), row.currency(), false, row.version(), ledger));
            return new Resolved(change, held, status, Mark.EDITED);
        }
    }

    // ----------------------------------------------------------------------------------- shared

    private static <T> int indexOf(
            List<T> rows, UUID id, java.util.function.Function<T, UUID> idOf) {
        for (int i = 0; i < rows.size(); i++) {
            if (idOf.apply(rows.get(i)).equals(id)) {
                return i;
            }
        }
        return -1;
    }

    /** Puts a new row where the live query's name order would, leaving every other row alone. */
    private static <T> void insertByName(
            List<T> rows,
            T added,
            java.util.function.Function<T, String> nameOf,
            java.util.function.Function<T, UUID> idOf) {
        Comparator<T> order =
                Comparator.comparing((T row) -> nameOf.apply(row).toLowerCase(Locale.ROOT))
                        .thenComparing(idOf);
        int at = rows.size();
        for (int i = 0; i < rows.size(); i++) {
            if (order.compare(added, rows.get(i)) < 0) {
                at = i;
                break;
            }
        }
        rows.add(at, added);
    }
}
