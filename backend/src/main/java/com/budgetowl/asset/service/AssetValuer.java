package com.budgetowl.asset.service;

import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetValue;
import com.budgetowl.asset.domain.AssetValueSource;
import com.budgetowl.asset.domain.InvestmentBook;
import com.budgetowl.asset.domain.MetalMovements;
import com.budgetowl.asset.persistence.AssetValueRepository;
import com.budgetowl.asset.persistence.MetalEntryRepository;
import com.budgetowl.asset.persistence.MetalMovementRow;
import com.budgetowl.asset.service.AssetViews.SpotPrice;
import com.budgetowl.common.Money;
import com.budgetowl.instance.domain.Metal;
import com.budgetowl.instance.domain.MetalPrice;
import com.budgetowl.instance.service.MetalPriceService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The one definition of what an asset is worth now, shared by the asset list and net worth so the
 * two cannot disagree.
 *
 * <p>A manual asset is worth its latest typed value. A live-priced holding is worth its quantity at
 * the latest stored spot price, or nothing yet — reported as no value, never as zero. An investment
 * valued from its holdings is worth what its {@link InvestmentBook} says (#99), and its value entry
 * before its first position.
 */
@Service
public class AssetValuer {

    private final AssetValueRepository values;
    private final MetalEntryRepository entries;
    private final MetalPriceService prices;
    private final InvestmentBooks investments;
    private final Clock clock;

    public AssetValuer(
            AssetValueRepository values,
            MetalEntryRepository entries,
            MetalPriceService prices,
            InvestmentBooks investments,
            Clock clock) {
        this.values = values;
        this.entries = entries;
        this.prices = prices;
        this.investments = investments;
        this.clock = clock;
    }

    /**
     * @param value null when there is none
     * @param valueAsOf a manual value's day
     * @param price a live value's spot price
     * @param valueSource where the value entry it is worth came from; null when it is not a value
     *     entry (a spot price, holdings, or none)
     * @param unpriced an investment valued from its holdings: how many positions held have no
     *     price, and so add nothing
     */
    public record Valued(
            Money value,
            LocalDate valueAsOf,
            SpotPrice price,
            AssetValueSource valueSource,
            int unpriced) {

        public Valued(Money value, LocalDate valueAsOf, SpotPrice price) {
            this(value, valueAsOf, price, null, 0);
        }
    }

    /**
     * Whether the asset is worth exactly this now, as every surface shows it: how an edit that
     * sends the value back unchanged is told from a typed value (#63).
     */
    @Transactional(readOnly = true)
    public boolean isWorth(UUID householdId, Asset asset, Money value) {
        Valued now = valueAll(householdId, List.of(asset)).get(asset.id());
        return now != null
                && now.value() != null
                && now.value().amount().compareTo(value.amount()) == 0;
    }

    /** Each asset's current value. The caller has resolved {@code householdId} from membership. */
    @Transactional(readOnly = true)
    public Map<UUID, Valued> valueAll(UUID householdId, Collection<Asset> assets) {
        Map<UUID, Valued> valued = new HashMap<>();
        if (assets.isEmpty()) {
            return valued;
        }
        Map<UUID, AssetValue> latest = new HashMap<>();
        List<UUID> ids = assets.stream().map(Asset::id).toList();
        for (AssetValue row : values.findLatest(householdId, ids)) {
            latest.put(row.assetId(), row);
        }
        Map<Metal, MetalPrice> spot = prices.latest();
        InvestmentBooks.Loaded books =
                assets.stream().anyMatch(Asset::isValuedFromHoldings)
                        ? investments.load(
                                householdId,
                                assets.stream().filter(Asset::isValuedFromHoldings).toList())
                        : InvestmentBooks.Loaded.none();
        // Tomorrow, as an entry may be dated: what the household holds now.
        LocalDate now = LocalDate.now(clock).plusDays(1);
        for (Asset asset : assets) {
            Valued value = valueOf(asset, latest.get(asset.id()), spot);
            InvestmentBook book = books.book(asset.id());
            if (asset.isValuedFromHoldings()
                    && asset.soldOn().isEmpty()
                    && book != null
                    && book.startedBy(now)) {
                InvestmentBook.Valuation held = book.valueOn(now);
                value = new Valued(held.value(), null, null, null, held.unpriced());
            }
            valued.put(asset.id(), value);
        }
        return valued;
    }

    /**
     * What an asset was worth on a day, from values and prices already loaded: the latest value on
     * or before it, or a live-priced holding's quantity at the latest stored price on or before it.
     * Null when there is none, which is not zero.
     *
     * <p>The one as-of valuation: the assets trend and the net worth history both call it, so the
     * two cannot disagree about a day.
     *
     * @param manual each asset's values, oldest first
     * @param spot each metal's prices, oldest first
     */
    public static Money valueOn(
            Asset asset,
            LocalDate day,
            Map<UUID, List<AssetValue>> manual,
            Map<Metal, List<MetalPrice>> spot) {
        return valueOn(asset, day, manual, spot, Map.of());
    }

    /**
     * As above, a live-priced holding valued at <b>what it held that day</b> when {@code held} has
     * its entries (#103): a sale must not rewrite the days before it. Without them it is its
     * current quantity. From the day an asset was sold, it is worth nothing, not unknown.
     *
     * @param held each metal holding's quantity over time, by asset id
     */
    public static Money valueOn(
            Asset asset,
            LocalDate day,
            Map<UUID, List<AssetValue>> manual,
            Map<Metal, List<MetalPrice>> spot,
            Map<UUID, MetalMovements.Timeline> held) {
        return valueOn(asset, day, manual, spot, held, Map.of());
    }

    /**
     * As above, an investment valued from its holdings read from {@code books} (#99): from its
     * first entry on, quantity × price on the day; before it, its value entry then.
     *
     * @param books each such investment's book, by asset id
     */
    public static Money valueOn(
            Asset asset,
            LocalDate day,
            Map<UUID, List<AssetValue>> manual,
            Map<Metal, List<MetalPrice>> spot,
            Map<UUID, MetalMovements.Timeline> held,
            Map<UUID, InvestmentBook> books) {
        if (soldBy(asset, day)) {
            return Money.zero(asset.currency());
        }
        if (asset.isValuedFromHoldings()) {
            InvestmentBook book = books.get(asset.id());
            if (book != null && book.startedBy(day)) {
                return book.valueOn(day).value();
            }
        }
        if (asset.isLivePriced()) {
            MetalPrice latest = null;
            for (MetalPrice row : spot.getOrDefault(asset.metal().orElseThrow(), List.of())) {
                if (!row.day().isAfter(day)) {
                    latest = row;
                }
            }
            if (latest == null) {
                return null;
            }
            MetalMovements.Timeline timeline = held.isEmpty() ? null : held.get(asset.id());
            return timeline == null
                    ? asset.valueAt(latest.price())
                    : asset.valueAt(latest.price(), quantityOn(timeline, day));
        }
        AssetValue latest = null;
        for (AssetValue row : manual.getOrDefault(asset.id(), List.of())) {
            if (!row.valueAsOf().isAfter(day)) {
                latest = row;
            }
        }
        return latest == null ? null : Money.of(latest.value(), asset.currency());
    }

    /**
     * {@link #valueOn} for a run of days in order, remembering where it got to: a day after the
     * last costs the rows between, not a scan of every value and price there is, so a history of
     * years is linear in days plus rows. A day before the last starts again, so any order is right.
     */
    public static final class Cursor {

        private final Asset asset;
        private final List<AssetValue> manual;
        private final List<MetalPrice> spot;
        private final MetalMovements.Timeline held;
        private final InvestmentBook book;
        private int at = -1;
        private LocalDate last;
        private Money cached;
        private int cachedAt = -2;

        /**
         * @param manual this asset's values, oldest first; empty for a live-priced one
         * @param spot this asset's metal's prices, oldest first; empty for a manual one
         */
        public Cursor(Asset asset, List<AssetValue> manual, List<MetalPrice> spot) {
            this(asset, manual, spot, null);
        }

        /**
         * @param held what a live-priced holding held over time, or null for its current quantity
         */
        public Cursor(
                Asset asset,
                List<AssetValue> manual,
                List<MetalPrice> spot,
                MetalMovements.Timeline held) {
            this(asset, manual, spot, held, null);
        }

        /**
         * @param book an investment valued from its holdings: what it held and was worth by the day
         *     (#99); null for anything else
         */
        public Cursor(
                Asset asset,
                List<AssetValue> manual,
                List<MetalPrice> spot,
                MetalMovements.Timeline held,
                InvestmentBook book) {
            this.asset = asset;
            this.manual = manual;
            this.spot = spot;
            this.held = held;
            this.book = asset.isValuedFromHoldings() ? book : null;
        }

        /** What the asset was worth on {@code day}, or null for none. */
        public Money valueOn(LocalDate day) {
            if (soldBy(asset, day)) {
                return Money.zero(asset.currency());
            }
            if (book != null && book.startedBy(day)) {
                return book.valueOn(day).value();
            }
            if (last != null && day.isBefore(last)) {
                at = -1;
            }
            last = day;
            int size = asset.isLivePriced() ? spot.size() : manual.size();
            while (at + 1 < size && !dayOf(at + 1).isAfter(day)) {
                at++;
            }
            if (at < 0) {
                return null;
            }
            if (asset.isLivePriced() && held != null) {
                // The quantity changes with the day as well as the price.
                return asset.valueAt(spot.get(at).price(), quantityOn(held, day));
            }
            if (at != cachedAt) {
                cachedAt = at;
                cached =
                        asset.isLivePriced()
                                ? asset.valueAt(spot.get(at).price())
                                : Money.of(manual.get(at).value(), asset.currency());
            }
            return cached;
        }

        private LocalDate dayOf(int index) {
            return asset.isLivePriced() ? spot.get(index).day() : manual.get(index).valueAsOf();
        }
    }

    /**
     * What a holding held on {@code day}. A day before its first entry reads as that entry's day:
     * net worth has always counted a holding from the day it was added, and an entry dated later
     * than that (a hand-dated one) must not make those days read empty.
     */
    private static BigDecimal quantityOn(MetalMovements.Timeline held, LocalDate day) {
        LocalDate first = held.firstDate().orElse(day);
        return held.on(day.isBefore(first) ? first : day);
    }

    /** Whether a sale on or before {@code day} has taken the asset out of the household's hands. */
    private static boolean soldBy(Asset asset, LocalDate day) {
        return asset.soldOn().filter(on -> !on.isAfter(day)).isPresent();
    }

    /**
     * What every metal holding held over time, from its entries: the quantity of a day. One query.
     * The caller has resolved {@code householdId} from membership.
     */
    @Transactional(readOnly = true)
    public Map<UUID, MetalMovements.Timeline> heldOverTime(UUID householdId) {
        Map<UUID, List<MetalMovements.Movement>> movements = new HashMap<>();
        for (MetalMovementRow entry : entries.findMovementsOfLivePriced(householdId)) {
            movements
                    .computeIfAbsent(entry.assetId(), id -> new java.util.ArrayList<>())
                    .add(entry.movement());
        }
        Map<UUID, MetalMovements.Timeline> held = new HashMap<>();
        movements.forEach((id, own) -> held.put(id, new MetalMovements.Timeline(own)));
        return held;
    }

    static Valued valueOf(Asset asset, AssetValue latestManual, Map<Metal, MetalPrice> spot) {
        if (asset.soldOn().isPresent()) {
            // Sold: it counts for nothing from its day, whatever it was last valued at.
            return new Valued(Money.zero(asset.currency()), asset.soldOn().get(), null);
        }
        if (asset.isLivePriced()) {
            MetalPrice price = spot.get(asset.metal().orElseThrow());
            if (price == null) {
                return new Valued(null, null, null);
            }
            return new Valued(
                    asset.valueAt(price.price()),
                    null,
                    new SpotPrice(Money.of(price.price(), asset.currency()), price.takenAt()));
        }
        if (latestManual == null) {
            return new Valued(null, null, null);
        }
        return new Valued(
                Money.of(latestManual.value(), asset.currency()),
                latestManual.valueAsOf(),
                null,
                latestManual.source(),
                0);
    }
}
