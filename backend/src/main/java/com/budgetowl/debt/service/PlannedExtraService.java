package com.budgetowl.debt.service;

import com.budgetowl.common.AmountText;
import com.budgetowl.common.CalendarRange;
import com.budgetowl.common.Change;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.web.PageResponse;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.domain.DebtPlannedExtra;
import com.budgetowl.debt.persistence.CardPaymentExtraRepository;
import com.budgetowl.debt.persistence.DebtPaymentRepository;
import com.budgetowl.debt.persistence.DebtPlannedExtraRepository;
import com.budgetowl.debt.persistence.DebtRepository;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The extra payments a household plans for a month (ADR-0057, docs/features/debt-plan.md, "Planned
 * extra payments and Pay extra").
 *
 * <p>Scoped and role-checked as everywhere: another household's planned extra or debt is a {@code
 * 404}, and a {@code VIEWER} reads them and writes none. The household comes from the caller's
 * verified membership, never from a request.
 *
 * <p>Rules specific to this service:
 *
 * <ul>
 *   <li><b>No past months.</b> A row can only be created for, or moved to, this month or a later
 *       one. A row already past is history: it stays, counts for nothing, and cannot be edited, but
 *       may be deleted.
 *   <li><b>A row with payments linked to it stays where it is.</b> Its month and debt are what
 *       those payments were checked against, and its amount cannot go below what is paid.
 *   <li><b>Bounded.</b> At most {@link #MAXIMUM_PER_HOUSEHOLD} rows: the plan reads them on every
 *       projection.
 *   <li><b>Every write writes a plan snapshot</b> ({@code PLANNED_EXTRA}) after the row is written,
 *       so the next comparison starts from the plan as it now reads. It is not a change of the
 *       plan, so it moves nothing the history marks.
 * </ul>
 */
@Service
public class PlannedExtraService {

    /**
     * The most planned extras a household holds, past ones included. Two years of monthly rows and
     * a good deal more; a control, not a product rule (docs/features/debt-plan.md).
     */
    public static final int MAXIMUM_PER_HOUSEHOLD = 600;

    private static final Logger log = LoggerFactory.getLogger(PlannedExtraService.class);

    private final MembershipService memberships;
    private final DebtPlannedExtraRepository extras;
    private final DebtPaymentRepository payments;
    private final DebtRepository debts;
    private final DebtBalanceService balances;
    private final PlannedExtraLedger ledger;
    private final PayoffPlanService plans;
    private final DebtLocks locks;
    private final CardPaymentExtraRepository cardPayments;

    public PlannedExtraService(
            MembershipService memberships,
            DebtPlannedExtraRepository extras,
            DebtPaymentRepository payments,
            DebtRepository debts,
            DebtBalanceService balances,
            PlannedExtraLedger ledger,
            PayoffPlanService plans,
            DebtLocks locks,
            CardPaymentExtraRepository cardPayments) {
        this.cardPayments = cardPayments;
        this.memberships = memberships;
        this.extras = extras;
        this.payments = payments;
        this.debts = debts;
        this.balances = balances;
        this.ledger = ledger;
        this.plans = plans;
        this.locks = locks;
    }

    /**
     * The household's planned extras, oldest month first, one page at a time. A {@code VIEWER} may
     * read them.
     *
     * <p>Bounded by {@link #MAXIMUM_PER_HOUSEHOLD}, which is why the filter and the page are
     * applied to one bounded read rather than in the query: each row's paid and remaining, and
     * where Let the plan decide pays, come from the whole book.
     *
     * @param debtId only this debt's rows, or null. Another household's debt reads as no rows
     * @param month only this month's, or null
     * @param from only this month and later, or null
     */
    @Transactional(readOnly = true)
    public PlannedExtraView.Page list(
            UUID actorId, UUID debtId, YearMonth month, YearMonth from, int page, int size) {
        Household household = memberships.requireMembership(actorId).household();
        List<PlannedExtraView> views = every(household);
        List<PlannedExtraView> kept = new ArrayList<>(views.size());
        for (PlannedExtraView view : views) {
            if ((debtId == null || debtId.equals(view.debtId()))
                    && (month == null || month.equals(view.month()))
                    && (from == null || !view.month().isBefore(from))) {
                kept.add(view);
            }
        }
        PageResponse<PlannedExtraView> paged = PageResponse.of(kept, page, size);
        return new PlannedExtraView.Page(
                paged.content(),
                paged.page(),
                paged.size(),
                paged.totalElements(),
                paged.totalPages());
    }

    /**
     * Plans an extra.
     *
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException if the debt is not this household's
     * @throws ConflictException {@code planned-extra-limit-reached}, or {@code conflict} for an
     *     archived debt
     * @throws InvalidRequestException {@code planned-extra-month-past} ({@code 422}), or {@code
     *     validation-failed} naming the field
     */
    @Transactional
    public PlannedExtraView create(UUID actorId, NewPlannedExtra requested) {
        Household household = memberships.requireWriteAccess(actorId).household();
        // Held until commit: two creates at once would both count 599 and both insert.
        extras.lockHousehold(household.id());
        if (extras.countByHouseholdId(household.id()) >= MAXIMUM_PER_HOUSEHOLD) {
            throw new ConflictException(
                    ErrorCode.PLANNED_EXTRA_LIMIT_REACHED,
                    "a household is limited to " + MAXIMUM_PER_HOUSEHOLD + " planned extras");
        }
        YearMonth month = requireNotPast(requested.month());
        Currency currency = household.baseCurrency();
        if (requested.debtId() != null) {
            currency = requireOpenDebt(requested.debtId(), household.id()).currency();
        }
        Money amount =
                AmountText.parse(requested.amount(), currency, AmountText.Sign.POSITIVE, "amount");

        requireWithinWhatIsOwed(household, month, requested.debtId(), amount, null);
        DebtPlannedExtra row =
                DebtPlannedExtra.of(
                        household.id(), requested.debtId(), month, amount, requested.note());
        DebtPlannedExtra saved = extras.saveAndFlush(row);
        plans.snapshotAfterPlannedExtraChange(household);
        log.info(
                "planned extra created householdId={} plannedExtraId={} byUserId={}",
                household.id(),
                saved.id(),
                actorId);
        return one(household, saved.id());
    }

    /**
     * Changes a planned extra.
     *
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException if it is not this household's
     * @throws ConflictException {@code stale-version}
     * @throws InvalidRequestException {@code planned-extra-month-past} for a row already past or a
     *     move into the past, and {@code planned-extra-has-payments} for a move, a retarget or an
     *     amount below what is paid
     */
    @Transactional
    public PlannedExtraView update(UUID actorId, UUID id, PlannedExtraChanges changes) {
        Household household = memberships.requireWriteAccess(actorId).household();
        DebtPlannedExtra row = locks.lockPlannedExtra(id, household.id());
        requireCurrentVersion(row.version(), changes.version());
        if (row.month().isBefore(currentMonth())) {
            throw new InvalidRequestException(
                    ErrorCode.PLANNED_EXTRA_MONTH_PAST,
                    "a planned extra in a past month is history",
                    Map.of("field", "month"));
        }

        UUID debtId = row.debtId().orElse(null);
        boolean retargets = false;
        switch (changes.debtId()) {
            case Change.Unchanged<UUID> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<UUID> ignored -> {
                retargets = debtId != null;
                debtId = null;
            }
            case Change.SetTo<UUID> set -> {
                retargets = !set.value().equals(debtId);
                debtId = set.value();
            }
        }
        YearMonth month = row.month();
        boolean moves = false;
        if (changes.month() != null) {
            month = requireNotPast(changes.month());
            moves = !month.equals(row.month());
        }
        // Debt payments and card payments (#172) alike: either holds the row to its month and debt.
        long linked =
                payments.countLinkedToPlannedExtra(household.id(), row.id())
                        + cardPayments.countLinkedToPlannedExtra(household.id(), row.id());
        if ((moves || retargets) && linked > 0) {
            throw hasPayments("has-payments");
        }
        Currency currency = household.baseCurrency();
        if (debtId != null) {
            currency =
                    (retargets
                                    ? requireOpenDebt(debtId, household.id())
                                    : requireDebt(debtId, household.id()))
                            .currency();
        }
        if (retargets && changes.amount() == null) {
            Currency before =
                    row.debtId().isPresent()
                            ? requireDebt(row.debtId().get(), household.id()).currency()
                            : household.baseCurrency();
            if (!before.equals(currency)) {
                throw new InvalidRequestException(
                        ErrorCode.PLANNED_EXTRA_AMOUNT_REQUIRED,
                        "the new debt is in another currency; send the amount",
                        Map.of("field", "amount"));
            }
        }
        Money amount =
                changes.amount() != null
                        ? AmountText.parse(
                                changes.amount(), currency, AmountText.Sign.POSITIVE, "amount")
                        : Money.of(row.amount(), currency);
        if (linked > 0 && amount.amount().compareTo(paidAgainst(household.id(), row.id())) < 0) {
            throw hasPayments("below-paid");
        }

        if (moves || retargets || amount.amount().compareTo(row.amount()) != 0) {
            // A write that leaves the row as it was (a note alone) is not held to the cap, so a
            // row already over it stays editable in its note (#128).
            requireWithinWhatIsOwed(household, month, debtId, amount, row.id());
        }

        boolean planChanges = moves || retargets || amount.amount().compareTo(row.amount()) != 0;
        row.reschedule(month);
        row.retarget(debtId);
        row.changeAmount(amount);
        switch (changes.note()) {
            case Change.Unchanged<String> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<String> ignored -> row.annotate(null);
            case Change.SetTo<String> written -> row.annotate(written.value());
        }
        extras.saveAndFlush(row);
        if (planChanges) {
            // A note alone changes nothing the plan reads, so it takes no snapshot.
            plans.snapshotAfterPlannedExtraChange(household);
        }
        log.info(
                "planned extra changed householdId={} plannedExtraId={} byUserId={}",
                household.id(),
                id,
                actorId);
        return one(household, id);
    }

    /**
     * Removes a planned extra. The payments linked to it stay and read as unlinked, and the plan no
     * longer counts it. A row in a past month can be removed: it is history, not a record.
     *
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException if it is not this household's
     */
    @Transactional
    public void delete(UUID actorId, UUID id) {
        Household household = memberships.requireWriteAccess(actorId).household();
        DebtPlannedExtra row = locks.lockPlannedExtra(id, household.id());
        extras.delete(row);
        plans.snapshotAfterPlannedExtraChange(household);
        log.info(
                "planned extra deleted householdId={} plannedExtraId={} byUserId={}",
                household.id(),
                id,
                actorId);
    }

    /**
     * The most a planned extra can be in {@code month}, for each debt and for Let the plan decide,
     * as the plan projects the balances without the row being edited (#128). A debt the plan has
     * cleared before the month is {@code 0}; clients leave it out of the picker.
     *
     * @param excludedId the row being edited, or null
     * @throws InvalidRequestException {@code planned-extra-month-past}
     */
    @Transactional(readOnly = true)
    public PlannedExtraLimits limits(UUID actorId, YearMonth month, UUID excludedId) {
        Household household = memberships.requireMembership(actorId).household();
        requireNotPast(month);
        PayoffPlanService.OwedAtStart owed =
                plans.owedAtStart(
                        household, balances.factsFor(household.id(), false), month, excludedId);
        List<PlannedExtraLimits.Limit> limits = new ArrayList<>();
        limits.add(
                new PlannedExtraLimits.Limit(
                        null,
                        household.baseCurrency(),
                        poolMaximum(owed).amount(),
                        owed.poolTarget() == null ? null : owed.poolTarget().debtId(),
                        owed.poolTarget() == null ? null : owed.poolTarget().name(),
                        owed.poolTarget() == null
                                ? null
                                : owed.figures().get(owed.poolTarget().debtId())));
        for (Map.Entry<UUID, Money> entry : owed.byDebt().entrySet()) {
            limits.add(
                    new PlannedExtraLimits.Limit(
                            entry.getKey(),
                            entry.getValue().currency(),
                            entry.getValue().amount(),
                            owed.figures().get(entry.getKey())));
        }
        return new PlannedExtraLimits(month, limits);
    }

    // ------------------------------------------------------------------------------- internals

    /**
     * Refuses an amount above what the plan projects is owed at the start of the row's month,
     * computed with every other row but not this one (#128). A debt's row is held to that debt; a
     * Let-the-plan-decide row to the base currency ladder's total. A debt that is not in the plan's
     * facts (archived) is not checked: its rows count for nothing.
     */
    private void requireWithinWhatIsOwed(
            Household household, YearMonth month, UUID debtId, Money amount, UUID excludedId) {
        PayoffPlanService.OwedAtStart owed =
                plans.owedAtStart(
                        household, balances.factsFor(household.id(), false), month, excludedId);
        Money maximum = debtId == null ? poolMaximum(owed) : owed.byDebt().get(debtId);
        if (maximum == null || amount.amount().compareTo(maximum.amount()) <= 0) {
            return;
        }
        throw new InvalidRequestException(
                ErrorCode.PLANNED_EXTRA_OVER_BALANCE,
                "the amount is more than the plan says is owed in " + month,
                Map.of(
                        "field",
                        "amount",
                        "maximum",
                        maximum.amount().toPlainString(),
                        "month",
                        month.toString()));
    }

    /**
     * The most Let the plan decide can be in a month: what the rung the plan pays that month (the
     * debt the picker names) still owes, never the whole ladder. Money past that rung would be an
     * extra for a debt nobody chose; the person adds a second extra for it. With no rung owing,
     * nothing can be planned.
     */
    private static Money poolMaximum(PayoffPlanService.OwedAtStart owed) {
        Currency base = owed.baseTotal().currency();
        if (owed.poolTarget() == null) {
            return Money.of(BigDecimal.ZERO, base);
        }
        Money rung = owed.byDebt().get(owed.poolTarget().debtId());
        return rung == null || !rung.currency().equals(base)
                ? Money.of(BigDecimal.ZERO, base)
                : rung;
    }

    private PlannedExtraView one(Household household, UUID id) {
        for (PlannedExtraView view : every(household)) {
            if (view.id().equals(id)) {
                return view;
            }
        }
        throw new NotFoundException("no such planned extra");
    }

    /** Every row of the household as a view, archived debts' included. */
    private List<PlannedExtraView> every(Household household) {
        List<DebtFacts> facts = balances.factsFor(household.id(), true);
        Map<UUID, DebtFacts> byId = new HashMap<>();
        for (DebtFacts debt : facts) {
            byId.put(debt.id(), debt);
        }
        PlannedExtraBook book = ledger.book(household.id(), currentMonth());
        if (book.isEmpty()) {
            return List.of();
        }
        return PlannedExtraViews.of(
                book,
                household.baseCurrency(),
                byId,
                plans.poolTargets(household, facts, book),
                null,
                false);
    }

    private BigDecimal paidAgainst(UUID householdId, UUID id) {
        BigDecimal paid = payments.plannedExtraPaidExcept(householdId, id, new UUID(0L, 0L));
        BigDecimal cards = cardPayments.plannedExtraPaidExcept(householdId, id, new UUID(0L, 0L));
        return (paid == null ? BigDecimal.ZERO : paid).add(cards == null ? BigDecimal.ZERO : cards);
    }

    private YearMonth currentMonth() {
        return YearMonth.from(balances.today());
    }

    private YearMonth requireNotPast(YearMonth month) {
        CalendarRange.within(month, "month");
        if (month.isBefore(currentMonth())) {
            throw new InvalidRequestException(
                    ErrorCode.PLANNED_EXTRA_MONTH_PAST,
                    "a planned extra needs this month or a later one",
                    Map.of("field", "month"));
        }
        return month;
    }

    private Debt requireDebt(UUID debtId, UUID householdId) {
        return debts.findByIdAndHouseholdId(debtId, householdId)
                .orElseThrow(() -> new NotFoundException("no such debt"));
    }

    /** A debt a row may be pointed at: this household's, and not archived. */
    private Debt requireOpenDebt(UUID debtId, UUID householdId) {
        Debt debt = requireDebt(debtId, householdId);
        if (debt.isArchived()) {
            throw new ConflictException(
                    ErrorCode.CONFLICT, "this debt is archived; un-archive it first");
        }
        return debt;
    }

    private static InvalidRequestException hasPayments(String reason) {
        return new InvalidRequestException(
                ErrorCode.PLANNED_EXTRA_HAS_PAYMENTS,
                "payments are linked to this planned extra",
                Map.of("field", "plannedExtraId", "reason", reason));
    }

    /** See {@code AccountService.requireCurrentVersion} — the clear message, not the control. */
    private static void requireCurrentVersion(long actual, long expected) {
        if (actual != expected) {
            throw new ConflictException(
                    ErrorCode.STALE_VERSION, "the planned extra changed since it was read");
        }
    }
}
