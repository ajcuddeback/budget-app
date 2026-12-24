package com.budgetowl.instance.service;

import com.budgetowl.common.jobs.BackgroundJobs;
import com.budgetowl.common.jobs.JobRecorder;
import com.budgetowl.common.jobs.JobResult;
import com.budgetowl.config.SecurityPriceProperties;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.instance.domain.SecurityPrice;
import com.budgetowl.instance.persistence.HeldTickers;
import com.budgetowl.instance.persistence.InstanceSettingsRepository;
import com.budgetowl.instance.persistence.SecurityPriceCandidates;
import com.budgetowl.instance.persistence.SecurityPriceRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Closing prices for investment tickers: the stored ones, and the background refresh that adds to
 * them (ADR-0071).
 *
 * <p><b>Nothing here makes a request unless the administrator's switch is on AND the self-hoster
 * has set a key.</b> {@link #refreshIfDue} checks both first and returns. With both, it asks for
 * each ticker held today in a USD investment valued from its holdings, when it has not been asked
 * for in {@code refreshAfter}, successfully or not, one at a time, outside any transaction, at most
 * {@code perRun} a wake and {@code perDay} in any 24 hours.
 *
 * <p><b>A price is judged before it is kept</b> ({@link #judge}). A refusal keeps the last good
 * price. Nothing here logs a ticker or a price: a ticker says what a household holds.
 *
 * <p>The background check is a System health job ({@link #JOB_KEY}, ADR-0070). Switched off, or
 * with no key, each wake is recorded as {@link JobResult#SKIPPED}, which the page shows as Off.
 */
@Service
public class SecurityPriceService {

    static final BigDecimal MAXIMUM_PRICE = new BigDecimal("1000000");

    static final int MAXIMUM_SCALE = 8;

    /** A move past ten times, either way, within a week is refused as implausible. */
    static final BigDecimal MAXIMUM_RATIO = BigDecimal.TEN;

    static final Duration RATIO_WINDOW = Duration.ofDays(7);

    /** Agreeing first prices, on this many days, that override a typed or bank price. */
    static final int OVERRIDE_DAYS = 3;

    /** How far apart those may be: the highest at most this times the lowest. */
    static final BigDecimal OVERRIDE_SPREAD = new BigDecimal("1.5");

    /** How far back those are looked for. */
    static final Duration OVERRIDE_WINDOW = Duration.ofDays(14);

    /** How recent a typed or bank price must be to judge a ticker's first closing price. */
    static final Duration ANCHOR_WINDOW = Duration.ofDays(30);

    private static final Duration DAY = Duration.ofHours(24);

    /** This job's key on the wire (System health, ADR-0070). */
    public static final String JOB_KEY = "INVESTMENT_PRICES";

    private static final Logger log = LoggerFactory.getLogger(SecurityPriceService.class);

    private final SecurityPriceRepository prices;
    private final InstanceSettingsRepository settings;
    private final MembershipService memberships;
    private final SecurityPriceSource source;
    private final SecurityPriceProperties properties;
    private final HeldTickers held;
    private final SecurityPriceCandidates candidates;
    private final TransactionTemplate transactions;
    private final Clock clock;

    /** The run record System health reads (ADR-0070). */
    private final JobRecorder job;

    /** When each ticker was last asked for, whatever the answer. */
    private final Map<String, Instant> triedAt = new ConcurrentHashMap<>();

    /** Every request of the past 24 hours, for {@code perDay}. */
    private final Deque<Instant> recent = new ArrayDeque<>();

    public SecurityPriceService(
            SecurityPriceRepository prices,
            InstanceSettingsRepository settings,
            MembershipService memberships,
            SecurityPriceSource source,
            SecurityPriceProperties properties,
            HeldTickers held,
            SecurityPriceCandidates candidates,
            PlatformTransactionManager transactionManager,
            Clock clock,
            BackgroundJobs jobs) {
        this.prices = prices;
        this.settings = settings;
        this.memberships = memberships;
        this.source = source;
        this.properties = properties;
        this.held = held;
        this.candidates = candidates;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
        this.job = jobs.register(JOB_KEY, properties.checkInterval());
    }

    /**
     * What any member may know: whether the feed is on, whether a key is set, and the host.
     *
     * @param enabled the switch is on and there is a key: holdings will follow the feed
     */
    public record FeedView(boolean enabled, boolean configured, String source) {}

    @Transactional(readOnly = true)
    public FeedView view(UUID actorId) {
        memberships.requireMembership(actorId);
        return new FeedView(isEnabled(), source.configured(), source.host());
    }

    /** The administrator's switch, whatever the key. */
    @Transactional(readOnly = true)
    public boolean isSwitchedOn() {
        return settings.findSecurityPricesEnabled().orElse(false);
    }

    /** The switch is on and there is a key: the only state in which anything is asked. */
    @Transactional(readOnly = true)
    public boolean isEnabled() {
        return source.configured() && isSwitchedOn();
    }

    /** Whether the self-hoster has set a key. */
    public boolean isConfigured() {
        return source.configured();
    }

    /** The host requests go to, for the admin console. */
    public String sourceHost() {
        return source.host();
    }

    /** Every stored price of these tickers, oldest first, by ticker. */
    @Transactional(readOnly = true)
    public Map<String, List<SecurityPrice>> pricesFor(Collection<String> symbols) {
        Map<String, List<SecurityPrice>> found = new HashMap<>();
        if (symbols.isEmpty()) {
            return found;
        }
        for (SecurityPrice price : prices.findAllForSymbols(symbols)) {
            found.computeIfAbsent(price.symbol(), symbol -> new ArrayList<>()).add(price);
        }
        return found;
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
     * What one wake of the background check did. A ticker the provider failed (unreachable, slow,
     * refusing, an answer that cannot be read) or that threw counts as failed, as an unreachable
     * metal price and a failed bank sync do. A price this service refused as implausible was
     * answered, so it counts as neither: the last good price stands and the feed is working.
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

    /** How one ticker's try ended. */
    enum Outcome {
        STORED,
        REFUSED,
        FAILED
    }

    private Refresh refresh() {
        if (!isEnabled()) {
            return new Refresh(false, 0, 0);
        }
        List<String> tickers = transactions.execute(status -> held.forFeed(properties.perDay()));
        if (tickers == null) {
            return new Refresh(true, 0, 0);
        }
        int stored = 0;
        int failed = 0;
        int asked = 0;
        for (String ticker : tickers) {
            if (asked >= properties.perRun() || !underDailyLimit()) {
                break;
            }
            if (isDue(ticker)) {
                asked++;
                switch (fetchAndStore(ticker)) {
                    case STORED -> stored++;
                    case FAILED -> failed++;
                    case REFUSED -> {
                        // Answered and judged: not a failure of the job.
                    }
                }
            }
        }
        return new Refresh(true, stored, failed);
    }

    private synchronized boolean underDailyLimit() {
        Instant since = clock.instant().minus(DAY);
        while (!recent.isEmpty() && recent.peekFirst().isBefore(since)) {
            recent.removeFirst();
        }
        return recent.size() < properties.perDay();
    }

    private synchronized void counted(Instant at) {
        recent.addLast(at);
    }

    /**
     * Asked at most once per {@code refreshAfter}, whatever came of the last try. After a restart
     * the stored price's fetch time stands in for the try.
     */
    private boolean isDue(String ticker) {
        Instant now = clock.instant();
        Instant tried = triedAt.get(ticker);
        if (tried != null && tried.plus(properties.refreshAfter()).isAfter(now)) {
            return false;
        }
        Optional<SecurityPrice> last =
                transactions.execute(
                        status -> prices.findFirstByKeySymbolOrderByKeyDayDesc(ticker));
        return last == null
                || last.isEmpty()
                || !last.get().fetchedAt().plus(properties.refreshAfter()).isAfter(now);
    }

    /** One try. Any failure is logged by a fixed reason only, and counts as the try. */
    private Outcome fetchAndStore(String ticker) {
        Instant now = clock.instant();
        triedAt.put(ticker, now);
        counted(now);
        try {
            SecurityPriceSource.Quote quote = source.fetch(ticker);
            return Boolean.TRUE.equals(transactions.execute(status -> keep(ticker, quote)))
                    ? Outcome.STORED
                    : Outcome.REFUSED;
        } catch (SecurityPriceSource.Unavailable unavailable) {
            log.warn("investment price not fetched reason={}", unavailable.getMessage());
            return Outcome.FAILED;
        } catch (RuntimeException unexpected) {
            log.warn(
                    "investment price not fetched reason=unexpected type={}",
                    unexpected.getClass().getSimpleName());
            return Outcome.FAILED;
        }
    }

    private boolean keep(String ticker, SecurityPriceSource.Quote quote) {
        if (!ticker.equals(quote.symbol())) {
            log.warn("investment price refused reason=wrong-symbol");
            return false;
        }
        Instant now = clock.instant();
        // The provider dates a close at midnight UTC; that date is the trading day, whatever the
        // instance's zone, so it is read in UTC rather than shifted a day west.
        LocalDate day = LocalDate.ofInstant(quote.takenAt(), ZoneOffset.UTC);
        Band band = band(ticker, now);
        Optional<String> refusal = judge(quote.price(), band.prices());
        if (refusal.isPresent() && band.overridable() && "implausible-move".equals(refusal.get())) {
            refusal = overrideReference(ticker, day, quote.price(), now);
        }
        if (refusal.isPresent()) {
            log.warn("investment price refused reason={}", refusal.get());
            return false;
        }
        SecurityPrice.Key key = new SecurityPrice.Key(ticker, day);
        Optional<SecurityPrice> sameDay = prices.findByKey(key);
        if (sameDay.isPresent()) {
            sameDay.get().replaceWith(quote.price(), quote.takenAt(), now);
        } else {
            prices.save(SecurityPrice.of(ticker, day, quote.price(), quote.takenAt(), now));
        }
        candidates.forget(ticker);
        return true;
    }

    /**
     * A price refused by a reference that may be wrong (a typed or bank price standing in for a
     * first price, or the latest stored one after a gap): kept as a candidate, and accepted once
     * the feed has said much the same on {@link #OVERRIDE_DAYS} different days of the past {@link
     * #OVERRIDE_WINDOW} (each within ×{@link #OVERRIDE_SPREAD} of the others). A wrong typed price,
     * or a wrong bank price refreshed daily, then cannot block the feed for ever. Logged without
     * the ticker.
     *
     * @return empty to accept it; the refusal otherwise
     */
    private Optional<String> overrideReference(
            String ticker, LocalDate day, BigDecimal price, Instant now) {
        BigDecimal stored = price.setScale(4, RoundingMode.HALF_EVEN);
        candidates.keep(ticker, day, stored, now);
        List<BigDecimal> said = candidates.since(ticker, day.minusDays(OVERRIDE_WINDOW.toDays()));
        if (said.size() >= OVERRIDE_DAYS
                && Collections.max(said).compareTo(Collections.min(said).multiply(OVERRIDE_SPREAD))
                        <= 0) {
            log.warn("investment price accepted reason=reference-overridden days={}", said.size());
            return Optional.empty();
        }
        return Optional.of("implausible-move");
    }

    /**
     * What a price is judged against, and whether agreeing prices may override it: they may when it
     * is not this week's closing prices, but a typed or bank price standing in, or the latest
     * stored one after a gap, either of which can be wrong or out of date for good.
     */
    private record Band(List<BigDecimal> prices, boolean overridable) {}

    /**
     * The prices a new one for this ticker is judged against: every stored closing price dated in
     * the past {@link #RATIO_WINDOW} (by its day, not when it arrived), so that a run of steps each
     * under ×10 cannot walk past ×10 within the window. With no closing price ever stored, the
     * latest typed or bank price dated within {@link #ANCHOR_WINDOW} stands in, so a first fetch
     * cannot set an arbitrary price either. Older than that, a typed price could refuse a real one
     * for ever, and none is used.
     */
    private Band band(String ticker, Instant now) {
        LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
        List<BigDecimal> recent = new ArrayList<>();
        for (SecurityPrice price :
                prices.findSince(ticker, today.minusDays(RATIO_WINDOW.toDays()))) {
            recent.add(price.price());
        }
        if (!recent.isEmpty()) {
            return new Band(recent, false);
        }
        Optional<SecurityPrice> latest = prices.findFirstByKeySymbolOrderByKeyDayDesc(ticker);
        if (latest.isPresent()) {
            // After a gap (the feed was off, say), the latest stored price is the reference. A real
            // move past ×10 meanwhile (a reverse split), or one bad price kept, must not freeze
            // the ticker: agreeing prices may override it.
            return new Band(List.of(latest.get().price()), true);
        }
        return held.latestTypedOrBankPrice(ticker, today.minusDays(ANCHOR_WINDOW.toDays()))
                .map(anchor -> new Band(List.of(anchor), true))
                .orElseGet(() -> new Band(List.of(), false));
    }

    /**
     * Why this price is not believable, or empty when it is.
     *
     * @param band the prices it is judged against: it must lie within ×10 of the lowest and of the
     *     highest of them; empty judges the price alone
     */
    static Optional<String> judge(BigDecimal price, Collection<BigDecimal> band) {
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
        if (!band.isEmpty()) {
            BigDecimal lowest = Collections.min(band);
            BigDecimal highest = Collections.max(band);
            if (price.compareTo(lowest.multiply(MAXIMUM_RATIO)) > 0
                    || price.multiply(MAXIMUM_RATIO).compareTo(highest) < 0) {
                return Optional.of("implausible-move");
            }
        }
        return Optional.empty();
    }
}
