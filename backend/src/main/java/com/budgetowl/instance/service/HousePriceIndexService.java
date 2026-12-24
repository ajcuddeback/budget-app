package com.budgetowl.instance.service;

import com.budgetowl.config.HousePriceIndexProperties;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.instance.domain.HousePriceArea;
import com.budgetowl.instance.domain.HousePricePlace;
import com.budgetowl.instance.domain.HousePriceSeries;
import com.budgetowl.instance.domain.IndexQuarter;
import com.budgetowl.instance.persistence.HousePriceIndexStore;
import com.budgetowl.instance.persistence.HousePriceIndexStore.Refresh;
import com.budgetowl.instance.persistence.InstanceSettingsRepository;
import com.budgetowl.instance.service.HousePriceIndexFile.Contents;
import com.budgetowl.instance.service.HousePriceIndexFile.Place;
import com.budgetowl.instance.service.HousePriceIndexFile.Series;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The house price index: the stored one, and the monthly download that replaces it (ADR-0072).
 *
 * <p><b>With the administrator's switch off, nothing here makes a request.</b> With it on, the file
 * is downloaded when the last download stored was {@code refreshAfter} ago (a month), or the last
 * try failed {@code retryAfter} ago (a day), or the administrator has just switched it on. Every
 * try counts, whatever came of it. The download runs outside any transaction.
 *
 * <p><b>A file is judged before any of it is kept.</b> It must cover at least {@link
 * #MINIMUM_STATE_SERIES} state and {@link #MINIMUM_METRO_SERIES} metro series, or it is refused
 * whole. Each series is then judged on its own ({@link #plausible}), and one that fails keeps the
 * stored series for that place. A series the file does not carry is kept as stored. So a failed,
 * short or strange download never takes away the index a home already follows.
 */
@Service
public class HousePriceIndexService {

    /** Every state and DC has a purchase-only series. Fewer means the file is not the index. */
    static final int MINIMUM_STATE_SERIES = 50;

    /** About 400 metro areas have an all-transactions series. */
    static final int MINIMUM_METRO_SERIES = 100;

    /**
     * The most a series may move in one quarter. House prices have never moved this far in a
     * quarter in any area FHFA covers; a step this large is a broken file.
     */
    static final BigDecimal MAXIMUM_STEP = new BigDecimal("1.5");

    /** The most a quarter already stored may be revised by. FHFA's revisions are a few percent. */
    static final BigDecimal MAXIMUM_REVISION = new BigDecimal("1.25");

    private static final Logger log = LoggerFactory.getLogger(HousePriceIndexService.class);

    private final HousePriceIndexStore store;
    private final InstanceSettingsRepository settings;
    private final MembershipService memberships;
    private final HousePriceIndexSource source;
    private final HousePriceIndexProperties properties;
    private final TransactionTemplate transactions;
    private final Clock clock;

    public HousePriceIndexService(
            HousePriceIndexStore store,
            InstanceSettingsRepository settings,
            MembershipService memberships,
            HousePriceIndexSource source,
            HousePriceIndexProperties properties,
            PlatformTransactionManager transactionManager,
            Clock clock) {
        this.store = store;
        this.settings = settings;
        this.memberships = memberships;
        this.source = source;
        this.properties = properties;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /**
     * What {@code GET /api/house-price-index} answers: whether it is on, and the areas a home may
     * follow. No household data; any member may read it.
     *
     * @param latest the most recent quarter stored, or null before the first download
     */
    public record IndexView(
            boolean enabled,
            String source,
            Instant loadedAt,
            IndexQuarter latest,
            List<HousePricePlace> places) {}

    @Transactional(readOnly = true)
    public IndexView view(UUID actorId) {
        memberships.requireMembership(actorId);
        return new IndexView(
                isEnabled(),
                source.host(),
                store.refresh().loadedAt(),
                store.latestQuarter().orElse(null),
                store.places());
    }

    @Transactional(readOnly = true)
    public boolean isEnabled() {
        return settings.findHousePriceIndexEnabled().orElse(false);
    }

    /** The host the file comes from, for the admin console. */
    public String sourceHost() {
        return source.host();
    }

    /** When the index was last stored, for the admin console. Null for never. */
    @Transactional(readOnly = true)
    public Instant loadedAt() {
        return store.refresh().loadedAt();
    }

    /** The administrator has switched the index on: download at the next check, not in a month. */
    @Transactional
    public void switchedOn() {
        store.due(clock.instant());
    }

    @Transactional(readOnly = true)
    public Optional<String> placeName(HousePriceArea area, String placeId) {
        return store.name(area, placeId);
    }

    @Transactional(readOnly = true)
    public Map<String, String> placeNames(HousePriceArea area, List<String> placeIds) {
        return store.names(area, placeIds);
    }

    /** One place's stored index under one series, oldest first; empty when none is stored. */
    @Transactional(readOnly = true)
    public TreeMap<IndexQuarter, BigDecimal> series(
            HousePriceArea area, String placeId, HousePriceSeries series) {
        return store.series(area, placeId, series);
    }

    /**
     * The series a home in this place, valued as of a day in {@code from}, follows: purchase-only
     * when it reaches back to that quarter, else all-transactions when that does. Empty when
     * neither does; a quarter after the latest stored one is reached by any series.
     */
    @Transactional(readOnly = true)
    public Optional<HousePriceSeries> seriesFor(
            HousePriceArea area, String placeId, IndexQuarter from) {
        for (HousePriceSeries candidate : HousePriceSeries.values()) {
            TreeMap<IndexQuarter, BigDecimal> points = store.series(area, placeId, candidate);
            if (!points.isEmpty() && !points.firstKey().isAfter(from)) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }

    /** What one wake of the background check came to. */
    public enum Download {
        /** The switch is off: nothing was asked. */
        OFF,
        /** On, and the last download is recent enough. */
        NOT_DUE,
        /** A file was downloaded and at least one series stored. */
        STORED,
        /** The download failed, or the file was refused whole. The stored index stands. */
        FAILED
    }

    /** The background check. Downloads when due and the switch is on; otherwise does nothing. */
    public Download downloadIfDue() {
        if (!isEnabled()) {
            return Download.OFF;
        }
        Instant now = clock.instant();
        Refresh refresh = store.refresh();
        if (!isDue(refresh, now)) {
            return Download.NOT_DUE;
        }
        transactions.executeWithoutResult(status -> store.tried(now));
        Contents contents;
        try {
            contents = source.download();
        } catch (HousePriceIndexSource.Unavailable unavailable) {
            log.warn(
                    "house price index download failed reason={} host={}",
                    unavailable.getMessage(),
                    source.host());
            return Download.FAILED;
        }
        Integer stored = transactions.execute(status -> keep(contents, now));
        return stored != null && stored > 0 ? Download.STORED : Download.FAILED;
    }

    /** Due when asked for, when never tried, or when its interval since the last try has passed. */
    boolean isDue(Refresh refresh, Instant now) {
        if (refresh.dueAt() != null || refresh.triedAt() == null) {
            return true;
        }
        boolean lastWorked =
                refresh.loadedAt() != null && !refresh.loadedAt().isBefore(refresh.triedAt());
        Instant next =
                refresh.triedAt()
                        .plus(lastWorked ? properties.refreshAfter() : properties.retryAfter());
        return !now.isBefore(next);
    }

    /**
     * Stores what passes, in the caller's transaction.
     *
     * @return how many series were stored; zero when the file was refused whole
     */
    int keep(Contents contents, Instant now) {
        if (contents.count(HousePriceArea.STATE) < MINIMUM_STATE_SERIES
                || contents.count(HousePriceArea.METRO) < MINIMUM_METRO_SERIES) {
            log.warn("house price index refused reason=incomplete host={}", source.host());
            return 0;
        }
        int stored = 0;
        int refused = 0;
        for (Map.Entry<Place, String> place : contents.names().entrySet()) {
            store.place(place.getKey().area(), place.getKey().placeId(), place.getValue(), now);
        }
        for (Map.Entry<Series, TreeMap<IndexQuarter, BigDecimal>> entry :
                contents.series().entrySet()) {
            Series key = entry.getKey();
            TreeMap<IndexQuarter, BigDecimal> current =
                    store.series(key.place().area(), key.place().placeId(), key.series());
            if (!plausible(entry.getValue(), current)) {
                refused++;
                continue;
            }
            store.replace(
                    key.place().area(), key.place().placeId(), key.series(), entry.getValue(), now);
            stored++;
        }
        store.loaded(now);
        log.info(
                "house price index stored series={} refused={} host={}",
                stored,
                refused,
                source.host());
        return stored;
    }

    /**
     * Whether a series from the file may replace the stored one: no quarter moves more than {@link
     * #MAXIMUM_STEP} from the quarter just before it, and no quarter already stored is revised by
     * more than {@link #MAXIMUM_REVISION}, either way.
     */
    static boolean plausible(
            TreeMap<IndexQuarter, BigDecimal> incoming, TreeMap<IndexQuarter, BigDecimal> stored) {
        Map.Entry<IndexQuarter, BigDecimal> previous = null;
        for (Map.Entry<IndexQuarter, BigDecimal> point : incoming.entrySet()) {
            // Only quarters next to each other: across a gap, prices may have moved further.
            if (previous != null
                    && previous.getKey().isFollowedBy(point.getKey())
                    && !within(point.getValue(), previous.getValue(), MAXIMUM_STEP)) {
                return false;
            }
            previous = point;
        }
        for (Map.Entry<IndexQuarter, BigDecimal> known : stored.entrySet()) {
            BigDecimal revised = incoming.get(known.getKey());
            if (revised != null && !within(revised, known.getValue(), MAXIMUM_REVISION)) {
                return false;
            }
        }
        return true;
    }

    /** {@code value} is within a factor of {@code ratio} of {@code reference}, either way. */
    static boolean within(BigDecimal value, BigDecimal reference, BigDecimal ratio) {
        BigDecimal quotient = value.divide(reference, MathContext.DECIMAL64);
        return quotient.compareTo(ratio) <= 0
                && quotient.compareTo(BigDecimal.ONE.divide(ratio, MathContext.DECIMAL64)) >= 0;
    }
}
