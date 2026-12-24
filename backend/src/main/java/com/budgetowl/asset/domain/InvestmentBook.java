package com.budgetowl.asset.domain;

import com.budgetowl.common.Money;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Currency;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;

/**
 * What an investment held, and was worth, on any day (#99, docs/features/assets.md "Valuation").
 * Pure: built once from its positions, entries and prices, then asked for as many days as a history
 * needs, each at the cost of a binary search per position.
 *
 * <ul>
 *   <li>A position's quantity on a day is the sum of its entries up to and including it.
 *   <li>Its price on a day is the latest-dated price on or before it; on one date a typed price
 *       wins over the bank's, and the bank's over the feed's. Cash is always 1.
 *   <li>Its value is quantity × price, rounded half-even to the currency's minor unit once.
 *   <li>The investment's value is the sum over the positions held that day that have a price; one
 *       held with none is unpriced and adds nothing; with nothing priced it has no value (not
 *       zero).
 * </ul>
 */
public final class InvestmentBook {

    /** Where a price came from, in the order a same-day tie is settled: the last one wins. */
    public enum PriceSource {
        FEED,
        BANK,
        MANUAL
    }

    /** A price per share on a day. */
    public record PricePoint(LocalDate day, BigDecimal price, PriceSource source) {

        public PricePoint {
            Objects.requireNonNull(day, "day");
            Objects.requireNonNull(price, "price");
            Objects.requireNonNull(source, "source");
        }
    }

    /**
     * One position as the book sees it.
     *
     * @param movements its entries, in any order
     * @param prices its own and the feed's prices, in any order; ignored for cash
     */
    public record Holding(
            UUID positionId,
            SecurityType type,
            List<MetalMovements.Movement> movements,
            List<PricePoint> prices) {

        public Holding {
            Objects.requireNonNull(positionId, "positionId");
            Objects.requireNonNull(type, "type");
            movements = List.copyOf(movements);
            prices = List.copyOf(prices);
        }
    }

    /**
     * What the investment was worth on a day.
     *
     * @param value null when something was held and nothing held had a price
     * @param unpriced how many positions held that day had no price
     */
    public record Valuation(Money value, int unpriced) {}

    private record Line(
            Holding holding, MetalMovements.Timeline held, List<PricePoint> ascending) {}

    private static final Comparator<PricePoint> ORDER =
            Comparator.comparing(PricePoint::day).thenComparing(PricePoint::source);

    private final Currency currency;
    private final List<Line> lines;
    private final LocalDate firstEntry;

    public InvestmentBook(Currency currency, List<Holding> holdings) {
        this.currency = Objects.requireNonNull(currency, "currency");
        List<Line> built = new ArrayList<>(holdings.size());
        LocalDate first = null;
        for (Holding holding : holdings) {
            MetalMovements.Timeline held = new MetalMovements.Timeline(holding.movements());
            List<PricePoint> ascending = new ArrayList<>(holding.prices());
            ascending.sort(ORDER);
            built.add(new Line(holding, held, List.copyOf(ascending)));
            LocalDate own = held.firstDate().orElse(null);
            if (own != null && (first == null || own.isBefore(first))) {
                first = own;
            }
        }
        this.lines = List.copyOf(built);
        this.firstEntry = first;
    }

    /** The date of the first entry of any position, if there is one. */
    public Optional<LocalDate> firstEntryDate() {
        return Optional.ofNullable(firstEntry);
    }

    /** Whether any entry is dated on or before {@code day}: from then on, the holdings decide. */
    public boolean startedBy(LocalDate day) {
        return firstEntry != null && !firstEntry.isAfter(day);
    }

    /**
     * The most one investment may be worth: a trillion in its currency. Writes that would pass it
     * are refused, and a value past it is held to it, so no sum of a household's assets can
     * overflow {@code NUMERIC(19,4)} in net worth or its history (#99, L3).
     */
    public static final BigDecimal MAXIMUM_VALUE = new BigDecimal("1000000000000");

    /** The highest value on any day the value changes, unheld to {@link #MAXIMUM_VALUE}. */
    public BigDecimal highestValue() {
        BigDecimal highest = BigDecimal.ZERO;
        for (LocalDate day : changeDays()) {
            Money sum = sumOn(day).value();
            if (sum != null && sum.amount().compareTo(highest) > 0) {
                highest = sum.amount();
            }
        }
        return highest;
    }

