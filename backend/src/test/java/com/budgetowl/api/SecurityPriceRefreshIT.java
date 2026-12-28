package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.common.jobs.BackgroundJobs;
import com.budgetowl.common.jobs.JobResult;
import com.budgetowl.common.jobs.JobStatus;
import com.budgetowl.instance.service.SecurityPriceService;
import com.budgetowl.instance.service.SecurityPriceSource;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * The investment price refresh (ADR-0071, assets.md "Price feed"): with the switch off or no key
 * nothing is asked; with both, only tickers held in a USD investment valued from its holdings are
 * asked, each once per refresh interval, carrying the ticker and nothing else; an implausible price
 * is refused and the last good one stays. Each wake is recorded for System health (ADR-0070): Off
 * without the switch or a key, failed only for what the provider failed, never for a refusal.
 *
 * <p>The provider is a recording stand-in: no request leaves the test.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SecurityPriceRefreshIT extends ApiTestBase {

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    @Autowired private SecurityPriceService feed;
    @Autowired private RecordingSource source;
    @Autowired private BackgroundJobs jobs;

    @TestConfiguration
    static class StandIn {

        @Bean
        @Primary
        RecordingSource recordingSource() {
            return new RecordingSource();
        }
    }

    /** Answers every ticker with its set price, and writes down each one asked. */
    static final class RecordingSource implements SecurityPriceSource {

        final List<String> asked = new CopyOnWriteArrayList<>();
        final Map<String, String> answers = new ConcurrentHashMap<>();
        volatile boolean configured = true;

        @Override
        public String host() {
            return "prices.example.test";
        }

        @Override
        public boolean configured() {
            return configured;
        }

        @Override
        public Quote fetch(String symbol) throws Unavailable {
            asked.add(symbol);
            String price = answers.get(symbol);
            if (price == null) {
                throw new Unavailable("unknown");
            }
            return new Quote(
                    symbol, new BigDecimal(price), Instant.now().truncatedTo(ChronoUnit.DAYS));
        }
    }

    @BeforeEach
    void freshSource() {
        source.asked.clear();
        source.answers.clear();
        source.configured = true;
        // The service remembers when it last asked; a fresh table is a fresh start for this test.
        jdbc.update("TRUNCATE security_prices, security_price_candidates");
    }

    private JobResult lastResult() {
        return jobs.statuses().stream()
                .filter(job -> SecurityPriceService.JOB_KEY.equals(job.key()))
                .map(JobStatus::lastResult)
                .findFirst()
                .orElseThrow();
    }

    private void switchOn() {
        jdbc.update("UPDATE instance_settings SET security_prices_enabled = true");
    }

    @Test
    void with_the_switch_off_nothing_is_asked() {
        Household household = seedHousehold();
        holding(household, uniqueTicker("OFF"), "USD", "HOLDINGS");

        assertThat(feed.refreshIfDue()).isZero();
        assertThat(source.asked).isEmpty();
        assertThat(lastResult()).isEqualTo(JobResult.SKIPPED);
    }

    @Test
    void with_the_switch_on_and_no_key_nothing_is_asked() {
        Household household = seedHousehold();
        holding(household, uniqueTicker("NOKEY"), "USD", "HOLDINGS");
        switchOn();
        source.configured = false;

        assertThat(feed.refreshIfDue()).isZero();
        assertThat(source.asked).isEmpty();
        // Off, as bank sync without its key: never a failure, never overdue.
        assertThat(lastResult()).isEqualTo(JobResult.SKIPPED);
    }

    @Test
    void a_ticker_the_provider_fails_is_a_failed_wake_and_partly_failed_beside_a_stored_one() {
        Household household = seedHousehold();
        String answered = uniqueTicker("OK");
        String unreachable = uniqueTicker("DOWN");
        holding(household, answered, "USD", "HOLDINGS");
        holding(household, unreachable, "USD", "HOLDINGS");
        switchOn();
        source.answers.put(answered, "50");

        assertThat(feed.refreshIfDue()).isEqualTo(1);
        assertThat(source.asked).containsExactlyInAnyOrder(answered, unreachable);
        assertThat(lastResult()).isEqualTo(JobResult.PARTLY_FAILED);

        // Both were just tried, so the next wake asks only a ticker added since.
        String alone = uniqueTicker("GONE");
        holding(household, alone, "USD", "HOLDINGS");
        source.asked.clear();

        assertThat(feed.refreshIfDue()).isZero();
        assertThat(source.asked).containsExactly(alone);
        assertThat(lastResult()).isEqualTo(JobResult.FAILED);
    }

    @Test
    void only_tickers_held_in_a_usd_investment_valued_from_its_holdings_are_asked_once() {
        Household household = seedHousehold();
        String usd = uniqueTicker("USD");
        String euro = uniqueTicker("EUR");
        holding(household, usd, "USD", "HOLDINGS");
        holding(household, euro, "EUR", "HOLDINGS");
        switchOn();
        source.answers.put(usd, "101.25");

        int stored = feed.refreshIfDue();

        assertThat(source.asked).containsExactly(usd);
        assertThat(stored).isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT price FROM security_prices WHERE symbol = ?",
                                BigDecimal.class,
                                usd))
                .isEqualByComparingTo("101.25");
        // Asked at most once per refresh interval.
        source.asked.clear();
        assertThat(feed.refreshIfDue()).isZero();
        assertThat(source.asked).isEmpty();
    }

    @Test
    void a_price_ten_times_the_last_within_a_week_is_refused_and_the_last_good_one_stays() {
        Household household = seedHousehold();
        String ticker = uniqueTicker("SPLIT");
        holding(household, ticker, "USD", "HOLDINGS");
        jdbc.update(
                "INSERT INTO security_prices (symbol, price_day, price, currency, taken_at,"
                        + " fetched_at) VALUES (?, ?, 100, 'USD', now() - interval '2 days',"
                        + " now() - interval '2 days')",
                ticker,
                today().minusDays(2));
        switchOn();
        source.answers.put(ticker, "1500");

        assertThat(feed.refreshIfDue()).isZero();

        assertThat(source.asked).containsExactly(ticker);
        // Answered and judged: the feed works, so the refusal is not a failed run.
        assertThat(lastResult()).isEqualTo(JobResult.SUCCEEDED);
        assertThat(
                        jdbc.queryForList(
                                "SELECT price FROM security_prices WHERE symbol = ?",
                                BigDecimal.class,
                                ticker))
                .singleElement()
                .satisfies(price -> assertThat(price).isEqualByComparingTo("100"));
    }

    @Test
    void steps_each_under_ten_times_cannot_walk_past_ten_times_within_a_week() {
        Household household = seedHousehold();
        String climbing = uniqueTicker("STEP");
        String steady = uniqueTicker("STEADY");
        holding(household, climbing, "USD", "HOLDINGS");
        holding(household, steady, "USD", "HOLDINGS");
        // Two steps of ×9.9, each believable against the one before it.
        stored(climbing, 2, "100");
        stored(climbing, 1, "990");
        stored(steady, 2, "100");
        stored(steady, 1, "990");
        switchOn();
        // A third ×9.9 is 98 times the week's lowest: refused.
        source.answers.put(climbing, "9801");
        // Within ×10 of both the lowest (100) and the highest (990): kept.
        source.answers.put(steady, "999");

        assertThat(feed.refreshIfDue()).isEqualTo(1);

        assertThat(source.asked).containsExactlyInAnyOrder(climbing, steady);
        assertThat(priceToday(climbing)).isEmpty();
        assertThat(priceToday(steady))
                .singleElement()
                .satisfies(price -> assertThat(price).isEqualByComparingTo("999"));
    }

    @Test
    void a_tickers_first_closing_price_is_judged_against_the_latest_typed_one() {
        Household household = seedHousehold();
        String wild = uniqueTicker("WILD");
        String near = uniqueTicker("NEAR");
        holding(household, wild, "USD", "HOLDINGS", "50");
        holding(household, near, "USD", "HOLDINGS", "50");
        switchOn();
        source.answers.put(wild, "900");
        source.answers.put(near, "60");

        assertThat(feed.refreshIfDue()).isEqualTo(1);

        assertThat(priceToday(wild)).isEmpty();
        assertThat(priceToday(near))
                .singleElement()
                .satisfies(price -> assertThat(price).isEqualByComparingTo("60"));
    }

    @Test
    void after_a_gap_the_latest_stored_price_is_the_reference() {
        Household household = seedHousehold();
        String jumped = uniqueTicker("GAPX");
        String moved = uniqueTicker("GAPY");
        holding(household, jumped, "USD", "HOLDINGS");
        holding(household, moved, "USD", "HOLDINGS");
        // Nothing in the past week: the feed was off for a while.
        stored(jumped, 20, "100");
        stored(moved, 20, "100");
        switchOn();
        source.answers.put(jumped, "1500");
        source.answers.put(moved, "180");

        assertThat(feed.refreshIfDue()).isEqualTo(1);

        assertThat(priceToday(jumped)).isEmpty();
        assertThat(priceToday(moved)).hasSize(1);
    }

    @Test
    void a_wrong_typed_price_blocks_a_first_price_until_the_feed_agrees_with_itself_three_days() {
        Household household = seedHousehold();
        String blocked = uniqueTicker("BLOCK");
        String agreed = uniqueTicker("AGREE");
        String scattered = uniqueTicker("SCATTER");
        holding(household, blocked, "USD", "HOLDINGS", "50");
        holding(household, agreed, "USD", "HOLDINGS", "50");
        holding(household, scattered, "USD", "HOLDINGS", "50");
        // The feed said much the same on two earlier days, and the typed 50 refused both.
        candidate(agreed, 2, "900");
        candidate(agreed, 1, "905");
        // Here it did not agree with itself.
        candidate(scattered, 2, "900");
        candidate(scattered, 1, "2000");
        switchOn();
        source.answers.put(blocked, "900");
        source.answers.put(agreed, "910");
        source.answers.put(scattered, "910");

        assertThat(feed.refreshIfDue()).isEqualTo(1);

        // Refused, and remembered as a candidate.
        assertThat(priceToday(blocked)).isEmpty();
        assertThat(candidates(blocked)).isEqualTo(1);
        // A third day in agreement overrides the typed price, and the candidates go.
        assertThat(priceToday(agreed))
                .singleElement()
                .satisfies(price -> assertThat(price).isEqualByComparingTo("910"));
        assertThat(candidates(agreed)).isZero();
        assertThat(priceToday(scattered)).isEmpty();
    }

    @Test
    void after_a_gap_a_move_past_ten_times_is_accepted_once_the_feed_agrees_on_three_days() {
        Household household = seedHousehold();
        String firstDay = uniqueTicker("RSPLITA");
        String thirdDay = uniqueTicker("RSPLITB");
        holding(household, firstDay, "USD", "HOLDINGS");
        holding(household, thirdDay, "USD", "HOLDINGS");
        // The last prices before the feed went quiet; a 1-for-15 reverse split happened meanwhile.
        stored(firstDay, 30, "100");
        stored(thirdDay, 30, "100");
        // For this one, the feed already said the same on the two days before today.
        candidate(thirdDay, 2, "1490");
        candidate(thirdDay, 1, "1520");
        switchOn();
        source.answers.put(firstDay, "1500");
        source.answers.put(thirdDay, "1500");

        assertThat(feed.refreshIfDue()).isEqualTo(1);

        // The first day back: refused against the old price, and kept.
        assertThat(priceToday(firstDay)).isEmpty();
        assertThat(candidates(firstDay)).isEqualTo(1);
        // The third day in agreement: accepted, and the kept ones go.
        assertThat(priceToday(thirdDay))
                .singleElement()
                .satisfies(price -> assertThat(price).isEqualByComparingTo("1500"));
        assertThat(candidates(thirdDay)).isZero();
    }

    private void candidate(String ticker, int daysAgo, String price) {
        jdbc.update(
                "INSERT INTO security_price_candidates (symbol, price_day, price, fetched_at)"
                        + " VALUES (?, ?, ?::numeric, now() - make_interval(days => ?))",
                ticker,
                today().minusDays(daysAgo),
                price,
                daysAgo);
    }

    private long candidates(String ticker) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM security_price_candidates WHERE symbol = ?",
                Long.class,
                ticker);
    }

    private void stored(String ticker, int daysAgo, String price) {
        jdbc.update(
                "INSERT INTO security_prices (symbol, price_day, price, currency, taken_at,"
                        + " fetched_at) VALUES (?, ?, ?::numeric, 'USD', now() - make_interval(days => ?),"
                        + " now() - make_interval(days => ?))",
                ticker,
                today().minusDays(daysAgo),
                price,
                daysAgo,
                daysAgo);
    }

    private List<BigDecimal> priceToday(String ticker) {
        return jdbc.queryForList(
                "SELECT price FROM security_prices WHERE symbol = ? AND price_day = ?",
                BigDecimal.class,
                ticker,
                LocalDate.now(ZoneOffset.UTC));
    }

    /** A ticker no other test holds: the service's memory of what it asked outlives a test. */
    private static String uniqueTicker(String stem) {
        return (stem + UUID.randomUUID().toString().replace("-", ""))
                .substring(0, 12)
                .toUpperCase();
    }

    private void holding(Household household, String ticker, String currency, String valuation) {
        holding(household, ticker, currency, valuation, null);
    }

    private void holding(
            Household household, String ticker, String currency, String valuation, String price) {
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/assets",
                                """
                                {"name":"Brokerage %s","kind":"INVESTMENT","valuation":"%s",\
                                "currency":"%s"}
                                """
                                        .formatted(ticker, valuation, currency));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        ApiResponse position =
                household
                        .owner()
                        .post(
                                "/api/assets/" + created.stringField("id") + "/positions",
                                ("{\"symbol\":\"%s\",\"type\":\"FUND\",\"quantity\":\"10\",\"date\":\"%s\""
                                                + (price == null
                                                        ? ""
                                                        : ",\"price\":\"" + price + "\"")
                                                + "}")
                                        .formatted(ticker, today().minusDays(3)));
        assertThat(position.status()).as(position.body()).isEqualTo(201);
    }
}
