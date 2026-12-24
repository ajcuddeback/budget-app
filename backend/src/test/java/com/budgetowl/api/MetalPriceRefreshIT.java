package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.common.jobs.BackgroundJobs;
import com.budgetowl.common.jobs.JobResult;
import com.budgetowl.config.MetalPriceProperties;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.instance.domain.Metal;
import com.budgetowl.instance.persistence.InstanceSettingsRepository;
import com.budgetowl.instance.persistence.MetalPriceReadingRepository;
import com.budgetowl.instance.persistence.MetalPriceRepository;
import com.budgetowl.instance.service.GoldApiPriceSource;
import com.budgetowl.instance.service.MetalPriceService;
import com.budgetowl.instance.service.MetalPriceSource;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * The background refresh against the real database and a stub provider (ADR-0050). The provider is
 * a fake: no test reaches the internet, and the application's own scheduler is off in the suite.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class MetalPriceRefreshIT extends ApiTestBase {

    @Autowired private MetalPriceRepository prices;
    @Autowired private MetalPriceReadingRepository readings;
    @Autowired private InstanceSettingsRepository settings;
    @Autowired private MembershipService memberships;
    @Autowired private MetalPriceProperties properties;
    @Autowired private PlatformTransactionManager transactionManager;

    private final MovableClock clock = new MovableClock();
    private final FakeSource provider = new FakeSource();
    private MetalPriceService service;
    private BackgroundJobs jobs;

    @BeforeEach
    void build() {
        service =
                new MetalPriceService(
                        prices,
                        settings,
                        memberships,
                        provider,
                        properties,
                        transactionManager,
                        clock,
                        readings,
                        jobs = new BackgroundJobs(clock));
        for (Metal metal : Metal.values()) {
            provider.prices.put(metal, new BigDecimal("100.00"));
        }
        provider.prices.put(Metal.GOLD, new BigDecimal("2341.10"));
    }

    @Test
    void with_live_prices_off_nothing_is_requested() {
        assertThat(service.refreshIfDue()).isZero();

        assertThat(provider.asked).isEmpty();
    }

    @Test
    void with_them_on_each_metal_is_asked_for_once_and_stored() {
        switchOn();

        assertThat(service.refreshIfDue()).isEqualTo(4);

        assertThat(provider.asked)
                .containsExactly(Metal.GOLD, Metal.SILVER, Metal.PLATINUM, Metal.PALLADIUM);
        assertThat(service.latest().get(Metal.GOLD).price()).isEqualByComparingTo("2341.10");
    }

    @Test
    void a_price_is_not_fetched_again_until_it_is_four_hours_old() {
        switchOn();
        service.refreshIfDue();
        provider.asked.clear();

        clock.advance(Duration.ofHours(3));
        assertThat(service.refreshIfDue()).isZero();
        clock.advance(Duration.ofHours(1));
        assertThat(service.refreshIfDue()).isEqualTo(4);
    }

    @Test
    void every_fetched_price_is_kept_as_a_reading_beside_the_days_row() {
        clock.moveTo(Instant.parse("2026-12-01T06:00:00Z"));
        switchOn();
        service.refreshIfDue();
        provider.prices.put(Metal.GOLD, new BigDecimal("2350.00"));
        clock.advance(Duration.ofHours(4));
        service.refreshIfDue();

        assertThat(readings.count()).isEqualTo(8);
        assertThat(
                        service.spotReadings(Instant.EPOCH, true).stream()
                                .filter(reading -> reading.metal() == Metal.GOLD)
                                .map(reading -> reading.price().toPlainString()))
                .containsExactly("2341.1000", "2350.0000");
        // The day's row is still one row, holding the day's last price.
        assertThat(service.latest().get(Metal.GOLD).price()).isEqualByComparingTo("2350.00");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM metal_prices WHERE metal = 'GOLD'",
                                Long.class))
                .isEqualTo(1);
    }

    @Test
    void a_refused_price_leaves_no_reading() {
        switchOn();
        provider.prices.put(Metal.GOLD, new BigDecimal("0"));

        service.refreshIfDue();

        assertThat(readings.count()).isEqualTo(3);
    }

    @Test
    void the_same_moment_fetched_twice_is_one_reading() {
        switchOn();
        provider.prices.put(Metal.GOLD, new BigDecimal("2341.10"));
        service.refreshIfDue();
        clock.advance(Duration.ofHours(5));
        provider.takenAgo = Duration.ofHours(5);
        service.refreshIfDue();

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM metal_price_readings WHERE metal = 'GOLD'",
                                Long.class))
                .isEqualTo(1);
    }

    @Test
    void with_live_prices_off_the_history_uses_only_the_daily_rows() {
        clock.moveTo(Instant.parse("2026-12-01T06:00:00Z"));
        switchOn();
        service.refreshIfDue();
        clock.advance(Duration.ofHours(4));
        service.refreshIfDue();

        assertThat(service.spotReadings(Instant.EPOCH, false)).hasSize(4);
        assertThat(service.spotReadings(Instant.EPOCH, true)).hasSize(8);
    }

    @Test
    void an_absurd_price_is_refused_and_the_last_good_one_kept() {
        switchOn();
        service.refreshIfDue();
        clock.advance(Duration.ofHours(5));
        provider.prices.put(Metal.GOLD, new BigDecimal("23411.00"));

        service.refreshIfDue();

        assertThat(service.latest().get(Metal.GOLD).price()).isEqualByComparingTo("2341.10");
    }

    @Test
    void a_failed_fetch_is_not_tried_again_for_four_hours() {
        switchOn();
        provider.failing = true;
        service.refreshIfDue();
        provider.asked.clear();

        clock.advance(Duration.ofMinutes(35));
        service.refreshIfDue();
        clock.advance(Duration.ofHours(3));
        service.refreshIfDue();
        assertThat(provider.asked).isEmpty();

        clock.advance(Duration.ofMinutes(30));
        provider.failing = false;
        assertThat(service.refreshIfDue()).isEqualTo(4);
        assertThat(service.latest()).hasSize(4);
    }

    @Test
    void a_refused_price_or_an_unforeseen_error_waits_as_long_as_a_failure() {
        switchOn();
        provider.prices.put(Metal.GOLD, new BigDecimal("0"));
        provider.exploding = Metal.SILVER;

        assertThat(service.refreshIfDue()).isEqualTo(2);
        provider.asked.clear();
        clock.advance(Duration.ofMinutes(5));
        service.refreshIfDue();

        assertThat(provider.asked).isEmpty();
        assertThat(service.latest()).containsOnlyKeys(Metal.PLATINUM, Metal.PALLADIUM);
    }

    @Test
    void a_price_dated_days_ago_is_not_asked_for_again_every_few_minutes() {
        switchOn();
        service.refreshIfDue();
        clock.advance(Duration.ofHours(5));
        provider.takenAgo = Duration.ofDays(3);
        service.refreshIfDue();
        provider.asked.clear();

        clock.advance(Duration.ofMinutes(5));
        service.refreshIfDue();

        assertThat(provider.asked).isEmpty();
    }

    @Test
    void a_provider_whose_body_stalls_costs_one_deadline_per_metal_and_counts_as_a_try()
            throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        List<String> requests = new CopyOnWriteArrayList<>();
        HttpServer stalling = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        stalling.createContext(
                "/",
                exchange -> {
                    requests.add(exchange.getRequestURI().getPath());
                    byte[] body = "{\"price\":2341.1}".getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(200, body.length);
                    try (OutputStream out = exchange.getResponseBody()) {
                        out.write(body, 0, 2);
                        out.flush();
                        release.await(30, TimeUnit.SECONDS);
                    } catch (InterruptedException stopped) {
                        Thread.currentThread().interrupt();
                    }
                });
        stalling.setExecutor(Executors.newCachedThreadPool());
        stalling.start();
        try {
            GoldApiPriceSource slow =
                    new GoldApiPriceSource(
                            HttpClient.newBuilder()
                                    .followRedirects(HttpClient.Redirect.NEVER)
                                    .connectTimeout(Duration.ofSeconds(1))
                                    .build(),
                            URI.create("http://127.0.0.1:" + stalling.getAddress().getPort()),
                            Duration.ofSeconds(1),
                            clock);
            MetalPriceService stalled =
                    new MetalPriceService(
                            prices,
                            settings,
                            memberships,
                            slow,
                            properties,
                            transactionManager,
                            clock,
                            readings,
                            new BackgroundJobs(clock));
            switchOn();
            long started = System.nanoTime();

            assertThat(stalled.refreshIfDue()).isZero();

            assertThat(Duration.ofNanos(System.nanoTime() - started))
                    .isLessThan(Duration.ofSeconds(15));
            assertThat(requests).hasSize(4);
            clock.advance(Duration.ofMinutes(5));
            stalled.refreshIfDue();
            assertThat(requests).hasSize(4);
        } finally {
            release.countDown();
            stalling.stop(0);
        }
    }

    private void switchOn() {
        jdbc.update("UPDATE instance_settings SET metal_prices_enabled = true");
    }

    private JobResult lastRun() {
        return jobs.statuses().getFirst().lastResult();
    }

    @Test
    void system_health_hears_off_worked_partly_and_failed() {
        service.refreshIfDue();
        assertThat(lastRun()).isEqualTo(JobResult.SKIPPED);

        switchOn();
        provider.exploding = Metal.SILVER;
        service.refreshIfDue();
        assertThat(lastRun()).isEqualTo(JobResult.PARTLY_FAILED);

        // Nothing is due for four hours: a pass that asks for nothing has nothing to fail at.
        service.refreshIfDue();
        assertThat(lastRun()).isEqualTo(JobResult.SUCCEEDED);

        clock.advance(Duration.ofHours(5));
        provider.failing = true;
        service.refreshIfDue();
        assertThat(lastRun()).isEqualTo(JobResult.FAILED);
        assertThat(jobs.statuses().getFirst().key()).isEqualTo(MetalPriceService.JOB_KEY);
    }

    /** Answers every metal with the price set for it, or fails. Records what it was asked. */
    private final class FakeSource implements MetalPriceSource {

        final Map<Metal, BigDecimal> prices = new EnumMap<>(Metal.class);
        final List<Metal> asked = new CopyOnWriteArrayList<>();
        volatile boolean failing;
        volatile Metal exploding;
        volatile Duration takenAgo = Duration.ZERO;

        @Override
        public String host() {
            return "prices.example";
        }

        @Override
        public Quote fetch(Metal metal) throws Unavailable {
            asked.add(metal);
            if (failing) {
                throw new Unavailable("unreachable");
            }
            if (metal == exploding) {
                throw new IllegalStateException("a failure nobody foresaw");
            }
            return new Quote(metal, prices.get(metal), clock.instant().minus(takenAgo));
        }
    }

    private static final class MovableClock extends Clock {

        // Whole microseconds, as PostgreSQL stores them: a nanosecond instant is rounded on write,
        // and rounding up would leave a fetch that is exactly 4 hours old looking younger.
        private Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);

        void advance(Duration by) {
            now = now.plus(by);
        }

        void moveTo(Instant instant) {
            now = instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
