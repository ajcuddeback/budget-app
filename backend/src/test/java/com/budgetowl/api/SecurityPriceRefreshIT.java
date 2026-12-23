package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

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
 * is refused and the last good one stays.
 *
 * <p>The provider is a recording stand-in: no request leaves the test.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class SecurityPriceRefreshIT extends ApiTestBase {

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    @Autowired private SecurityPriceService feed;
    @Autowired private RecordingSource source;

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
        jdbc.update("TRUNCATE security_prices");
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
    }

    @Test
    void with_the_switch_on_and_no_key_nothing_is_asked() {
        Household household = seedHousehold();
        holding(household, uniqueTicker("NOKEY"), "USD", "HOLDINGS");
        switchOn();
        source.configured = false;

        assertThat(feed.refreshIfDue()).isZero();
        assertThat(source.asked).isEmpty();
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
                TODAY.minusDays(2));
        switchOn();
        source.answers.put(ticker, "1500");

        assertThat(feed.refreshIfDue()).isZero();

        assertThat(source.asked).containsExactly(ticker);
        assertThat(
                        jdbc.queryForList(
                                "SELECT price FROM security_prices WHERE symbol = ?",
                                BigDecimal.class,
                                ticker))
                .singleElement()
                .satisfies(price -> assertThat(price).isEqualByComparingTo("100"));
    }

    /** A ticker no other test holds: the service's memory of what it asked outlives a test. */
    private static String uniqueTicker(String stem) {
        return (stem + UUID.randomUUID().toString().replace("-", ""))
                .substring(0, 12)
                .toUpperCase();
    }

    private void holding(Household household, String ticker, String currency, String valuation) {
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
                                "{\"symbol\":\"%s\",\"type\":\"FUND\",\"quantity\":\"10\",\"date\":\"%s\"}"
                                        .formatted(ticker, TODAY.minusDays(30)));
        assertThat(position.status()).as(position.body()).isEqualTo(201);
    }
}