    /** The investment's value on {@code day}, held to {@link #MAXIMUM_VALUE}. */
    public Valuation valueOn(LocalDate day) {
        Valuation raw = sumOn(day);
        if (raw.value() != null && raw.value().amount().compareTo(MAXIMUM_VALUE) > 0) {
            return new Valuation(Money.of(MAXIMUM_VALUE, currency), raw.unpriced());
        }
        return raw;
    }

    private Valuation sumOn(LocalDate day) {
        Money sum = Money.zero(currency);
        int unpriced = 0;
        boolean anyPriced = false;
        boolean anyHeld = false;
        for (Line line : lines) {
            BigDecimal quantity = line.held().on(day);
            if (quantity.signum() == 0) {
                continue;
            }
            anyHeld = true;
            Money value = value(line, quantity, day);
            if (value == null) {
                unpriced++;
            } else {
                sum = sum.plus(value);
                anyPriced = true;
            }
        }
        return new Valuation(anyHeld && !anyPriced ? null : sum, unpriced);
    }

    /** One position's quantity on {@code day}. */
    public BigDecimal quantityOn(UUID positionId, LocalDate day) {
        return line(positionId).map(line -> line.held().on(day)).orElse(BigDecimal.ZERO);
    }

    /** One position's price on {@code day}; cash is 1, from the household. */
    public Optional<PricePoint> priceOn(UUID positionId, LocalDate day) {
        return line(positionId).flatMap(line -> price(line, day));
    }

    /**
     * One position's value on {@code day}: zero when nothing was held, empty when something was
     * held and there was no price.
     */
    public Optional<Money> positionValueOn(UUID positionId, LocalDate day) {
        Optional<Line> found = line(positionId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        BigDecimal quantity = found.get().held().on(day);
        if (quantity.signum() == 0) {
            return Optional.of(Money.zero(currency));
        }
        return Optional.ofNullable(value(found.get(), quantity, day));
    }

    /**
     * Every day the value can change: each entry's date and each price's day, oldest first. A
     * history needs a point only on these.
     */
    public TreeSet<LocalDate> changeDays() {
        TreeSet<LocalDate> days = new TreeSet<>();
        for (Line line : lines) {
            line.holding().movements().forEach(movement -> days.add(movement.date()));
            if (line.holding().type() != SecurityType.CASH) {
                line.ascending().forEach(price -> days.add(price.day()));
            }
        }
        return days;
    }

    /** Quantity × price at the currency's minor unit, rounded half-even once; null for no price. */
    private Money value(Line line, BigDecimal quantity, LocalDate day) {
        int minor = Math.max(currency.getDefaultFractionDigits(), 0);
        if (line.holding().type() == SecurityType.CASH) {
            return Money.of(quantity.setScale(minor, RoundingMode.HALF_EVEN), currency);
        }
        Optional<PricePoint> price = price(line, day);
        return price.map(
                        found ->
                                Money.of(
                                        quantity.multiply(found.price())
                                                .setScale(minor, RoundingMode.HALF_EVEN),
                                        currency))
                .orElse(null);
    }

    private Optional<PricePoint> price(Line line, LocalDate day) {
        if (line.holding().type() == SecurityType.CASH) {
            return Optional.of(new PricePoint(day, BigDecimal.ONE, PriceSource.MANUAL));
        }
        List<PricePoint> ascending = line.ascending();
        int low = 0;
        int high = ascending.size() - 1;
        int found = -1;
        while (low <= high) {
            int middle = (low + high) >>> 1;
            if (ascending.get(middle).day().isAfter(day)) {
                high = middle - 1;
            } else {
                found = middle;
                low = middle + 1;
            }
        }
        return found < 0 ? Optional.empty() : Optional.of(ascending.get(found));
    }

    private Optional<Line> line(UUID positionId) {
        return lines.stream()
                .filter(line -> line.holding().positionId().equals(positionId))
                .findFirst();
    }

    @Override
    public String toString() {
        return "InvestmentBook[positions=" + lines.size() + "]";
    }
}
