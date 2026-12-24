package com.budgetowl.asset.service;

import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.domain.AssetValue;
import com.budgetowl.asset.domain.AssetValueSource;
import com.budgetowl.asset.persistence.AssetRepository;
import com.budgetowl.asset.persistence.AssetValueRepository;
import com.budgetowl.asset.persistence.IndexFollowers;
import com.budgetowl.asset.persistence.IndexFollowers.Follower;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.jobs.BackgroundJobs;
import com.budgetowl.common.jobs.JobRecorder;
import com.budgetowl.common.jobs.JobResult;
import com.budgetowl.config.HousePriceIndexProperties;
import com.budgetowl.instance.domain.HousePriceArea;
import com.budgetowl.instance.domain.HousePriceSeries;
import com.budgetowl.instance.domain.IndexQuarter;
import com.budgetowl.instance.service.HousePriceIndexService;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A home's value from the house price index (#150, #63; docs/features/assets.md, ADR-0072).
 *
 * <p><b>The rule.</b> A home that follows the index starts from its <em>newest typed value</em>,
 * the anchor. For every quarter the stored index has after the anchor's, it is worth anchor × (that
 * quarter's index ÷ the anchor quarter's index), rounded half-even to the currency's minor unit
 * once. Each is a value entry with source {@code INDEX}, dated the quarter's last day, so value
 * history, equity, net worth and its history read it as any value entry. Those entries are the
 * estimate's own: each refresh rewrites the ones after the anchor to match the index as FHFA now
 * publishes it, and touches nothing else.
 *
 * <p><b>A typed value always wins</b> ({@link #typed}). A value typed as the newest one removes the
 * estimates from its day on and stops the estimate, until the household starts it again.
 *
 * <p><b>A refresh is bounded</b>: one that would move the newest estimate by more than {@link
 * #MAXIMUM_CHANGE} either way from the one already recorded is held back, keeping the recorded
 * estimates, and says so on the home. A failed or missing download changes nothing, so a home keeps
 * its last estimate and its date, never zero.
 *
 * <p>Nothing here logs a value or a place: lines carry ids.
 */
@Service
public class HomeIndexService {

    /** The job's name on System health (ADR-0070). */
    public static final String JOB_KEY = "HOUSE_PRICE_INDEX";

    /** How far one refresh may move a home's newest estimate before it is held back. */
    static final BigDecimal MAXIMUM_CHANGE = new BigDecimal("1.25");

    private static final Logger log = LoggerFactory.getLogger(HomeIndexService.class);

    private final AssetRepository assets;
    private final AssetValueRepository values;
    private final IndexFollowers followers;
    private final HousePriceIndexService index;
    private final TransactionTemplate transactions;
    private final JobRecorder job;
    private final Clock clock;

    public HomeIndexService(
            AssetRepository assets,
            AssetValueRepository values,
            IndexFollowers followers,
            HousePriceIndexService index,
            PlatformTransactionManager transactionManager,
            BackgroundJobs jobs,
            HousePriceIndexProperties properties,
            Clock clock) {
        this.assets = assets;
        this.values = values;
        this.followers = followers;
        this.index = index;
        this.transactions = new TransactionTemplate(transactionManager);
        this.job = jobs.register(JOB_KEY, properties.checkInterval());
        this.clock = clock;
    }

    /** One estimate: a home's value on the last day of a quarter. */
    record Estimate(LocalDate day, Money value) {}

    /** What a refresh of one home came to. */
    enum Outcome {
        /** The recorded estimates already match the index. */
        UNCHANGED,
        UPDATED,
        /** The sanity bound refused the change; the recorded estimates were kept. */
        HELD_BACK,
        /** No typed value or no stored series to estimate from; nothing was changed. */
        NO_DATA
    }

    // ------------------------------------------------------------------------------ the rule

    /**
     * Every estimate the index gives a home, oldest first: one per stored quarter after the
     * anchor's quarter, up to {@code today} and before the day it was sold. Empty while the index
     * has no quarter after the anchor's, or none for the anchor's quarter itself.
     */
    static List<Estimate> estimates(
            Money anchor,
            LocalDate anchoredOn,
            TreeMap<IndexQuarter, BigDecimal> series,
            LocalDate soldOn,
            LocalDate today) {
        IndexQuarter from = IndexQuarter.of(anchoredOn);
        BigDecimal base = series.get(from);
        List<Estimate> estimates = new ArrayList<>();
        if (base == null) {
            return estimates;
        }
        int minor = Math.max(anchor.currency().getDefaultFractionDigits(), 0);
        for (Map.Entry<IndexQuarter, BigDecimal> point : series.tailMap(from, false).entrySet()) {
            LocalDate day = point.getKey().lastDay();
            if (day.isAfter(today) || (soldOn != null && !day.isBefore(soldOn))) {
                break;
            }
            BigDecimal value =
                    anchor.amount()
                            .multiply(point.getValue())
                            .divide(base, minor, RoundingMode.HALF_EVEN);
            estimates.add(new Estimate(day, Money.of(value, anchor.currency())));
        }
        return estimates;
    }

    // ------------------------------------------------------------------------- household writes

    /**
     * Starts a home following the index for a place, from its newest typed value, and records the
     * estimates at once (no download: the stored index). The caller holds the home's row lock, has
     * checked the role, and saves the home.
     *
     * @throws InvalidRequestException {@code house-price-index-off}, {@code
     *     house-price-index-no-data}, or {@code validation-failed} for anything but an unsold home
     *     with a typed value
     */
    void follow(Asset asset, HousePriceArea area, String placeId) {
        if (asset.kind() != AssetKind.PROPERTY) {
            throw invalid("only a home follows the house price index", "estimate");
        }
        if (asset.soldOn().isPresent()) {
            throw invalid("a sold home does not follow the house price index", "estimate");
        }
        if (area == null) {
            throw invalid("indexArea is required", "indexArea");
        }
        if (!area.isPlaceId(placeId)) {
            throw invalid("not an area the house price index covers", "indexPlaceId");
        }
        if (!index.isEnabled()) {
            throw new InvalidRequestException(
                    ErrorCode.HOUSE_PRICE_INDEX_OFF,
                    "the house price index is switched off on this instance",
                    Map.of("field", "estimate"));
        }
        AssetValue anchor =
                newestTyped(asset)
                        .orElseThrow(() -> invalid("a home needs a value to start from", "value"));
        HousePriceSeries series =
                index.seriesFor(area, placeId, IndexQuarter.of(anchor.valueAsOf()))
                        .orElseThrow(
                                () ->
                                        new InvalidRequestException(
                                                ErrorCode.HOUSE_PRICE_INDEX_NO_DATA,
                                                "the index does not cover this area at this date",
                                                Map.of(
                                                        "field",
                                                        index.placeName(area, placeId).isPresent()
                                                                ? "valueAsOf"
                                                                : "indexPlaceId")));
        asset.followHousePriceIndex(area, placeId, series);
        reestimate(asset, false);
    }

    /**
     * A typed value was recorded. If it is the home's newest typed value it wins: the estimates
     * from its day on are removed, and the estimate stops until the household starts it again
     * (#63). An older one is history and changes nothing. The caller holds the row lock.
     */
    void typed(Asset asset, LocalDate on) {
        if (asset.kind() != AssetKind.PROPERTY) {
            return;
        }
        Optional<AssetValue> newest = newestTyped(asset);
        if (newest.isPresent() && newest.get().valueAsOf().isAfter(on)) {
            return;
        }
        for (AssetValue estimate : indexEntries(asset)) {
            if (!estimate.valueAsOf().isBefore(on)) {
                values.delete(estimate);
            }
        }
        if (asset.followsHousePriceIndex()) {
            asset.stopEstimating();
            log.info(
                    "home index stopped by a typed value householdId={} assetId={}",
                    asset.householdId(),
                    asset.id());
        }
    }

    /**
     * Whether deleting this entry may go ahead, and what goes with it. An estimate cannot be
     * deleted while the home follows the index; deleting the anchor stops the estimate and takes
     * the estimates made from it. The caller holds the row lock.
     *
     * @return the estimates to delete along with the entry; empty for anything else
     * @throws ConflictException {@code asset-value-estimated}
     */
    List<AssetValue> deleting(Asset asset, AssetValue entry) {
        if (asset.kind() != AssetKind.PROPERTY) {
            return List.of();
        }
        if (entry.source() == AssetValueSource.INDEX) {
            if (asset.followsHousePriceIndex()) {
                throw new ConflictException(
                        ErrorCode.ASSET_VALUE_ESTIMATED,
                        "an estimate cannot be deleted while the home follows the index");
            }
            return List.of();
        }
        Optional<AssetValue> anchor = newestTyped(asset);
        if (!asset.followsHousePriceIndex()
                || anchor.isEmpty()
                || !Objects.equals(anchor.get().id(), entry.id())) {
            return List.of();
        }
        asset.stopEstimating();
        return indexEntries(asset).stream()
                .filter(estimate -> estimate.valueAsOf().isAfter(entry.valueAsOf()))
                .toList();
    }

    /** FHFA's names for the areas these assets follow or followed: one query per area. */
    Map<HousePriceArea, Map<String, String>> placeNames(List<Asset> found) {
        Map<HousePriceArea, List<String>> wanted = new HashMap<>();
        for (Asset asset : found) {
            if (asset.indexArea().isPresent() && asset.indexPlaceId().isPresent()) {
                wanted.computeIfAbsent(asset.indexArea().get(), area -> new ArrayList<>())
                        .add(asset.indexPlaceId().get());
            }
        }
        Map<HousePriceArea, Map<String, String>> names = new HashMap<>();
        wanted.forEach((area, ids) -> names.put(area, index.placeNames(area, ids)));
        return names;
    }

    // ---------------------------------------------------------------------------- the refresh

    /**
     * The background job: downloads the index when it is due and, when a download was stored,
     * re-estimates every home that follows it. A System health job ({@link #JOB_KEY}): switched
     * off, each wake is recorded as skipped, which the page shows as Off.
     *
     * @return how many homes' estimates changed
     */
    public int refresh() {
        return job.run(this::refreshNow, Refresh::result).changed();
    }

    /** What one wake did, as System health reads it. */
    record Refresh(HousePriceIndexService.Download download, int changed, int failed) {

        JobResult result() {
            return switch (download) {
                case OFF -> JobResult.SKIPPED;
                case NOT_DUE -> JobResult.SUCCEEDED;
                case FAILED -> JobResult.FAILED;
                case STORED -> failed == 0 ? JobResult.SUCCEEDED : JobResult.PARTLY_FAILED;
            };
        }
    }

    private Refresh refreshNow() {
        HousePriceIndexService.Download download = index.downloadIfDue();
        if (download != HousePriceIndexService.Download.STORED) {
            return new Refresh(download, 0, 0);
        }
        Totals totals = refreshEach();
        return new Refresh(download, totals.changed(), totals.failed());
    }

    private record Totals(int changed, int failed) {}

    /** Re-estimates every home that follows the index, each in its own transaction. */
    private Totals refreshEach() {
        int changed = 0;
        int failures = 0;
        for (Follower follower : followers.all()) {
            try {
                Outcome outcome = transactions.execute(status -> refreshOne(follower));
                if (outcome == Outcome.UPDATED) {
                    changed++;
                }
            } catch (RuntimeException failed) {
                failures++;
                // One home that cannot be re-estimated must not stop the rest. Its estimates are
                // unchanged, and the next refresh tries again.
                log.warn(
                        "home index refresh failed householdId={} assetId={} error={}",
                        follower.householdId(),
                        follower.assetId(),
                        failed.getClass().getSimpleName());
            }
        }
        return new Totals(changed, failures);
    }

    private Outcome refreshOne(Follower follower) {
        Asset asset =
                assets.findByIdAndHouseholdIdForUpdate(follower.assetId(), follower.householdId())
                        .orElse(null);
        if (asset == null || !asset.followsHousePriceIndex() || asset.soldOn().isPresent()) {
            return Outcome.UNCHANGED;
        }
        Outcome outcome = reestimate(asset, true);
        if (outcome == Outcome.HELD_BACK) {
            log.warn(
                    "home index refresh held back householdId={} assetId={}",
                    asset.householdId(),
                    asset.id());
        }
        assets.saveAndFlush(asset);
        return outcome;
    }

    /**
     * Rewrites a home's estimates after its anchor to match the stored index. The caller holds the
     * row lock and saves the home.
     *
     * @param bounded whether the sanity bound applies: a refresh, not the household starting it
     */
    Outcome reestimate(Asset asset, boolean bounded) {
        Optional<AssetValue> anchor = newestTyped(asset);
        HousePriceArea area = asset.indexArea().orElse(null);
        String placeId = asset.indexPlaceId().orElse(null);
        HousePriceSeries chosen = asset.indexSeries().orElse(null);
        if (anchor.isEmpty() || area == null || placeId == null || chosen == null) {
            return Outcome.NO_DATA;
        }
        TreeMap<IndexQuarter, BigDecimal> series = index.series(area, placeId, chosen);
        if (series.isEmpty()) {
            return Outcome.NO_DATA;
        }
        LocalDate anchoredOn = anchor.get().valueAsOf();
        List<Estimate> wanted =
                estimates(
                        Money.of(anchor.get().value(), asset.currency()),
                        anchoredOn,
                        series,
                        asset.soldOn().orElse(null),
                        LocalDate.now(clock).plusDays(1));

        Map<LocalDate, AssetValue> recorded = new HashMap<>();
        AssetValue newestRecorded = null;
        for (AssetValue estimate : indexEntries(asset)) {
            if (estimate.valueAsOf().isAfter(anchoredOn)) {
                recorded.put(estimate.valueAsOf(), estimate);
                newestRecorded = estimate;
            }
        }
        if (bounded && newestRecorded != null && !wanted.isEmpty()) {
            BigDecimal next = wanted.getLast().value().amount();
            if (!within(next, newestRecorded.value())) {
                asset.holdBackIndex(true);
                return Outcome.HELD_BACK;
            }
        }
        asset.holdBackIndex(false);

        boolean changed = false;
        Map<LocalDate, Estimate> byDay = new HashMap<>();
        wanted.forEach(estimate -> byDay.put(estimate.day(), estimate));
        for (AssetValue estimate : recorded.values()) {
            if (!byDay.containsKey(estimate.valueAsOf())) {
                values.delete(estimate);
                changed = true;
            }
        }
        long count = values.countByHouseholdIdAndAssetId(asset.householdId(), asset.id());
        for (Estimate estimate : wanted) {
            AssetValue existing = recorded.get(estimate.day());
            if (existing == null) {
                if (count >= AssetService.MAXIMUM_VALUES_PER_ASSET) {
                    log.warn(
                            "home index estimate skipped at the value cap householdId={}"
                                    + " assetId={}",
                            asset.householdId(),
                            asset.id());
                    break;
                }
                values.saveAndFlush(AssetValue.fromIndex(asset, estimate.value(), estimate.day()));
                count++;
                changed = true;
            } else if (existing.value().compareTo(estimate.value().amount()) != 0) {
                existing.revalue(asset, estimate.value());
                values.saveAndFlush(existing);
                changed = true;
            }
        }
        if (changed) {
            asset.touch(clock.instant());
        }
        return changed ? Outcome.UPDATED : Outcome.UNCHANGED;
    }

    /** The home's newest typed value: by day, then by when it was typed. */
    Optional<AssetValue> newestTyped(Asset asset) {
        List<AssetValue> typed =
                values.findBySource(asset.householdId(), asset.id(), AssetValueSource.MANUAL);
        return typed.isEmpty() ? Optional.empty() : Optional.of(typed.getLast());
    }

    private List<AssetValue> indexEntries(Asset asset) {
        return values.findBySource(asset.householdId(), asset.id(), AssetValueSource.INDEX);
    }

    static boolean within(BigDecimal value, BigDecimal reference) {
        if (reference.signum() == 0) {
            return value.signum() == 0;
        }
        BigDecimal ratio = value.divide(reference, MathContext.DECIMAL64);
        return ratio.compareTo(MAXIMUM_CHANGE) <= 0
                && ratio.compareTo(BigDecimal.ONE.divide(MAXIMUM_CHANGE, MathContext.DECIMAL64))
                        >= 0;
    }

    private static InvalidRequestException invalid(String detail, String field) {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED, detail, Map.of("field", field));
    }
}
