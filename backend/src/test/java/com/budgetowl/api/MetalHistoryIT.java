package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code GET /api/assets/metals/history} over real HTTP (docs/features/assets.md, "Value history"):
 * one series per metal held, each point the value of what the household held at that moment, at the
 * resolution the range calls for, and the stored daily prices alone while live prices are off.
 *
 * <p>The suite's clock is in UTC. Prices are written straight into {@code metal_price_readings} and
 * {@code metal_prices}, as the refresh would have stored them: no provider is called.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class MetalHistoryIT extends ApiTestBase {

    private static final ObjectMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static final String THEIR_HOUSEHOLD = "Hopper";

    @Autowired private PlatformTransactionManager transactionManager;

    /** Whole seconds, so no reading sits on a boundary a request a moment later could cross. */
    private final Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = ?", THEIR_HOUSEHOLD);
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    // ---------------------------------------------------------------------------------- shapes

    @Test
    void a_household_with_no_metals_has_no_series() {
        Household household = seedHousehold();

        JsonNode history = history(household.owner(), "1m");

        assertThat(history.path("series")).isEmpty();
        assertThat(history.path("livePrices").asBoolean()).isFalse();
        assertThat(history.path("currency").asString()).isEqualTo("USD");
    }

    @Test
    void the_range_is_a_closed_set_and_defaults_to_a_month() {
        Household household = seedHousehold();

        ApiResponse refused = household.owner().get("/api/assets/metals/history?range=2y");
        ApiResponse blank = household.owner().get("/api/assets/metals/history?range=");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.stringField("code")).isEqualTo("validation-failed");
        assertThat(refused.body()).contains("range");
        // An empty parameter is no parameter: the default applies.
        assertThat(blank.status()).isEqualTo(200);
        liveOn();
        assertThat(
                        json(household.owner().get("/api/assets/metals/history"))
                                .path("resolution")
                                .asString())
                .isEqualTo("readings");
    }

    @Test
    void money_is_a_string_and_a_series_exists_only_for_a_metal_held() {
        Household household = seedHousehold();
        scenario(household);
        liveOn();
        // Platinum is priced but nobody holds any.
        store("PLATINUM", now.minus(Duration.ofHours(1)), "950.00");

        JsonNode history = history(household.owner(), "1w");

        assertThat(metals(history)).containsExactly("GOLD", "SILVER");
        for (JsonNode series : history.path("series")) {
            for (JsonNode point : series.path("points")) {
                assertThat(point.path("value").isString()).isTrue();
                assertThat(point.path("value").asString()).matches("\\d+\\.\\d\\d");
                assertThat(point.path("at").isString()).isTrue();
            }
        }
    }

    // ------------------------------------------------------------------------ the ranges (live)

    @Test
    void one_week_is_every_reading() {
        Household household = seedHousehold();
        scenario(household);
        liveOn();

        JsonNode history = history(household.owner(), "1w");

        assertThat(history.path("resolution").asString()).isEqualTo("readings");
        assertThat(history.path("livePrices").asBoolean()).isTrue();
        JsonNode gold = series(history, "GOLD");
        // Readings every 4 hours from half an hour ago: 0.5 + 4k hours <= 168 for k = 0..41.
        assertThat(gold).hasSize(42);
        for (int index = 0; index < gold.size(); index++) {
            int k = 41 - index;
            assertThat(gold.get(index).path("value").asString())
                    .isEqualTo(goldValue(reading(k), goldPrice(k)).toPlainString());
        }
    }

    @Test
    void the_value_is_of_what_was_held_at_the_time_not_what_is_held_now() {
        Household household = seedHousehold();
        scenario(household);
        liveOn();
        // Two ounces until 5 days ago, one after: a price from 8 days ago valued at 2 oz.
        store("GOLD", now.minus(Duration.ofDays(8)).plusSeconds(30), "2000.00");
        store("GOLD", now.minus(Duration.ofDays(3)).minusSeconds(30), "2000.00");

        JsonNode gold = series(history(household.owner(), "1m"), "GOLD");

        List<String> values = new ArrayList<>();
        gold.forEach(point -> values.add(point.path("value").asString()));
        // 2 oz x 0.9999 x 2000 = 3999.60, and 1 oz x 0.9999 x 2000 = 1999.80.
        assertThat(values).contains("3999.60", "1999.80");
    }

    @Test
    void a_holding_bought_later_does_not_reach_back() {
        Household household = seedHousehold();
        scenario(household);
        liveOn();

        JsonNode silver = series(history(household.owner(), "1m"), "SILVER");

        // The silver was bought today: only readings from today on are points, and every one of
        // the twelve readings of the last two days that falls on today is valued.
        long onToday =
                java.util.stream.IntStream.range(0, 12)
                        .filter(
                                k ->
                                        LocalDate.ofInstant(reading(k), ZoneOffset.UTC)
                                                .equals(today()))
                        .count();
        assertThat(silver).hasSize((int) onToday);
    }

    @Test
    void one_month_is_every_reading_while_that_is_no_denser_than_four_hourly() {
        Household household = seedHousehold();
        scenario(household);
        liveOn();

        JsonNode history = history(household.owner(), "1m");

        assertThat(history.path("resolution").asString()).isEqualTo("readings");
        assertThat(series(history, "GOLD")).hasSize(60);
    }

    @Test
    void one_month_is_four_hourly_when_every_reading_would_be_denser_than_that() {
        Household household = seedHousehold();
        scenario(household);
        liveOn();
        // Fifteen minutes apart for four days: 384 readings against 180 four-hour slots a month.
        for (int i = 0; i < 384; i++) {
            store("GOLD", now.minus(Duration.ofMinutes(5 + 15L * i)), "2100.00");
        }

        JsonNode history = history(household.owner(), "1m");

        assertThat(history.path("resolution").asString()).isEqualTo("four-hourly");
        JsonNode gold = series(history, "GOLD");
        assertThat(gold.size()).isLessThan(100);
        Set<Long> buckets = new TreeSet<>();
        gold.forEach(
                point ->
                        buckets.add(
                                Instant.parse(point.path("at").asString()).getEpochSecond()
                                        / (4 * 3600)));
        assertThat(buckets).hasSize(gold.size());
    }

    @Test
    void three_months_is_one_point_a_day_the_days_last() {
        Household household = seedHousehold();
        scenario(household);
        liveOn();

        JsonNode history = history(household.owner(), "3m");

        assertThat(history.path("resolution").asString()).isEqualTo("daily");
        JsonNode gold = series(history, "GOLD");
        // The days of the 60 readings, and the two older days with only a daily price.
        assertThat(gold).hasSize(distinctDays(60) + 2);
        assertThat(lastValue(gold)).isEqualTo(goldValue(reading(0), goldPrice(0)).toPlainString());
        assertThat(days(gold)).doesNotHaveDuplicates();
    }

    @Test
    void one_year_adds_the_older_daily_prices() {
        Household household = seedHousehold();
        scenario(household);
        liveOn();

        JsonNode history = history(household.owner(), "1y");

        assertThat(history.path("resolution").asString()).isEqualTo("daily");
        assertThat(series(history, "GOLD")).hasSize(distinctDays(60) + 3);
    }

    @Test
    void all_is_weekly_and_reaches_back_to_the_first_day_it_was_held() {
        Household household = seedHousehold();
        scenario(household);
        liveOn();

        JsonNode history = history(household.owner(), "all");

        assertThat(history.path("resolution").asString()).isEqualTo("weekly");
        JsonNode gold = series(history, "GOLD");
        // Held for 500 days; the earliest daily price is 420 days ago, so that is where it starts.
        assertThat(Instant.parse(gold.get(0).path("at").asString()))
                .isEqualTo(now.minus(Duration.ofDays(420)));
        assertThat(gold.get(0).path("value").asString())
                .isEqualTo(goldValue(now.minus(Duration.ofDays(420)), "2220.00").toPlainString());
        Set<String> weeks = new TreeSet<>();
        gold.forEach(
                point -> {
                    LocalDate day =
                            LocalDate.ofInstant(
                                    Instant.parse(point.path("at").asString()), ZoneOffset.UTC);
                    weeks.add(
                            day.get(IsoFields.WEEK_BASED_YEAR)
                                    + "-"
                                    + day.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
                });
        assertThat(weeks).hasSize(gold.size());
        assertThat(lastValue(gold)).isEqualTo(goldValue(reading(0), goldPrice(0)).toPlainString());
    }

    @Test
    void all_is_monthly_once_it_covers_more_than_two_years() {
        Household household = seedHousehold();
        scenario(household);
        liveOn();
        store("GOLD", now.minus(Duration.ofDays(1100)), "1500.00");

        JsonNode history = history(household.owner(), "all");

        assertThat(history.path("resolution").asString()).isEqualTo("monthly");
        JsonNode gold = series(history, "GOLD");
        Set<String> months = new TreeSet<>();
        gold.forEach(point -> months.add(point.path("at").asString().substring(0, 7)));
        assertThat(months).hasSize(gold.size());
        // The 1,100-day-old price is from before the holding existed, so it is not a point.
        assertThat(Instant.parse(gold.get(0).path("at").asString()))
                .isEqualTo(now.minus(Duration.ofDays(420)));
    }

    // ---------------------------------------------------------------------- live prices are off

    @Test
    void with_live_prices_off_only_the_daily_prices_are_used_and_the_answer_says_so() {
        Household household = seedHousehold();
        scenario(household);

        JsonNode history = history(household.owner(), "1w");

        assertThat(history.path("livePrices").asBoolean()).isFalse();
        assertThat(history.path("resolution").asString()).isEqualTo("daily");
        JsonNode gold = series(history, "GOLD");
        // One point a day, from the metal_prices rows, though 42 readings exist.
        assertThat(gold).hasSize(distinctDays(42));
        assertThat(lastValue(gold)).isEqualTo(goldValue(reading(0), goldPrice(0)).toPlainString());
    }

    @Test
    void with_live_prices_off_a_month_is_still_daily_and_all_is_still_weekly() {
        Household household = seedHousehold();
        scenario(household);

        assertThat(history(household.owner(), "1m").path("resolution").asString())
                .isEqualTo("daily");
        assertThat(history(household.owner(), "all").path("resolution").asString())
                .isEqualTo("weekly");
    }

    @Test
    void the_history_needs_no_internet_and_makes_no_request() {
        // The suite's scheduler is off and there is no provider here at all: a read computes from
        // what is stored.
        Household household = seedHousehold();
        scenario(household);

        assertThat(household.owner().get("/api/assets/metals/history?range=all").status())
                .isEqualTo(200);
    }

    // --------------------------------------------------------------------------- households

    @Test
    void another_households_metals_are_never_in_my_history() {
        Household household = seedHousehold();
        liveOn();
        store("GOLD", now.minus(Duration.ofHours(1)), "2000.00");
        seedTheirGold();

        JsonNode history = history(household.owner(), "1w");

        assertThat(history.path("series")).isEmpty();
        assertThat(history.toString()).doesNotContain("Her gold");
    }

    @Test
    void a_viewer_reads_the_same_history() {
        Household household = seedHousehold();
        scenario(household);
        liveOn();

        assertThat(history(household.viewer(), "1w").path("series"))
                .isEqualTo(history(household.owner(), "1w").path("series"));
    }

    // ------------------------------------------------------------------------------ arrangement

    private void liveOn() {
        jdbc.update("UPDATE instance_settings SET metal_prices_enabled = true");
    }

    /** The reading k: every four hours, starting half an hour ago. */
    private Instant reading(int k) {
        return now.minus(Duration.ofMinutes(30)).minus(Duration.ofHours(4L * k));
    }

    private static String goldPrice(int k) {
        return (2000 + k) + ".00";
    }

    /** 2 oz until 5 days ago, then 1 oz: the holding as {@link #scenario} builds it. */
    private static BigDecimal goldValue(Instant at, String price) {
        LocalDate day = LocalDate.ofInstant(at, ZoneOffset.UTC);
        BigDecimal ounces = day.isBefore(today().minusDays(5)) ? BigDecimal.TWO : BigDecimal.ONE;
        return ounces.multiply(new BigDecimal("0.9999"))
                .multiply(new BigDecimal(price))
                .setScale(2, RoundingMode.HALF_EVEN);
    }

    /**
     * 2 oz of gold held for 500 days of which 1 oz was sold 5 days ago, and 5 oz of silver bought
     * today. Gold has 60 readings, every four hours, and daily prices 50, 80, 300 and 420 days ago;
     * silver has 12 readings and one daily price 50 days ago.
     */
    private void scenario(Household household) {
        UUID gold = create(household.owner(), metal("Coins", "GOLD", "2", "0.9999"));
        UUID silver = create(household.owner(), metal("Bars", "SILVER", "5", "0.999"));
        jdbc.update(
                "UPDATE metal_entries SET entry_date = ? WHERE asset_id = ?",
                today().minusDays(500),
                gold);
        ApiResponse sold =
                household
                        .owner()
                        .post(
                                "/api/assets/" + gold + "/metal-entries",
                                "{\"kind\":\"SOLD\",\"date\":\"%s\",\"quantity\":\"1\"}"
                                        .formatted(today().minusDays(5)));
        assertThat(sold.status()).isEqualTo(201);
        assertThat(silver).isNotNull();

        for (int k = 0; k < 60; k++) {
            store("GOLD", reading(k), goldPrice(k));
        }
        for (int k = 0; k < 12; k++) {
            store("SILVER", reading(k), "%d.50".formatted(28 + k));
        }
        for (int days : new int[] {50, 80, 300, 420}) {
            dailyOnly("GOLD", now.minus(Duration.ofDays(days)), "%d.00".formatted(1800 + days));
        }
        dailyOnly("SILVER", now.minus(Duration.ofDays(50)), "25.00");
    }

    /**
     * A reading, and the day's row it becomes if it is the day's last, as the refresh keeps them.
     */
    private void store(String metal, Instant at, String price) {
        jdbc.update(
                "INSERT INTO metal_price_readings (metal, taken_at, price, currency, fetched_at)"
                        + " VALUES (?, ?::timestamptz, ?::numeric, 'USD', ?::timestamptz)",
                metal,
                at.toString(),
                price,
                at.toString());
        upsertDaily(metal, at, price);
    }

    /** A price from before readings were kept, or already compressed: a daily row alone. */
    private void dailyOnly(String metal, Instant at, String price) {
        upsertDaily(metal, at, price);
    }

    private void upsertDaily(String metal, Instant at, String price) {
        jdbc.update(
                """
                INSERT INTO metal_prices (metal, price_day, price, currency, taken_at, fetched_at)
                VALUES (?, ?::date, ?::numeric, 'USD', ?::timestamptz, ?::timestamptz)
                ON CONFLICT (metal, price_day) DO UPDATE
                   SET price = EXCLUDED.price, taken_at = EXCLUDED.taken_at,
                       fetched_at = EXCLUDED.fetched_at
                 WHERE metal_prices.taken_at < EXCLUDED.taken_at
                """,
                metal,
                LocalDate.ofInstant(at, ZoneOffset.UTC).toString(),
                price,
                at.toString(),
                at.toString());
    }

    /** How many UTC days the first {@code readings} readings fall on. */
    private int distinctDays(int readings) {
        Set<LocalDate> days = new TreeSet<>();
        for (int k = 0; k < readings; k++) {
            days.add(LocalDate.ofInstant(reading(k), ZoneOffset.UTC));
        }
        return days.size();
    }

    private static String metal(String name, String metal, String quantity, String purity) {
        return """
               {"name":"%s","kind":"PRECIOUS_METAL","valuation":"MANUAL","metal":"%s",
                "quantity":"%s","unit":"TROY_OUNCE","purity":"%s","value":"1","valueAsOf":"%s",
                "currency":"USD"}
               """
                .formatted(name, metal, quantity, purity, today());
    }

    private UUID create(ApiClient client, String body) {
        ApiResponse response = client.post("/api/assets", body);
        if (response.status() != 201) {
            throw new AssertionError("could not create an asset: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private JsonNode history(ApiClient client, String range) {
        ApiResponse response = client.get("/api/assets/metals/history?range=" + range);
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return json(response);
    }

    private static JsonNode json(ApiResponse response) {
        return JSON.readTree(response.body());
    }

    private static List<String> metals(JsonNode history) {
        List<String> metals = new ArrayList<>();
        history.path("series").forEach(series -> metals.add(series.path("metal").asString()));
        return metals;
    }

    private static JsonNode series(JsonNode history, String metal) {
        for (JsonNode series : history.path("series")) {
            if (metal.equals(series.path("metal").asString())) {
                return series.path("points");
            }
        }
        throw new AssertionError("no series for " + metal + " in " + history);
    }

    private static String lastValue(JsonNode points) {
        return points.get(points.size() - 1).path("value").asString();
    }

    private static List<LocalDate> days(JsonNode points) {
        List<LocalDate> days = new ArrayList<>();
        points.forEach(
                point ->
                        days.add(
                                LocalDate.ofInstant(
                                        Instant.parse(point.path("at").asString()),
                                        ZoneOffset.UTC)));
        return days;
    }

    /** Another household's 100 oz of gold, by plain SQL: the API is under test. */
    private void seedTheirGold() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID asset = UUID.randomUUID();
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO users (id, email, display_name)"
                                            + " VALUES (?, ?, 'Grace')",
                                    owner,
                                    "grace-elsewhere@example.com");
                            jdbc.update(
                                    "INSERT INTO households (id, name, base_currency)"
                                            + " VALUES (?, ?, 'GBP')",
                                    household,
                                    THEIR_HOUSEHOLD);
                            jdbc.update(
                                    "INSERT INTO household_members (id, household_id, user_id,"
                                            + " role) VALUES (?, ?, ?, 'OWNER')",
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                            jdbc.update(
                                    "INSERT INTO assets (id, household_id, name, kind, currency,"
                                            + " valuation, metal, quantity, unit, purity)"
                                            + " VALUES (?, ?, 'Her gold', 'PRECIOUS_METAL', 'USD',"
                                            + " 'MANUAL', 'GOLD', 100, 'TROY_OUNCE', 0.9999)",
                                    asset,
                                    household);
                            jdbc.update(
                                    "INSERT INTO metal_entries (id, household_id, asset_id, kind,"
                                            + " entry_date, quantity)"
                                            + " VALUES (?, ?, ?, 'BOUGHT', CURRENT_DATE - 100, 100)",
                                    UUID.randomUUID(),
                                    household,
                                    asset);
                        });
    }
}
