package com.budgetowl.asset.service;

import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.domain.MetalEntry;
import com.budgetowl.asset.domain.MetalMovements.Movement;
import com.budgetowl.asset.domain.MetalMovements.Timeline;
import com.budgetowl.asset.persistence.AssetRepository;
import com.budgetowl.asset.persistence.MetalEntryRepository;
import com.budgetowl.asset.service.MetalHistoryCalculator.Holding;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.instance.domain.Metal;
import com.budgetowl.instance.domain.MetalPrice;
import com.budgetowl.instance.service.MetalPriceService;
import com.budgetowl.instance.service.MetalPriceService.SpotReading;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What the household's precious metals were worth over time (#80, docs/features/assets.md): one
 * series per metal held, each point the value of what the household held <b>at that moment</b> — Σ
 * quantity × purity × spot, from the holding's quantity as of that date.
 *
 * <p>Read-only, and a {@code VIEWER} may read. The household comes from the caller's verified
 * membership; the holdings and entries are loaded for it alone, and prices carry no household. It
 * computes on read and stores nothing, so a corrected entry corrects the whole line. With live
 * prices off, the stored daily prices are used and the answer says so.
 *
 * <p>Nothing here logs an amount or a quantity.
 */
@Service
public class MetalHistoryService {

    private final MembershipService memberships;
    private final AssetRepository assets;
    private final MetalEntryRepository entries;
    private final MetalPriceService prices;
    private final Clock clock;

    public MetalHistoryService(
            MembershipService memberships,
            AssetRepository assets,
            MetalEntryRepository entries,
            MetalPriceService prices,
            Clock clock) {
        this.memberships = memberships;
        this.assets = assets;
        this.entries = entries;
        this.prices = prices;
        this.clock = clock;
    }

    /** One value of one metal's holdings, at one reading. */
    public record Point(Instant at, BigDecimal value) {}

    /** One metal's line. */
    public record Series(Metal metal, List<Point> points) {

        public Series {
            points = List.copyOf(points);
        }
    }

    /**
     * @param resolution how densely the points are sampled
     * @param livePrices whether the administrator has live prices on; off, only the stored daily
     *     prices are used
     * @param currency the spot price's currency, which every value is in
     */
    public record MetalHistoryView(
            MetalHistoryResolution resolution,
            boolean livePrices,
            String currency,
            List<Series> series) {

        public MetalHistoryView {
            series = List.copyOf(series);
        }
    }

    /**
     * @param rangeText {@code 1w}, {@code 1m}, {@code 3m}, {@code 1y} or {@code all}
     * @throws com.budgetowl.common.InvalidRequestException {@code validation-failed}, field {@code
     *     range}
     */
    @Transactional(readOnly = true)
    public MetalHistoryView history(UUID actorId, String rangeText) {
        Household household = memberships.requireMembership(actorId).household();
        MetalHistoryRange range = MetalHistoryRange.parse(rangeText);
        boolean live = prices.isEnabled();
        Instant now = clock.instant();
        ZoneId zone = clock.getZone();
        LocalDate today = LocalDate.now(clock);

        Map<Metal, List<Holding>> held = holdings(household.id());
        if (held.isEmpty()) {
            return new MetalHistoryView(
                    MetalHistoryCalculator.resolutionFor(range, live, 0, null, today),
                    live,
                    MetalPrice.CURRENCY,
                    List.of());
        }

        Map<Metal, List<SpotReading>> readings = new EnumMap<>(Metal.class);
        for (SpotReading reading : prices.spotReadings(range.from(now, zone), live)) {
            if (held.containsKey(reading.metal())) {
                readings.computeIfAbsent(reading.metal(), metal -> new ArrayList<>()).add(reading);
            }
        }
        int densest = 0;
        LocalDate earliest = null;
        for (List<SpotReading> metalReadings : readings.values()) {
            densest = Math.max(densest, metalReadings.size());
            LocalDate first = LocalDate.ofInstant(metalReadings.getFirst().at(), zone);
            if (earliest == null || first.isBefore(earliest)) {
                earliest = first;
            }
        }
        MetalHistoryResolution resolution =
                MetalHistoryCalculator.resolutionFor(range, live, densest, earliest, today);

        List<Series> series = new ArrayList<>();
        for (Map.Entry<Metal, List<Holding>> metal : held.entrySet()) {
            Optional<LocalDate> since = firstHeld(metal.getValue());
            List<Point> points = new ArrayList<>();
            for (SpotReading reading :
                    MetalHistoryCalculator.thin(
                            readings.getOrDefault(metal.getKey(), List.of()), resolution, zone)) {
                LocalDate day = LocalDate.ofInstant(reading.at(), zone);
                // What was not yet held is absent, not zero: a holding added later does not reach
                // back.
                if (since.isEmpty() || day.isBefore(since.get())) {
                    continue;
                }
                points.add(
                        new Point(
                                reading.at(),
                                MetalHistoryCalculator.valueOf(
                                        metal.getValue(), day, reading.price())));
            }
            series.add(new Series(metal.getKey(), points));
        }
        return new MetalHistoryView(resolution, live, MetalPrice.CURRENCY, series);
    }

    /** The household's metal holdings by metal, in {@link Metal}'s order, each with its entries. */
    private Map<Metal, List<Holding>> holdings(UUID householdId) {
        Map<UUID, List<Movement>> movements = new HashMap<>();
        for (MetalEntry entry : entries.findAllForHousehold(householdId)) {
            movements
                    .computeIfAbsent(entry.assetId(), id -> new ArrayList<>())
                    .add(entry.movement());
        }
        Map<Metal, List<Holding>> held = new EnumMap<>(Metal.class);
        for (Asset asset : assets.findAllForHousehold(householdId)) {
            List<Movement> own = movements.get(asset.id());
            if (asset.kind() != AssetKind.PRECIOUS_METAL || own == null) {
                continue;
            }
            held.computeIfAbsent(asset.metal().orElseThrow(), metal -> new ArrayList<>())
                    .add(
                            new Holding(
                                    asset.unit().orElseThrow(),
                                    asset.purity().orElseThrow(),
                                    new Timeline(own)));
        }
        return held;
    }

    private static Optional<LocalDate> firstHeld(List<Holding> holdings) {
        LocalDate first = null;
        for (Holding holding : holdings) {
            Optional<LocalDate> date = holding.quantity().firstDate();
            if (date.isPresent() && (first == null || date.get().isBefore(first))) {
                first = date.get();
            }
        }
        return Optional.ofNullable(first);
    }
}
