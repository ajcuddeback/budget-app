package com.budgetowl.debt.domain;

import com.budgetowl.common.HouseholdOwned;
import com.budgetowl.common.Money;
import com.budgetowl.household.domain.Household;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * The two figures a household chose: the order to attack in, and what it puts towards debt each
 * month.
 *
 * <p><b>One row per household</b> (ADR-0026, {@code uq_payoff_plans_household}), which is why
 * {@code /api/debt-plan} is singular. Without the uniqueness a second row is a second answer to
 * "what is my strategy" and the endpoint would have to pick one — silently, and differently as rows
 * were added.
 *
 * <p><b>Nothing derived is stored here.</b> The order, the per-debt allocation, the payoff months,
 * the total interest and the debt-free month are computed on every read from this and the debts.
 * The strategy is the <em>selection</em>, not the computation: both named strategies are projected
 * whichever one is selected, because the comparison card is a product requirement rather than a
 * view of the selection.
 *
 * <p><b>Why the strategy is a {@code String} here.</b> {@code PayoffStrategy} lives with the
 * arithmetic in {@code ..service..}, where the ladder can be unit-tested with no database and no
 * Spring context — and an entity may not depend on a service package ({@code
 * ArchitectureTest.domain_is_plain_java}). The column is {@code text} either way, {@code
 * ck_payoff_plans_strategy} is the backstop, and {@code PayoffPlanService} is the only thing that
 * writes it.
 *
 * <p><b>The extra is the household's figure; the total is not stored as truth.</b> What the plan
 * spends each month is the minimums of the debts it ranks, plus the minimums its paid-off debts
 * freed, plus {@code extraAmount}, worked out on every read (ADR-0046). A minimum that changes
 * moves the total and the extra stays what was chosen; a debt paid off leaves its minimum in the
 * plan. {@code monthly_amount} is written with that total at each save so a release that reads the
 * column still reads a whole plan; nothing here reads it back.
 */
@Entity
@Table(name = "payoff_plans")
public class PayoffPlan implements HouseholdOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "strategy", nullable = false)
    private String strategy;

    @Column(name = "monthly_amount", nullable = false)
    private BigDecimal monthlyAmount;

    @Column(name = "extra_amount", nullable = false)
    private BigDecimal extraAmount;

    @Column(name = "freed_since", nullable = false, updatable = false)
    private Instant freedSince;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /** For Hibernate and the factory. Does nothing and cannot throw. */
    protected PayoffPlan() {
        // Hibernate, and of().
    }

    /**
     * A household's plan, planning its minimums and no extra until the household chooses one.
     *
     * @param committed what the plan pays with no extra — the minimums it ranks and those its
     *     paid-off debts freed — for the stored total
     * @param createdAt now. Only a payoff from here on frees a minimum into the plan: one before it
     *     was not being paid when the household chose its extra
     */
    public static PayoffPlan of(
            Household household, String strategy, Money committed, Instant createdAt) {
        Objects.requireNonNull(household, "household");
        PayoffPlan plan = new PayoffPlan();
        plan.householdId = household.id();
        plan.freedSince = Objects.requireNonNull(createdAt, "createdAt");
        plan.attackIn(strategy);
        plan.commit(Money.zero(committed.currency()), committed);
        return plan;
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    /** The selected strategy's name — {@code AVALANCHE}, {@code SNOWBALL} or {@code CUSTOM}. */
    public String strategy() {
        return strategy;
    }

    /** The extra as stored, with no currency: for the value record the planner reads. */
    public BigDecimal extraAmountValue() {
        return extraAmount;
    }

    /** What the household puts towards debt each month on top of the minimums. */
    public Money extraAmount(Currency currency) {
        return Money.of(extraAmount, currency);
    }

    /**
     * A debt paid off at or after this frees its minimum into the plan; one paid off before it
     * frees nothing, because the extra was set with it already gone.
     */
    public Instant freedSince() {
        return freedSince;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    public long version() {
        return version;
    }

    public void attackIn(String strategyName) {
        String trimmed = Objects.requireNonNull(strategyName, "strategy").strip();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("a plan has a strategy");
        }
        this.strategy = trimmed;
    }

    /**
     * Sets the extra, and the stored total from it.
     *
     * @param extra on top of the minimums; refused below zero, as there is no negative plan
     * @param committed what the plan pays with no extra, for {@code monthly_amount}
     */
    public void commit(Money extra, Money committed) {
        Objects.requireNonNull(extra, "extraAmount");
        Objects.requireNonNull(committed, "committed");
        if (extra.isNegative()) {
            throw new IllegalArgumentException("an extra amount cannot be negative");
        }
        this.extraAmount = extra.amount();
        this.monthlyAmount = extra.plus(committed).amount();
    }

    /** Ids and the strategy. The amounts are a statement of disposable income. */
    @Override
    public String toString() {
        return "PayoffPlan[id=" + id + ", strategy=" + strategy + "]";
    }
}
