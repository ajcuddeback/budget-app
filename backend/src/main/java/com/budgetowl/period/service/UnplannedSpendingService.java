package com.budgetowl.period.service;

import com.budgetowl.bill.service.BillPlan;
import com.budgetowl.bill.service.BillService;
import com.budgetowl.envelope.service.EnvelopePlan;
import com.budgetowl.envelope.service.EnvelopeService;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.period.persistence.CategoryRow;
import com.budgetowl.period.persistence.PeriodLedgerRepository;
import com.budgetowl.period.persistence.SpendingGroup;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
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

    /** Stands in for "no category is covered": an empty {@code in} list is not valid SQL. */
    private static final UUID NO_CATEGORY = new UUID(0L, 0L);

    private final MembershipService memberships;
    private final PeriodLedgerRepository ledger;
    private final BillService bills;
    private final EnvelopeService envelopes;

    public UnplannedSpendingService(
            MembershipService memberships,
            PeriodLedgerRepository ledger,
            BillService bills,
            EnvelopeService envelopes) {
        this.memberships = memberships;
        this.ledger = ledger;
        this.bills = bills;
        this.envelopes = envelopes;
    }

    /**
     * The month's ledger inputs: three batched queries, whatever the household's size. {@code
     * budgeted} is the live plan's, which the largest-items query uses to leave covered spending
     * out.
     */
    @Transactional(readOnly = true)
    public UnplannedInputs inputsFor(UUID actorId, YearMonth period, Set<UUID> budgeted) {
        Household household = memberships.requireMembership(actorId).household();
        UUID householdId = household.id();
        String code = household.baseCurrency().getCurrencyCode();
        LocalDate from = period.atDay(1);
        LocalDate to = period.atEndOfMonth();
        List<CategoryRow> categories = ledger.categories(householdId);
        Map<UUID, CategoryRow> byId = new HashMap<>();
        for (CategoryRow category : categories) {
            byId.put(category.id(), category);
        }
        Set<UUID> covered = new HashSet<>(UnplannedSpending.covered(byId, budgeted));
        covered.add(NO_CATEGORY);
        BigDecimal withdrawn =
                ledger.goalWithdrawals(householdId, code, from).orElse(BigDecimal.ZERO).negate();
        return new UnplannedInputs(
                household.baseCurrency(),
                categories,
                ledger.spendingGroups(householdId, code, from, to),
                ledger.largestItems(
                        householdId,
                        code,
                        from,
                        to,
                        covered,
                        PageRequest.of(0, UnplannedSpending.LISTED_ITEMS)),
                withdrawn);
    }

    /**
     * The rule for the months a check-in spans, built from the same budgeted-categories reading
     * What's left uses, month by month.
     */
    @Transactional(readOnly = true)
    public UnplannedSpending ruleFor(UUID actorId, Collection<YearMonth> months) {
        Household household = memberships.requireMembership(actorId).household();
        Map<UUID, CategoryRow> categories = new HashMap<>();
        for (CategoryRow category : ledger.categories(household.id())) {
            categories.put(category.id(), category);
        }
        Map<YearMonth, Set<UUID>> budgeted = new HashMap<>();
        for (YearMonth month : months) {
            budgeted.put(month, budgetedIn(actorId, month));
        }
        return new UnplannedSpending(household.baseCurrency(), categories, budgeted);
    }

    /** The unowned rows in {@code [from, to]}, grouped, for {@link UnplannedSpending#between}. */
    @Transactional(readOnly = true)
    public List<SpendingGroup> groups(UUID actorId, LocalDate from, LocalDate to) {
        Household household = memberships.requireMembership(actorId).household();
        return ledger.spendingGroups(
                household.id(), household.baseCurrency().getCurrencyCode(), from, to);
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
                        transactionIds));
    }

    /** What a month's bills and envelopes budget, by category. */
    @Transactional(readOnly = true)
    public Set<UUID> budgetedIn(UUID actorId, YearMonth month) {
        Set<UUID> budgeted = new HashSet<>();
        budgeted.addAll(
                UnplannedSpending.budgetedByBills(
                        BillPlan.forPeriod(bills.inputsFor(actorId, month), false)));
        budgeted.addAll(EnvelopePlan.budgetedCategories(envelopes.inputsFor(actorId, month)));
        return budgeted;
    }
}
