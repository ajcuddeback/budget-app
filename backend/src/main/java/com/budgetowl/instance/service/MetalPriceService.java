package com.budgetowl.instance.service;

import com.budgetowl.common.jobs.BackgroundJobs;
import com.budgetowl.common.jobs.JobRecorder;
import com.budgetowl.common.jobs.JobResult;
import com.budgetowl.config.MetalPriceProperties;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.instance.domain.Metal;
import com.budgetowl.instance.domain.MetalPrice;
import com.budgetowl.instance.domain.MetalPriceReading;
import com.budgetowl.instance.persistence.InstanceSettingsRepository;
import com.budgetowl.instance.persistence.MetalPriceReadingRepository;
import com.budgetowl.instance.persistence.MetalPriceRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Spot prices: the stored ones, and the background refresh that adds to them (ADR-0050).
 *
 * <p><b>With the administrator's switch off, nothing here makes a request.</b> {@link
 * #refreshIfDue} reads the switch first and returns. With it on, each of the four metals is fetched
 * when it has not been asked for in {@code refreshAfter}, successfully or not — all four whether or
 * not anybody holds them, so the requests say nothing about the holdings — one at a time, outside
 * any transaction.
 *
 * <p><b>A price is judged before it is kept</b> ({@link #judge}): above zero, below 1,000,000, at
 * most eight decimals, and within a factor of two of the last price stored in the past week. A
 * refusal keeps the last good price. Nothing here logs a price: a refusal names the metal and a
 * fixed reason.
 */
@Service
public class MetalPriceService {

    /** A spot price at or above this per troy ounce is not a price. */
    static final BigDecimal MAXIMUM_PRICE = new BigDecimal("1000000");

    static final int MAXIMUM_SCALE = 8;

    /** How far a new price may move from the last one before it is refused as absurd. */
    static final BigDecimal MAXIMUM_RATIO = BigDecimal.TWO;

    /** A stored price older than this is not a reference for the ratio check. */
    static final Duration RATIO_WINDOW = Duration.ofDays(7);

    private static final Logger log = LoggerFactory.getLogger(MetalPriceService.class);

    private final MetalPriceRepository prices;
    private final MetalPriceReadingRepository readings;
    private final InstanceSettingsRepository settings;
    private final MembershipService memberships;
    private final MetalPriceSource source;
    private final MetalPriceProperties properties;
    private final TransactionTemplate transactions;
    private final Clock clock;

    /** The background check's record of its runs, for System health (ADR-0070). */
    private final JobRecorder job;

    /** The background check's key on the wire. */
    public static final String JOB_KEY = "METAL_PRICES";

    /** When each metal was last asked for, whatever the answer. */
    private final Map<Metal, Instant> triedAt = new ConcurrentHashMap<>();

    public MetalPriceService(
            MetalPriceRepository prices,
            InstanceSettingsRepository settings,
            MembershipService memberships,
            MetalPriceSource source,
            MetalPriceProperties properties,
            PlatformTransactionManager transactionManager,
            Clock clock,
            MetalPriceReadingRepository readings,
            BackgroundJobs jobs) {
        this.prices = prices;
        this.readings = readings;
        this.settings = settings;
        this.memberships = memberships;
        this.source = source;
        this.properties = properties;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
        this.job = jobs.register(JOB_KEY, properties.checkInterval());
    }

    /** What {@code GET /api/metal-prices} answers. No household data; any member may read it. */
    @Transactional(readOnly = true)
    public PricesView view(UUID actorId) {
        memberships.requireMembership(actorId);
        return new PricesView(isEnabled(), source.host(), latest());
    }

    /** Whether the administrator has switched live prices on. */
    @Transactional(readOnly = true)
    public boolean isEnabled() {
        return settings.findMetalPricesEnabled().orElse(false);
    }

    /** The host requests go to, for the admin console. */
    public String sourceHost() {
        return source.host();
    }

    /** Each metal's most recent stored price. A metal never fetched is absent. */
    @Transactional(readOnly = true)
    public Map<Metal, MetalPrice> latest() {
        Map<Metal, MetalPrice> found = new EnumMap<>(Metal.class);
        for (MetalPrice price : prices.findLatestPerMetal()) {
            found.put(price.metal(), price);
        }
        return found;
    }

    /** Every stored day from {@code from} on, and each metal's last day before it. */
    @Transactional(readOnly = true)
    public List<MetalPrice> historyFrom(LocalDate from) {
        return prices.findHistoryFrom(from);
    }

    /**
     * One stored spot price, whichever table it came from.
     *
     * @param at when the provider said it was true
     */
    public record SpotReading(Metal metal, Instant at, BigDecimal price) {}

    /**
     * Every stored price taken at or after {@code from}, oldest first (#80).
     *
     * @param detailed whether the full-detail readings are used as well as the daily rows. Off,
     *     only the daily rows are: the history of an instance with live prices switched off is
     *     daily.
     */
    @Transactional(readOnly = true)
    public List<SpotReading> spotReadings(Instant from, boolean detailed) {
        List<MetalPriceReading> raw =
                detailed
                        ? readings.findByKeyTakenAtGreaterThanEqualOrderByKeyTakenAtAsc(from)
                        : List.of();
        return merge(prices.findByTakenAtGreaterThanEqualOrderByTakenAtAsc(from), raw);
    }

    /**
     * The daily rows and the readings as one list, oldest first. A daily row is the last reading of
     * its day, so where a reading was taken at the same moment the row is that reading and is
     * counted once. A row with no reading is a price from before readings were kept, or one that
     * was compressed, and stands alone.
     */
    static List<SpotReading> merge(List<MetalPrice> daily, List<MetalPriceReading> raw) {
        Set<MetalPriceReading.Key> seen = new HashSet<>();
        List<SpotReading> merged = new ArrayList<>(daily.size() + raw.size());
        for (MetalPriceReading reading : raw) {
            seen.add(new MetalPriceReading.Key(reading.metal(), reading.takenAt()));
            merged.add(new SpotReading(reading.metal(), reading.takenAt(), reading.price()));
        }
        for (MetalPrice row : daily) {
            if (!seen.contains(new MetalPriceReading.Key(row.metal(), row.takenAt()))) {
                merged.add(new SpotReading(row.metal(), row.takenAt(), row.price()));
            }
        }
        merged.sort(Comparator.comparing(SpotReading::at).thenComparing(SpotReading::metal));
        return List.copyOf(merged);
    }

    /**
     * The background check's whole job. Not transactional: the outbound calls happen between short
     * transactions, never inside one.
     *
     * @return how many prices were stored
     */
    public int refreshIfDue() {
        return job.run(this::refresh, Refresh::result).stored();
    }

    /**
     * What one pass of the background check did. A refusal counts as a failure here: the price was
     * not kept, and an operator seeing "worked" while prices stop moving would be misled.
     */
    record Refresh(boolean enabled, int stored, int failed) {

        JobResult result() {
            if (!enabled) {
                return JobResult.SKIPPED;
            }
            if (failed == 0) {
                return JobResult.SUCCEEDED;
            }
            return stored == 0 ? JobResult.FAILED : JobResult.PARTLY_FAILED;
        }
    }

    private Refresh refresh() {
        if (!isEnabled()) {
            return new Refresh(false, 0, 0);
        }
        int stored = 0;
        int failed = 0;
        for (Metal metal : Metal.values()) {
            if (!isDue(metal)) {
                continue;
            }
            if (fetchAndStore(metal)) {
                stored++;
            } else {
                failed++;
            }
        }
        return new Refresh(true, stored, failed);
    }

    /**
     * A metal is asked for at most once per {@code refreshAfter}, whatever came of the last try —
     * stored, refused or failed — so the admin console's "at most every 4 hours" holds while the
     * provider is down too. After a restart the stored price's fetch time stands in for the try.
     */
    private boolean isDue(Metal metal) {
        Instant now = clock.instant();
        Instant tried = triedAt.get(metal);
        if (tried != null && tried.plus(properties.refreshAfter()).isAfter(now)) {
            return false;
        }
        Optional<MetalPrice> last =
                transactions.execute(status -> prices.findFirstByKeyMetalOrderByKeyDayDesc(metal));
        return last == null
                || last.isEmpty()
                || !last.get().fetchedAt().plus(properties.refreshAfter()).isAfter(now);
    }

    /**
     * One try. Any failure, including one nobody foresaw, is logged by metal and the exception's
     * type only, and counts as the try: it is not repeated until {@code refreshAfter} has passed.
     */
    private boolean fetchAndStore(Metal metal) {
        triedAt.put(metal, clock.instant());
        try {
            MetalPriceSource.Quote quote = source.fetch(metal);
            return Boolean.TRUE.equals(transactions.execute(status -> keep(quote)));
        } catch (MetalPriceSource.Unavailable unavailable) {
            log.warn("metal price not fetched metal={} reason={}", metal, unavailable.getMessage());
            return false;
        } catch (RuntimeException unexpected) {
            log.warn(
                    "metal price not fetched metal={} reason=unexpected type={}",
                    metal,
                    unexpected.getClass().getSimpleName());
            return false;
        }
    }

    private boolean keep(MetalPriceSource.Quote quote) {
        Optional<MetalPrice> last = prices.findFirstByKeyMetalOrderByKeyDayDesc(quote.metal());
        Instant now = clock.instant();
        Optional<String> refusal = judge(quote.pricePerOunce(), last, now);
        if (refusal.isPresent()) {
            log.warn("metal price refused metal={} reason={}", quote.metal(), refusal.get());
            return false;
        }
        LocalDate day = LocalDate.ofInstant(quote.takenAt(), clock.getZone());
        MetalPrice.Key key = new MetalPrice.Key(quote.metal(), day);
        Optional<MetalPrice> sameDay = prices.findByKey(key);
        if (sameDay.isPresent()) {
            sameDay.get().replaceWith(quote.pricePerOunce(), quote.takenAt(), now);
        } else {
            prices.save(
                    MetalPrice.of(quote.metal(), day, quote.pricePerOunce(), quote.takenAt(), now));
        }
        // Every accepted price is kept in full detail (#80); the daily row above stays what the
        // rest
        // of the app reads. The same moment fetched twice is one reading.
        MetalPriceReading.Key readingKey =
                new MetalPriceReading.Key(quote.metal(), quote.takenAt());
        if (!readings.existsByKey(readingKey)) {
            readings.save(
                    MetalPriceReading.of(
                            quote.metal(), quote.takenAt(), quote.pricePerOunce(), now));
        }
        log.info("metal price stored metal={} day={}", quote.metal(), day);
        return true;
    }

    /**
     * Why this price is not believable, or empty when it is.
     *
     * @param last the most recent stored price, the reference for the ratio check while it is
     *     recent enough to be one
     */
    static Optional<String> judge(BigDecimal price, Optional<MetalPrice> last, Instant now) {
        // Sign and size first: both compare without building a number, so a huge exponent is
        // refused before setScale could expand it. The source refuses exponents already; this
        // keeps the judgement safe for any caller.
        if (price.signum() <= 0) {
            return Optional.of("not-positive");
        }
        if (price.compareTo(MAXIMUM_PRICE) >= 0) {
            return Optional.of("too-large");
        }
        if (price.scale() > MAXIMUM_SCALE && price.stripTrailingZeros().scale() > MAXIMUM_SCALE) {
            return Optional.of("too-precise");
        }
        // Judged as it will be stored, at four places, so the CHECK can never be the one to refuse.
        BigDecimal stored = price.setScale(4, RoundingMode.HALF_EVEN);
        if (stored.signum() <= 0) {
            return Optional.of("not-positive");
        }
        if (stored.compareTo(MAXIMUM_PRICE) >= 0) {
            return Optional.of("too-large");
        }
        if (last.isPresent() && last.get().takenAt().plus(RATIO_WINDOW).isAfter(now)) {
            BigDecimal previous = last.get().price();
            if (price.compareTo(previous.multiply(MAXIMUM_RATIO)) > 0
                    || price.multiply(MAXIMUM_RATIO).compareTo(previous) < 0) {
                return Optional.of("implausible-move");
            }
        }
        return Optional.empty();
    }

    /**
     * What any member may know about prices.
     *
     * @param source the host requests go to, so a screen can say where a price came from
     */
    public record PricesView(boolean enabled, String source, Map<Metal, MetalPrice> latest) {

        public PricesView {
            latest = Map.copyOf(latest);
        }
    }
}
