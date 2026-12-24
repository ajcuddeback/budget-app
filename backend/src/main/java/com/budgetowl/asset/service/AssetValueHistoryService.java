package com.budgetowl.asset.service;

import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.domain.InvestmentBook;
import com.budgetowl.asset.persistence.AssetRepository;
import com.budgetowl.asset.persistence.AssetValueRepository;
import com.budgetowl.asset.persistence.AssetValueRow;
import com.budgetowl.asset.service.AssetValueHistoryCalculator.Step;
import com.budgetowl.asset.service.AssetValueHistoryCalculator.Timeline;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.HouseholdDay;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What a non-metal asset, or all of a kind, was worth over time (#102, docs/features/assets.md),
 * from its value entries.
 *
 * <p>Read-only, and a {@code VIEWER} may read. The household comes from the caller's verified
 * membership and the assets and entries are loaded for it alone. It computes on read and stores
 * nothing, so a corrected entry corrects the whole line. Nothing here logs an amount.
 */
@Service
public class AssetValueHistoryService {

    private final MembershipService memberships;
    private final AssetRepository assets;
    private final AssetValueRepository values;
    private final InvestmentBooks investments;
    private final Clock clock;

    public AssetValueHistoryService(
            MembershipService memberships,
            AssetRepository assets,
            AssetValueRepository values,
            InvestmentBooks investments,
            Clock clock) {
        this.memberships = memberships;
        this.assets = assets;
        this.values = values;
        this.investments = investments;
        this.clock = clock;
    }

    /** One value on one day. */
    public record Point(LocalDate day, BigDecimal value) {}

    /**
     * One asset's line, in its own currency.
     *
     * @param points oldest first; days before its first entry are absent
     */
    public record AssetSeries(
            UUID assetId, String name, AssetKind kind, String currency, List<Point> points) {

        public AssetSeries {
            points = List.copyOf(points);
        }
    }

    /**
     * A kind's lines: each asset's own, and their sum.
     *
     * @param currency the household's base currency, which {@code total} is in
     * @param total the sum of the assets in the base currency; an asset in another currency is left
     *     out of it (ADR-0022) but has its own series
     */
    public record KindHistory(
            AssetKind kind, String currency, List<Point> total, List<AssetSeries> series) {

        public KindHistory {
            total = List.copyOf(total);
            series = List.copyOf(series);
        }
    }

    /**
     * @param rangeText {@code 1w}, {@code 1m}, {@code 3m}, {@code 1y} or {@code all}
     * @throws NotFoundException if the asset is not this household's
     * @throws InvalidRequestException {@code validation-failed} for {@code range}, or {@code
     *     asset-value-entries-not-for-metals}
     */
    @Transactional(readOnly = true)
    public AssetSeries ofAsset(UUID actorId, UUID assetId, String rangeText) {
        Household household = memberships.requireMembership(actorId).household();
        MetalHistoryRange range = MetalHistoryRange.parse(rangeText);
        Asset asset =
                assets.findByIdAndHouseholdId(assetId, household.id())
                        .orElseThrow(() -> new NotFoundException("no such asset"));
        if (asset.kind() == AssetKind.PRECIOUS_METAL) {
            throw AssetValueEntryService.metalRefused();
        }
        List<AssetValueRow> entries = rows(household.id(), List.of(asset.id()), range);
        InvestmentBooks.Loaded books = books(household.id(), List.of(asset));
        return series(asset, timelineOf(asset, entries, books), range);
    }

    /**
     * @param kindText {@code PROPERTY}, {@code VEHICLE} or {@code OTHER}
     * @param rangeText as for {@link #ofAsset}
     * @throws InvalidRequestException {@code validation-failed} for {@code kind} or {@code range},
     *     or {@code asset-value-entries-not-for-metals}
     */
    @Transactional(readOnly = true)
    public KindHistory ofKind(UUID actorId, String kindText, String rangeText) {
        Household household = memberships.requireMembership(actorId).household();
        MetalHistoryRange range = MetalHistoryRange.parse(rangeText);
        AssetKind kind = parseKind(kindText);

        // Only this kind's assets are asked for, and only the range's entries: a read costs what
        // the kind holds in the range, not the household's whole history.
        List<Asset> ofKind =
                assets.findAllForHousehold(household.id()).stream()
                        .filter(asset -> asset.kind() == kind)
                        .toList();
        Map<UUID, List<AssetValueRow>> entries = new HashMap<>();
        if (!ofKind.isEmpty()) {
            List<UUID> ids = ofKind.stream().map(Asset::id).toList();
            for (AssetValueRow entry : rows(household.id(), ids, range)) {
                entries.computeIfAbsent(entry.assetId(), id -> new ArrayList<>()).add(entry);
            }
        }
        String base = household.baseCurrency().getCurrencyCode();
        InvestmentBooks.Loaded books = books(household.id(), ofKind);
        List<AssetSeries> series = new ArrayList<>();
        List<Timeline> summed = new ArrayList<>();
        for (Asset asset : ofKind) {
            Timeline timeline =
                    timelineOf(asset, entries.getOrDefault(asset.id(), List.of()), books);
            series.add(series(asset, timeline, range));
            if (asset.currency().getCurrencyCode().equals(base)) {
                summed.add(timeline);
            }
        }
        List<Step> total =
                summed.isEmpty()
                        ? List.of()
                        : AssetValueHistoryCalculator.points(summed, start(range), end());
        return new KindHistory(kind, base, toPoints(total), series);
    }

    // ------------------------------------------------------------------------------- internals

    /** The entries a range needs: from its start on, and the value in effect at the start. */
    private List<AssetValueRow> rows(
            UUID householdId, List<UUID> assetIds, MetalHistoryRange range) {
        LocalDate from = start(range);
        return from == null
                ? values.findRows(householdId, assetIds)
                : values.findRowsFrom(householdId, assetIds, from);
    }

    private InvestmentBooks.Loaded books(UUID householdId, List<Asset> found) {
        List<Asset> fromHoldings = found.stream().filter(Asset::isValuedFromHoldings).toList();
        return fromHoldings.isEmpty()
                ? InvestmentBooks.Loaded.none()
                : investments.load(householdId, fromHoldings);
    }

    /**
     * An asset's value as steps: its entries, or for an investment valued from its holdings, its
     * entries before the first position's entry and then its holdings' value on each day it can
     * change (#99). A day on which something held had no price at all is not a point.
     */
    private static Timeline timelineOf(
            Asset asset, List<AssetValueRow> entries, InvestmentBooks.Loaded books) {
        Timeline typed = AssetValueHistoryCalculator.timeline(entries);
        InvestmentBook book = asset.isValuedFromHoldings() ? books.book(asset.id()) : null;
        if (book == null || book.firstEntryDate().isEmpty()) {
            return closed(asset, typed);
        }
        LocalDate first = book.firstEntryDate().get();
        List<Step> steps = new ArrayList<>();
        for (Step step : typed.steps()) {
            if (step.day().isBefore(first)) {
                steps.add(step);
            }
        }
        for (LocalDate day : book.changeDays().tailSet(first, true)) {
            Money value = book.valueOn(day).value();
            if (value != null) {
                steps.add(new Step(day, value.amount()));
            }
        }
        return closed(asset, new Timeline(steps));
    }

    /** A sold asset is worth nothing from the day it was sold; the line before is kept. */
    private static Timeline closed(Asset asset, Timeline timeline) {
        return asset.soldOn()
                .map(on -> AssetValueHistoryCalculator.closedOn(timeline, on))
                .orElse(timeline);
    }

    private AssetSeries series(Asset asset, Timeline timeline, MetalHistoryRange range) {
        return new AssetSeries(
                asset.id(),
                asset.name(),
                asset.kind(),
                asset.currency().getCurrencyCode(),
                toPoints(AssetValueHistoryCalculator.points(timeline, start(range), end())));
    }

    private static List<Point> toPoints(List<Step> steps) {
        return steps.stream().map(step -> new Point(step.day(), step.value())).toList();
    }

    /** The range's first day, or null for all of it. */
    private LocalDate start(MetalHistoryRange range) {
        if (range == MetalHistoryRange.ALL) {
            return null;
        }
        Instant now = clock.instant();
        ZoneId zone = clock.getZone();
        LocalDate from = LocalDate.ofInstant(range.from(now, zone), zone);
        return from.isAfter(end()) ? end() : from;
    }

    /** Today, the latest day any entry may carry, so the current value is always the last point. */
    private LocalDate end() {
        return HouseholdDay.latestToday(clock.instant());
    }

    private static AssetKind parseKind(String text) {
        AssetKind kind = null;
        if (text != null) {
            for (AssetKind candidate : AssetKind.values()) {
                if (candidate.name().equals(text.strip().toUpperCase(Locale.ROOT))) {
                    kind = candidate;
                }
            }
        }
        if (kind == null) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "kind is one of PROPERTY, VEHICLE, INVESTMENT, OTHER",
                    Map.of("field", "kind"));
        }
        if (kind == AssetKind.PRECIOUS_METAL) {
            throw AssetValueEntryService.metalRefused();
        }
        return kind;
    }
}
