package com.budgetowl.debt.service;

import com.budgetowl.common.CurrencyMismatchException;
import com.budgetowl.common.Money;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.Objects;
import java.util.UUID;

/**
 * One debt as the payoff ladder sees it: a balance, a rate, a floor, and enough identity to break a
 * tie the same way twice.
 *
 * <p>Deliberately not the {@code Debt} entity. The ladder is arithmetic over four numbers and must
 * stay unit-testable with no database, no household and no Spring context — and an entity that can
 * reach the ladder is an entity one step from reaching a response body.
 *
 * @param id the household's debt id. The last tie-breaker, and the only one guaranteed to be unique
 * @param name the debt's name, the tie-breaker before the id, because two cards with the same rate
 *     and the same balance should at least rank alphabetically rather than arbitrarily
 * @param balance what is owed now — positive, because a debt at zero has left the ladder
 * @param apr the annual rate as a percentage. <b>Never null here:</b> a solved rate is solved
 *     before the plan runs, and a ladder that quietly treated an unknown rate as zero would rank a
 *     payday loan last
 * @param minimumPayment the floor the plan allocates to this debt in every month until the rung
 *     above it clears. Always entered, never solved, and it never participates in this debt's own
 *     projection
 * @param customOrder the household's position for this debt under {@link PayoffStrategy#CUSTOM}, or
 *     null for a debt it has not placed. Ignored by the two named strategies, which derive the
 *     order from the numbers
 * @param firstMonth what is already true of the plan's month 1, which is the current month
 *     (ADR-0043): its interest booked by a recorded payment, so the ladder charges this debt none
 *     in month 1, and what was already paid towards this debt this month, which counts as paid
 * @param own what the debt pays on its own each month, its floor in the ladder: the minimum, or its
 *     bill's payment toward the loan on the bill's dates, plus its own extra (ADR-0047)
 * @param takesRollOver false for a debt the household rolls nothing onto: it is paid its own
 *     payment, and the extra and freed money skip it to the next rung
 * @param monthly what the arithmetic uses in each month (ADR-0056): the rate and what the debt pays
 *     on its own, from the row in force in it. Null reads {@code apr} and {@code own} in every
 *     month, which is every debt whose terms have never changed. {@code apr}, {@code
 *     minimumPayment} and {@code own} are the current month's, and rank the debts and size the
 *     plan's total; a later month's change moves what the rung is paid and charged in that month
 */
public record LadderDebt(
        UUID id,
        String name,
        Money balance,
        BigDecimal apr,
        Money minimumPayment,
        Integer customOrder,
        FirstMonth firstMonth,
        OwnPayments own,
        boolean takesRollOver,
        MonthlyTerms monthly) {

    /** The same debt with the same terms in every month. */
    public LadderDebt(
            UUID id,
            String name,
            Money balance,
            BigDecimal apr,
            Money minimumPayment,
            Integer customOrder,
            FirstMonth firstMonth,
            OwnPayments own,
            boolean takesRollOver) {
        this(
                id,
                name,
                balance,
                apr,
                minimumPayment,
                customOrder,
                firstMonth,
                own,
                takesRollOver,
                null);
    }

    /** A debt that takes roll-over, as every debt did before a household could say otherwise. */
    public LadderDebt(
            UUID id,
            String name,
            Money balance,
            BigDecimal apr,
            Money minimumPayment,
            Integer customOrder,
            FirstMonth firstMonth,
            OwnPayments own) {
        this(id, name, balance, apr, minimumPayment, customOrder, firstMonth, own, true);
    }

    /** A debt paid its minimum every month. */
    public LadderDebt(
            UUID id,
            String name,
            Money balance,
            BigDecimal apr,
            Money minimumPayment,
            Integer customOrder,
            FirstMonth firstMonth) {
        this(
                id,
                name,
                balance,
                apr,
                minimumPayment,
                customOrder,
                firstMonth,
                OwnPayments.minimumOnly(minimumPayment));
    }

    /** A debt whose first month nothing has happened in yet: the ordinary case. */
    public LadderDebt(
            UUID id,
            String name,
            Money balance,
            BigDecimal apr,
            Money minimumPayment,
            Integer customOrder) {
        this(
                id,
                name,
                balance,
                apr,
                minimumPayment,
                customOrder,
                FirstMonth.untouched(balance.currency()));
    }

    public LadderDebt {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(balance, "balance");
        Objects.requireNonNull(apr, "apr");
        Objects.requireNonNull(minimumPayment, "minimumPayment");
        Objects.requireNonNull(firstMonth, "firstMonth");
        Objects.requireNonNull(own, "own");
        if (monthly == null) {
            monthly =
                    MonthlyTerms.constant(
                            new DebtBalanceService.Rate(apr, TermSource.ENTERED, true),
                            minimumPayment,
                            own,
                            null);
        }
        if (!balance.isPositive()) {
            throw new IllegalArgumentException("A debt in the ladder has a positive balance");
        }
        if (apr.signum() < 0) {
            throw new IllegalArgumentException("A rate cannot be negative");
        }
        if (minimumPayment.isNegative()) {
            throw new IllegalArgumentException("A minimum payment cannot be negative");
        }
        if (!minimumPayment.currency().equals(balance.currency())) {
            throw new CurrencyMismatchException(balance.currency(), minimumPayment.currency());
        }
    }

    /** The rate in {@code month}: the row in force then. */
    public BigDecimal aprIn(YearMonth month) {
        return monthly.aprIn(month);
    }

    /** What the debt pays on its own in {@code month}: the row in force then. */
    public OwnPayments ownIn(YearMonth month) {
        return monthly.ownIn(month);
    }

    /**
     * Ids only. A servicer name is the sharpest field this app holds — <em>Nelnet</em> says this
     * household has student debt and a medical financing company says something about somebody's
     * health — and a balance is a balance (docs/architecture/security-model.md).
     */
    @Override
    public String toString() {
        return "LadderDebt[id=" + id + "]";
    }
}
