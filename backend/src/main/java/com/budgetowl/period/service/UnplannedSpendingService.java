package com.budgetowl.period.service;

import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.period.persistence.PeriodLedgerRepository;
import com.budgetowl.period.persistence.SpendingGroup;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Loads what {@link UnplannedSpending} judges, for the caller's household (ADR-0064). The household
 * comes from the caller's verified membership, never from a request. Read-only: the one query path
 * for unplanned spending, used by What's left and by the weekly check-in alike.
 */
@Service
public class UnplannedSpendingService {

    /** Stands for "no row held out": a JPQL {@code not in} needs at least one value. */
    private static final UUID NONE_HELD = new UUID(0L, 0L);

    private final MembershipService memberships;
    private final PeriodLedgerRepository ledger;
    // Looked up when read, not when built: what holds a row out (the bank matcher) is itself built
    // on services that read unplanned spending, so a constructor dependency would be a cycle.
    private final ObjectProvider<HeldOutOfSpending> holds;

    public UnplannedSpendingService(
            MembershipService memberships,
            PeriodLedgerRepository ledger,
            ObjectProvider<HeldOutOfSpending> holds) {
        this.memberships = memberships;
        this.ledger = ledger;
        this.holds = holds;
    }

    /**
     * The rows held out of unplanned spending today, or the one stand-in id when none are. Public
     * so a query that must agree with {@code notInPlan} (Over by's split by account) excludes the
     * same rows. The household must come from the caller's verified membership.
     */
    public Set<UUID> heldOut(UUID householdId) {
        Set<UUID> held = new java.util.HashSet<>();
        holds.orderedStream().forEach(hold -> held.addAll(hold.heldOut(householdId)));
        return held.isEmpty() ? Set.of(NONE_HELD) : Set.copyOf(held);
    }

    /** The month's ledger inputs: two batched queries and one for goals, whatever the size. */
    @Transactional(readOnly = true)
    public UnplannedInputs inputsFor(UUID actorId, YearMonth period) {
        Household household = memberships.requireMembership(actorId).household();
        UUID householdId = household.id();
        String code = household.baseCurrency().getCurrencyCode();
        LocalDate from = period.atDay(1);
        LocalDate to = period.atEndOfMonth();
        BigDecimal withdrawn =
                ledger.goalWithdrawals(householdId, code, from).orElse(BigDecimal.ZERO).negate();
        // Net of what came back out, and never below zero: money taken out of an investment is not
        // income, so it never raises what is left (#161).
        BigDecimal moved =
                ledger.movedToInvestments(householdId, code, from, to)
                        .orElse(BigDecimal.ZERO)
                        .max(BigDecimal.ZERO);
        Set<UUID> held = heldOut(householdId);
        return new UnplannedInputs(
                household.baseCurrency(),
                ledger.spendingGroups(householdId, code, from, to, held),
                ledger.largestItems(
                        householdId,
                        code,
                        from,
                        to,
                        held,
                        PageRequest.of(0, UnplannedSpending.LISTED_ITEMS)),
                withdrawn,
                moved);
    }

    /** The one definition of unplanned spending, for the household's base currency. */
    @Transactional(readOnly = true)
    public UnplannedSpending rule(UUID actorId) {
        return new UnplannedSpending(
                memberships.requireMembership(actorId).household().baseCurrency());
    }

    /**
     * The unowned rows in {@code [from, to]}, grouped, for {@link UnplannedSpending#between}: the
     * weekly check-in's own figure. <b>Nothing is held out here</b> (ADR-0082, amended 2026-12-30):
     * a card payment waiting for its card's side counts as spending in the check-in, so the week's
     * surplus, which the check-in can move into a goal, is only ever under-stated, never over.
     */
    @Transactional(readOnly = true)
    public List<SpendingGroup> groups(UUID actorId, LocalDate from, LocalDate to) {
        Household household = memberships.requireMembership(actorId).household();
        return ledger.spendingGroups(
                household.id(),
                household.baseCurrency().getCurrencyCode(),
                from,
                to,
                Set.of(NONE_HELD));
    }

    /**
     * Which of the rows are in the unplanned-spending groups at all, by the one definition's own
     * predicates. A row outside them contributes nothing to adjust.
     */
    @Transactional(readOnly = true)
    public Set<UUID> counted(UUID actorId, Collection<UUID> transactionIds) {
        if (transactionIds.isEmpty()) {
            return Set.of();
        }
        Household household = memberships.requireMembership(actorId).household();
        return Set.copyOf(
                ledger.countedAmong(
                        household.id(),
                        household.baseCurrency().getCurrencyCode(),
                        transactionIds,
                        // As groups(): the check-in holds nothing out.
                        Set.of(NONE_HELD)));
    }
}
