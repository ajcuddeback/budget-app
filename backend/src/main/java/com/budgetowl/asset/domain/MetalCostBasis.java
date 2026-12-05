package com.budgetowl.asset.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * The gain or loss on a sale of a metal holding, by <b>average cost</b> (#103). Information only:
 * it is never a tax figure and nothing stores it.
 *
 * <p>Entries are taken oldest first. A Bought with a price adds its amount to the pool of cost and
 * its quantity to the pool of units. A Sold removes its share of the pool, <i>quantity / units in
 * the pool of the cost</i>, so every unit in the pool costs the same on average. The cost of a sale
 * is that share, and the gain is what was received less it.
 *
 * <p><b>Known or nothing.</b> The cost is known only while every Bought in the pool has a price. A
 * Bought with no price (the opening entry, or any entry from before prices were recorded) makes the
 * pool unknown, and so every sale after it, until a sale empties the pool and the next purchase
 * starts a new one. A wrong figure is worse than none. Pure and exact: {@link BigDecimal}, rounded
 * once per sale to four decimals, half-even.
 */
public final class MetalCostBasis {

    /** The scale money is kept at (NUMERIC(19,4)). */
    private static final int SCALE = 4;

    private MetalCostBasis() {}

    /** One entry as the calculation reads it. {@code amount} is null for an entry with no price. */
    public record Lot(
            UUID id, MetalEntryKind kind, LocalDate date, BigDecimal quantity, BigDecimal amount) {

        public Lot {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(quantity, "quantity");
        }
    }

    /**
     * The cost of the units a sale removed, and the gain or loss on it.
     *
     * @param cost what those units cost on average
     * @param gain received less cost: negative for a loss; null when nothing was received on the
     *     record (the sale had no price)
     */
    public record Result(BigDecimal cost, BigDecimal gain) {}

    /**
     * @param ascending the holding's entries, oldest first, in the order the quantity is summed
     * @return each Sold entry's id to its result, for the sales whose cost is known
     */
    public static Map<UUID, Result> of(List<Lot> ascending) {
        Map<UUID, Result> results = new HashMap<>();
        BigDecimal units = BigDecimal.ZERO;
        BigDecimal cost = BigDecimal.ZERO;
        boolean known = true;
        for (Lot lot : ascending) {
            if (lot.kind() == MetalEntryKind.BOUGHT) {
                units = units.add(lot.quantity());
                if (lot.amount() == null) {
                    known = false;
                } else {
                    cost = cost.add(lot.amount());
                }
                continue;
            }
            if (units.signum() <= 0) {
                // Sold with nothing in the pool: the history is out of order or incomplete.
                known = false;
                continue;
            }
            BigDecimal share;
            if (lot.quantity().compareTo(units) >= 0) {
                share = cost;
            } else {
                share = cost.multiply(lot.quantity()).divide(units, SCALE, RoundingMode.HALF_EVEN);
            }
            if (known) {
                BigDecimal gain = lot.amount() == null ? null : lot.amount().subtract(share);
                results.put(lot.id(), new Result(share.setScale(SCALE), gain));
            }
            units = units.subtract(lot.quantity().min(units));
            cost = cost.subtract(share);
            if (units.signum() == 0) {
                units = BigDecimal.ZERO;
                cost = BigDecimal.ZERO;
                known = true;
            }
        }
        return results;
    }
}
