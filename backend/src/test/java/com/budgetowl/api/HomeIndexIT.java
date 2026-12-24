package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.asset.persistence.AssetRepository;
import com.budgetowl.asset.persistence.AssetValueRepository;
import com.budgetowl.asset.persistence.IndexFollowers;
import com.budgetowl.asset.service.HomeIndexService;
import com.budgetowl.common.jobs.BackgroundJobs;
import com.budgetowl.common.jobs.JobResult;
import com.budgetowl.config.HousePriceIndexProperties;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.instance.persistence.HousePriceIndexStore;
import com.budgetowl.instance.persistence.InstanceSettingsRepository;
import com.budgetowl.instance.service.HousePriceIndexFile;
import com.budgetowl.instance.service.HousePriceIndexService;
import com.budgetowl.instance.service.HousePriceIndexSource;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
 * A home following the house price index, over real HTTP and a real database (#150, #63, ADR-0072).
 * The index comes from a fake source fed a file built here: no test reaches the internet, and the
 * application's own scheduler is off in the suite.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class HomeIndexIT extends ApiTestBase {

    private static final ObjectMapper JSON = JsonMapper.builder().build();

    private static final String BOUGHT_ON = "2015-02-14";

    private static final String THEIR_HOUSEHOLD = "Hopper";

    @Autowired private HousePriceIndexStore store;
    @Autowired private InstanceSettingsRepository settings;
    @Autowired private MembershipService memberships;
    @Autowired private HousePriceIndexProperties properties;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private AssetRepository assetRepository;
    @Autowired private AssetValueRepository valueRepository;
    @Autowired private IndexFollowers followers;
    @Autowired private Clock clock;

    private final FakeSource source = new FakeSource();
    private BackgroundJobs jobs;
    private HomeIndexService homeIndex;

    /** Ohio's purchase-only index by quarter, which a test may revise or extend. */
    private final Map<String, String> ohio = new LinkedHashMap<>();

    /** Pennsylvania's, empty unless a test gives it quarters. */
    private final Map<String, String> pennsylvania = new LinkedHashMap<>();

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = ?", THEIR_HOUSEHOLD);
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    @BeforeEach
    void build() {
        HousePriceIndexService index =
                new HousePriceIndexService(
                        store,
                        settings,
                        memberships,
                        source,
                        properties,
                        transactionManager,
                        clock);
        jobs = new BackgroundJobs(clock);
        homeIndex =
                new HomeIndexService(
                        assetRepository,
                        valueRepository,
                        followers,
                        index,
                        transactionManager,
                        jobs,
                        properties,
                        clock);
        ohio.put("2015-1", "220.45");
        ohio.put("2015-2", "224.10");
        ohio.put("2026-2", "428.30");
        ohio.put("2026-3", "431.17");
    }

    // ------------------------------------------------------------------------------- starting

    @Test
    void a_home_follows_the_index_from_its_typed_value_and_net_worth_reads_the_estimate() {
        Household household = loadedIndex();
        UUID home = home(household.owner(), "200000.00", BOUGHT_ON);

        ApiResponse started = follow(household.owner(), home, "STATE", "OH");

        assertThat(started.status()).isEqualTo(200);
        JsonNode body = json(started);
        assertThat(body.get("valuation").asString()).isEqualTo("MANUAL");
        assertThat(body.get("estimate").asString()).isEqualTo("HOUSE_PRICE_INDEX");
        // 200000 × 431.17 ÷ 220.45, rounded half-even once.
        assertThat(body.get("value").asString()).isEqualTo("391172.6000");
        assertThat(body.get("valueAsOf").asString()).isEqualTo("2026-09-30");
        assertThat(body.get("valueSource").asString()).isEqualTo("INDEX");
        JsonNode index = body.get("homeIndex");
        assertThat(index.get("area").asString()).isEqualTo("STATE");
        assertThat(index.get("placeId").asString()).isEqualTo("OH");
        assertThat(index.get("placeName").asString()).isEqualTo("Ohio");
        assertThat(index.get("series").asString()).isEqualTo("PURCHASE_ONLY");
        assertThat(index.get("period").asString()).isEqualTo("2026-Q3");
        assertThat(index.get("heldBack").asBoolean()).isFalse();

        assertThat(sources(household.owner(), home))
                .containsExactly(
                        "INDEX@2026-09-30",
                        "INDEX@2026-06-30",
                        "INDEX@2015-06-30",
                        "MANUAL@2015-02-14");
        assertThat(json(household.owner().get("/api/net-worth")).get("assets").asString())
                .isEqualTo("391172.6000");
    }

    @Test
    void a_value_typed_with_the_start_is_where_it_starts_from() {
        Household household = loadedIndex();
        UUID home = home(household.owner(), "200000.00", BOUGHT_ON);

        ApiResponse started =
                household
                        .owner()
                        .patch(
                                "/api/assets/" + home,
                                "{\"estimate\":\"HOUSE_PRICE_INDEX\",\"indexArea\":\"STATE\","
                                        + "\"indexPlaceId\":\"OH\",\"value\":\"210000.00\","
                                        + "\"valueAsOf\":\"2015-04-02\",\"version\":"
                                        + version(household.owner(), home)
                                        + "}");

        assertThat(started.status()).isEqualTo(200);
        // 210000 × 431.17 ÷ 224.10.
        assertThat(started.stringField("value")).isEqualTo("404041.5000");
    }

    @Test
    void a_start_from_a_value_older_than_one_already_typed_is_refused() {
        Household household = loadedIndex();
        UUID home = home(household.owner(), "410000.00", "2026-11-01");

        ApiResponse refused =
                household
                        .owner()
                        .patch(
                                "/api/assets/" + home,
                                "{\"estimate\":\"HOUSE_PRICE_INDEX\",\"indexArea\":\"STATE\","
                                        + "\"indexPlaceId\":\"OH\",\"value\":\"200000.00\","
                                        + "\"valueAsOf\":\""
                                        + BOUGHT_ON
                                        + "\",\"version\":"
                                        + version(household.owner(), home)
                                        + "}");

        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.stringField("code")).isEqualTo("house-price-index-not-newest");
        assertThat(sources(household.owner(), home)).containsExactly("MANUAL@2026-11-01");
    }

    @Test
    void a_metro_without_a_purchase_only_series_follows_all_transactions() {
        Household household = loadedIndex();
        UUID home = home(household.owner(), "150000.00", BOUGHT_ON);

        ApiResponse started = follow(household.owner(), home, "METRO", "31900");

        assertThat(started.status()).isEqualTo(200);
        assertThat(json(started).get("homeIndex").get("series").asString())
                .isEqualTo("ALL_TRANSACTIONS");
        assertThat(json(started).get("homeIndex").get("placeName").asString())
                .isEqualTo("Mansfield, OH");
    }

    @Test
    void starting_is_refused_while_the_index_is_off_for_an_unknown_area_and_before_its_data() {
        Household household = loadedIndex();
        UUID home = home(household.owner(), "200000.00", BOUGHT_ON);
        UUID old = home(household.owner(), "60000.00", "1980-06-01");
        UUID car = create(household.owner(), car());

        assertThat(follow(household.owner(), home, "STATE", "ZZ").stringField("code"))
                .isEqualTo("house-price-index-no-data");
        ApiResponse tooEarly = follow(household.owner(), old, "STATE", "OH");
        assertThat(tooEarly.stringField("code")).isEqualTo("house-price-index-no-data");
        assertThat(json(tooEarly).get("params").get("field").asString()).isEqualTo("valueAsOf");
        assertThat(follow(household.owner(), car, "STATE", "OH").stringField("code"))
                .isEqualTo("validation-failed");
        assertThat(follow(household.owner(), home, "STATE", "18140").status()).isEqualTo(400);

        jdbc.update("UPDATE instance_settings SET house_price_index_enabled = false");
        assertThat(follow(household.owner(), home, "STATE", "OH").stringField("code"))
                .isEqualTo("house-price-index-off");
        assertThat(json(household.owner().get("/api/assets/" + home)).get("estimate").isNull())
                .isTrue();
    }

    @Test
    void a_viewer_cannot_start_or_stop_and_another_household_gets_404() {
        Household household = loadedIndex();
        UUID home = home(household.owner(), "200000.00", BOUGHT_ON);
        UUID theirs = theirHome();

        assertThat(follow(household.viewer(), home, "STATE", "OH").status()).isEqualTo(403);
        assertThat(
                        household
                                .owner()
                                .patch(
                                        "/api/assets/" + theirs,
                                        "{\"estimate\":\"HOUSE_PRICE_INDEX\",\"indexArea\":"
                                                + "\"STATE\",\"indexPlaceId\":\"OH\","
                                                + "\"version\":0}")
                                .status())
                .isEqualTo(404);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT estimate IS NULL FROM assets WHERE id = ?",
                                Boolean.class,
                                theirs))
                .isTrue();
        assertThat(follow(household.member(), home, "STATE", "OH").status()).isEqualTo(200);
        assertThat(
                        household
                                .viewer()
                                .patch(
                                        "/api/assets/" + home,
                                        "{\"estimate\":null,\"version\":"
                                                + version(household.owner(), home)
                                                + "}")
                                .status())
                .isEqualTo(403);
    }

    // ------------------------------------------------------------------------ a typed value

    @Test
    void a_value_typed_by_hand_wins_and_stops_the_estimate_keeping_its_history() {
        Household household = loadedIndex();
        UUID home = home(household.owner(), "200000.00", BOUGHT_ON);
        follow(household.owner(), home, "STATE", "OH");

        ApiResponse typed =
                household
                        .owner()
                        .patch(
                                "/api/assets/" + home,
                                "{\"value\":\"450000.00\",\"valueAsOf\":\"2026-11-01\","
                                        + "\"version\":"
                                        + version(household.owner(), home)
                                        + "}");

        assertThat(typed.status()).isEqualTo(200);
        assertThat(json(typed).get("estimate").isNull()).isTrue();
        assertThat(typed.stringField("value")).isEqualTo("450000.0000");
        // Kept so that starting again offers the same area.
        assertThat(json(typed).get("homeIndex").get("placeId").asString()).isEqualTo("OH");
        assertThat(sources(household.owner(), home))
                .containsExactly(
                        "MANUAL@2026-11-01",
                        "INDEX@2026-09-30",
                        "INDEX@2026-06-30",
                        "INDEX@2015-06-30",
                        "MANUAL@2015-02-14");
    }

    @Test
    void a_value_typed_for_a_day_before_the_newest_estimates_removes_them() {
        Household household = loadedIndex();
        UUID home = home(household.owner(), "200000.00", BOUGHT_ON);
        follow(household.owner(), home, "STATE", "OH");

        ApiResponse typed =
                household
                        .owner()
                        .post(
                                "/api/assets/" + home + "/value-entries",
                                "{\"value\":\"300000.00\",\"date\":\"2020-03-01\"}");

        assertThat(typed.status()).isEqualTo(201);
        JsonNode after = json(household.owner().get("/api/assets/" + home));
        assertThat(after.get("estimate").isNull()).isTrue();
        assertThat(after.get("value").asString()).isEqualTo("300000.0000");
        assertThat(sources(household.owner(), home))
                .containsExactly("MANUAL@2020-03-01", "INDEX@2015-06-30", "MANUAL@2015-02-14");
    }

    @Test
    void a_past_value_typed_before_the_start_is_history_and_changes_nothing() {
        Household household = loadedIndex();
        UUID home = home(household.owner(), "200000.00", BOUGHT_ON);
        follow(household.owner(), home, "STATE", "OH");

        household
                .owner()
                .post(
                        "/api/assets/" + home + "/value-entries",
                        "{\"value\":\"150000.00\",\"date\":\"2010-01-01\"}");

        JsonNode after = json(household.owner().get("/api/assets/" + home));
        assertThat(after.get("estimate").asString()).isEqualTo("HOUSE_PRICE_INDEX");
        assertThat(after.get("value").asString()).isEqualTo("391172.6000");
    }

    // ---------------------------------------------------------------------- a client behind

    @Test
    void a_rename_from_a_client_a_release_behind_keeps_the_estimate() {
        Household household = loadedIndex();
        UUID home = home(household.owner(), "200000.00", BOUGHT_ON);
        follow(household.owner(), home, "STATE", "OH");

        ApiResponse renamed =
                household
                        .owner()
                        .patch(
                                "/api/assets/" + home,
                                "{\"name\":\"Our house\",\"version\":"
                                        + version(household.owner(), home)
                                        + "}");

        assertThat(renamed.status()).isEqualTo(200);
        assertThat(json(renamed).get("estimate").asString()).isEqualTo("HOUSE_PRICE_INDEX");
    }

    @Test
    void a_0_6_patch_echoing_the_value_and_its_day_keeps_the_estimate() {
        Household household = loadedIndex();
        UUID home = home(household.owner(), "200000.00", BOUGHT_ON);
        follow(household.owner(), home, "STATE", "OH");

        // What a 0.6.x client sends: valuation MANUAL, with the value and day it read.
        ApiResponse saved =
                household
                        .owner()
                        .patch(
                                "/api/assets/" + home,
                                "{\"name\":\"Our house\",\"valuation\":\"MANUAL\","
                                        + "\"value\":\"391172.60\",\"valueAsOf\":\"2026-09-30\","
                                        + "\"note\":null,\"debtId\":null,\"version\":"
                                        + version(household.owner(), home)
                                        + "}");

        assertThat(saved.status()).isEqualTo(200);
        assertThat(json(saved).get("estimate").asString()).isEqualTo("HOUSE_PRICE_INDEX");
        assertThat(sources(household.owner(), home)).doesNotContain("MANUAL@2026-09-30");
    }

    // ----------------------------------------------------------------------- stop and delete

    @Test
    void stopping_keeps_the_estimates_as_history() {
        Household household = loadedIndex();
        UUID home = home(household.owner(), "200000.00", BOUGHT_ON);
        follow(household.owner(), home, "STATE", "OH");

        ApiResponse stopped =
                household
                        .owner()
                        .patch(
                                "/api/assets/" + home,
                                "{\"estimate\":null,\"version\":"
                                        + version(household.owner(), home)
                                        + "}");

        assertThat(stopped.status()).isEqualTo(200);
        assertThat(json(stopped).get("estimate").isNull()).isTrue();
        assertThat(stopped.stringField("value")).isEqualTo("391172.6000");
        assertThat(sources(household.owner(), home)).hasSize(4);
    }

    @Test
    void an_estimate_cannot_be_deleted_while_followed_and_deleting_the_start_stops_it() {
        Household household = loadedIndex();
        UUID home = home(household.owner(), "200000.00", BOUGHT_ON);
        household
                .owner()
                .post(
                        "/api/assets/" + home + "/value-entries",
                        "{\"value\":\"150000.00\",\"date\":\"2010-01-01\"}");
        follow(household.owner(), home, "STATE", "OH");
        String estimate = entryId(household.owner(), home, "INDEX@2026-09-30");
        String start = entryId(household.owner(), home, "MANUAL@2015-02-14");

        ApiResponse refused =
                household.owner().delete("/api/assets/" + home + "/value-entries/" + estimate);
        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("asset-value-estimated");

        assertThat(
                        household
                                .owner()
                                .delete("/api/assets/" + home + "/value-entries/" + start)
                                .status())
                .isEqualTo(204);
        JsonNode after = json(household.owner().get("/api/assets/" + home));
        assertThat(after.get("estimate").isNull()).isTrue();
        assertThat(sources(household.owner(), home)).containsExactly("MANUAL@2010-01-01");
    }

    // ----------------------------------------------------------------------------- refresh

    @Test
    void a_revised_index_rewrites_the_estimates_after_the_start_and_nothing_else() {
        Household household = loadedIndex();
        UUID home = home(household.owner(), "200000.00", BOUGHT_ON);
        follow(household.owner(), home, "STATE", "OH");
        ohio.put("2026-3", "433.00");
        due();

        assertThat(homeIndex.refresh()).isEqualTo(1);

        JsonNode after = json(household.owner().get("/api/assets/" + home));
        // 200000 × 433 ÷ 220.45.
        assertThat(after.get("value").asString()).isEqualTo("392832.8400");
        assertThat(after.get("homeIndex").get("period").asString()).isEqualTo("2026-Q3");
        assertThat(sources(household.owner(), home))
                .containsExactly(
                        "INDEX@2026-09-30",
                        "INDEX@2026-06-30",
                        "INDEX@2015-06-30",
                        "MANUAL@2015-02-14");
    }

    @Test
    void a_quarter_not_yet_over_is_not_estimated() {
        Household household = loadedIndex();
        UUID home = home(household.owner(), "200000.00", BOUGHT_ON);
        ohio.put("2099-1", "440.00");
        due();
        homeIndex.refresh();

        follow(household.owner(), home, "STATE", "OH");

        assertThat(json(household.owner().get("/api/assets/" + home)).get("valueAsOf").asString())
                .isEqualTo("2026-09-30");
    }

    @Test
    void a_failed_or_refused_download_keeps_every_estimate_and_its_date() {
        Household household = loadedIndex();
        UUID home = home(household.owner(), "200000.00", BOUGHT_ON);
        follow(household.owner(), home, "STATE", "OH");

        source.failing = true;
        due();
        assertThat(homeIndex.refresh()).isZero();
        source.failing = false;
        source.only = "OH";
        due();
        assertThat(homeIndex.refresh()).isZero();

        JsonNode after = json(household.owner().get("/api/assets/" + home));
        assertThat(after.get("value").asString()).isEqualTo("391172.6000");
        assertThat(after.get("valueAsOf").asString()).isEqualTo("2026-09-30");
    }

    @Test
    void a_series_revised_past_the_bound_keeps_the_stored_one() {
        Household household = loadedIndex();
        UUID home = home(household.owner(), "200000.00", BOUGHT_ON);
        follow(household.owner(), home, "STATE", "OH");
        ohio.put("2026-3", "900.00");
        due();

        homeIndex.refresh();

        assertThat(json(household.owner().get("/api/assets/" + home)).get("value").asString())
                .isEqualTo("391172.6000");
    }

    @Test
    void a_refresh_moving_the_estimate_past_a_quarter_is_held_back() {
        Household household = loadedIndex();
        UUID home = home(household.owner(), "200000.00", BOUGHT_ON);
        follow(household.owner(), home, "STATE", "OH");
        // Each quarter revised by ×1.2, within the series' bound (×1.25); together the home's
        // estimate moves ×1.44, past its own (×1.25).
        ohio.put("2015-1", "183.71");
        ohio.put("2026-3", "517.40");
        due();

        assertThat(homeIndex.refresh()).isZero();

        JsonNode after = json(household.owner().get("/api/assets/" + home));
        assertThat(after.get("value").asString()).isEqualTo("391172.6000");
        assertThat(after.get("homeIndex").get("heldBack").asBoolean()).isTrue();
    }

    @Test
    void with_the_index_off_nothing_is_downloaded_and_system_health_reads_off() {
        loadedIndex();
        assertThat(lastResult()).isEqualTo(JobResult.SUCCEEDED);
        jdbc.update("UPDATE instance_settings SET house_price_index_enabled = false");
        int before = source.downloads;
        due();

        homeIndex.refresh();

        assertThat(source.downloads).isEqualTo(before);
        assertThat(lastResult()).isEqualTo(JobResult.SKIPPED);
    }

    @Test
    void a_failed_download_is_a_failed_run_on_system_health() {
        loadedIndex();
        source.failing = true;
        due();

        homeIndex.refresh();

        assertThat(lastResult()).isEqualTo(JobResult.FAILED);
    }

    private JobResult lastResult() {
        return jobs.statuses().stream()
                .filter(status -> status.key().equals(HomeIndexService.JOB_KEY))
                .findFirst()
                .orElseThrow()
                .lastResult();
    }

    @Test
    void a_download_is_not_due_again_within_the_month() {
        loadedIndex();
        int before = source.downloads;

        homeIndex.refresh();

        assertThat(source.downloads).isEqualTo(before);
    }

    // ------------------------------------------------------------------------- the areas

    @Test
    void any_member_reads_the_areas_and_nobody_signed_out_does() {
        Household household = loadedIndex();

        JsonNode areas = json(household.viewer().get("/api/house-price-index"));

        assertThat(areas.get("enabled").asBoolean()).isTrue();
        assertThat(areas.get("latest").asString()).isEqualTo("2026-Q3");
        assertThat(areas.get("states").size()).isEqualTo(51);
        assertThat(areas.get("metros").size()).isEqualTo(102);
        assertThat(names(areas.get("metros"))).contains("Columbus, OH", "Mansfield, OH");
        assertThat(browser().get("/api/house-price-index").status()).isEqualTo(401);
    }

    @Test
    void switching_the_index_on_asks_for_a_download_at_the_next_check() {
        Household household = seedHousehold();
        long settingsVersion =
                json(household.owner().get("/api/admin/settings")).get("version").asLong();

        ApiResponse saved =
                household
                        .owner()
                        .patch(
                                "/api/admin/settings",
                                "{\"housePriceIndexEnabled\":true,\"version\":"
                                        + settingsVersion
                                        + "}");

        assertThat(saved.status()).isEqualTo(200);
        assertThat(json(saved).get("housePriceIndexEnabled").asBoolean()).isTrue();
        assertThat(json(saved).get("housePriceIndexSource").asString()).isEqualTo("www.fhfa.gov");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT due_at IS NOT NULL FROM house_price_index_refresh",
                                Boolean.class))
                .isTrue();
    }

    // ------------------------------------------------------------ the bound cannot be skipped

    @Test
    void a_series_that_loses_its_older_quarters_does_not_wipe_the_estimates() {
        Household household = loadedIndex();
        UUID home = home(household.owner(), "200000.00", BOUGHT_ON);
        follow(household.owner(), home, "STATE", "OH");
        ohio.remove("2015-1");
        ohio.remove("2015-2");
        due();

        homeIndex.refresh();

        JsonNode after = json(household.owner().get("/api/assets/" + home));
        assertThat(after.get("value").asString()).isEqualTo("391172.6000");
        assertThat(sources(household.owner(), home))
                .containsExactly(
                        "INDEX@2026-09-30",
                        "INDEX@2026-06-30",
                        "INDEX@2015-06-30",
                        "MANUAL@2015-02-14");
    }

    @Test
    void a_first_estimate_after_a_gap_is_bounded_against_the_starting_value() {
        pennsylvania.put("2026-1", "200.00");
        Household household = loadedIndex();
        UUID home = home(household.owner(), "300000.00", "2026-02-01");
        follow(household.owner(), home, "STATE", "PA");
        // Q2 is missing, and Q3 is ×1.6: within ×1.5 a quarter across the gap, past ×1.25 on the
        // home with nothing recorded yet.
        pennsylvania.put("2026-3", "320.00");
        due();

        homeIndex.refresh();

        JsonNode after = json(household.owner().get("/api/assets/" + home));
        assertThat(after.get("value").asString()).isEqualTo("300000.0000");
        assertThat(after.get("homeIndex").get("heldBack").asBoolean()).isTrue();
        assertThat(sources(household.owner(), home)).containsExactly("MANUAL@2026-02-01");
    }

    @Test
    void a_download_whose_every_series_is_refused_is_not_recorded_as_stored() {
        loadedIndex();
        Object loadedBefore =
                jdbc.queryForObject(
                        "SELECT loaded_at FROM house_price_index_refresh", Object.class);
        source.factor = new BigDecimal("2");
        source.ohioName = "Ohio renamed";
        due();

        homeIndex.refresh();

        assertThat(
                        jdbc.queryForObject(
                                "SELECT loaded_at FROM house_price_index_refresh", Object.class))
                .isEqualTo(loadedBefore);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT name FROM house_price_index_places WHERE place_id = 'OH'",
                                String.class))
                .isEqualTo("Ohio");
        assertThat(lastResult()).isEqualTo(JobResult.FAILED);
    }

    @Test
    void an_echo_of_an_estimate_from_a_home_that_stopped_following_changes_nothing() {
        Household household = loadedIndex();
        UUID home = home(household.owner(), "200000.00", BOUGHT_ON);
        follow(household.owner(), home, "STATE", "OH");
        household
                .owner()
                .patch(
                        "/api/assets/" + home,
                        "{\"estimate\":null,\"version\":" + version(household.owner(), home) + "}");

        ApiResponse saved =
                household
                        .owner()
                        .patch(
                                "/api/assets/" + home,
                                "{\"name\":\"Our house\",\"valuation\":\"MANUAL\","
                                        + "\"value\":\"391172.60\",\"valueAsOf\":\"2026-09-30\","
                                        + "\"version\":"
                                        + version(household.owner(), home)
                                        + "}");

        assertThat(saved.status()).isEqualTo(200);
        assertThat(sources(household.owner(), home))
                .containsExactly(
                        "INDEX@2026-09-30",
                        "INDEX@2026-06-30",
                        "INDEX@2015-06-30",
                        "MANUAL@2015-02-14");
    }

    // ------------------------------------------------------------------------ the transports

    @Test
    void the_cookie_transport_needs_a_csrf_token_for_the_new_fields() {
        Household household = loadedIndex();
        UUID home = home(household.owner(), "200000.00", BOUGHT_ON);

        ApiResponse refused =
                signIn(OWNER_EMAIL, OWNER_SECRET)
                        .withoutCsrfToken()
                        .patch(
                                "/api/assets/" + home,
                                "{\"estimate\":\"HOUSE_PRICE_INDEX\",\"indexArea\":\"STATE\","
                                        + "\"indexPlaceId\":\"OH\",\"version\":"
                                        + version(household.owner(), home)
                                        + "}");

        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.stringField("code")).isEqualTo("csrf-token-required");
        assertThat(json(household.owner().get("/api/assets/" + home)).get("estimate").isNull())
                .isTrue();
    }

    @Test
    void the_bearer_transport_starts_it_and_reads_the_areas_identically() {
        Household household = loadedIndex();
        UUID home = home(household.owner(), "200000.00", BOUGHT_ON);
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
        ApiClient viewersPhone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone");

        assertThat(follow(phone, home, "STATE", "OH").status()).isEqualTo(200);
        assertThat(viewersPhone.get("/api/house-price-index").status()).isEqualTo(200);
        assertThat(
                        viewersPhone
                                .patch(
                                        "/api/assets/" + home,
                                        "{\"estimate\":null,\"version\":"
                                                + version(phone, home)
                                                + "}")
                                .status())
                .isEqualTo(403);
    }

    @Test
    void anybody_but_the_administrator_is_refused_and_the_index_stays_off() {
        Household household = seedHousehold();
        long settingsVersion =
                json(household.owner().get("/api/admin/settings")).get("version").asLong();

        ApiResponse refused =
                household
                        .member()
                        .patch(
                                "/api/admin/settings",
                                "{\"housePriceIndexEnabled\":true,\"version\":"
                                        + settingsVersion
                                        + "}");

        assertThat(refused.status()).isEqualTo(403);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT house_price_index_enabled FROM instance_settings",
                                Boolean.class))
                .isFalse();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT due_at IS NULL FROM house_price_index_refresh",
                                Boolean.class))
                .isTrue();
    }

    // ----------------------------------------------------------------------------- helpers

    /** A household, the index switched on, and the fake file downloaded and stored. */
    private Household loadedIndex() {
        Household household = seedHousehold();
        jdbc.update("UPDATE instance_settings SET house_price_index_enabled = true");
        due();
        homeIndex.refresh();
        assertThat(source.downloads).isPositive();
        return household;
    }

    private void due() {
        jdbc.update("UPDATE house_price_index_refresh SET due_at = now()");
    }

    private ApiResponse follow(ApiClient client, UUID home, String area, String placeId) {
        return client.patch(
                "/api/assets/" + home,
                "{\"estimate\":\"HOUSE_PRICE_INDEX\",\"indexArea\":\""
                        + area
                        + "\",\"indexPlaceId\":\""
                        + placeId
                        + "\",\"version\":"
                        + version(signIn(OWNER_EMAIL, OWNER_SECRET), home)
                        + "}");
    }

    private UUID home(ApiClient client, String value, String day) {
        return create(
                client,
                """
                {"name":"Home","kind":"PROPERTY","valuation":"MANUAL","value":"%s",
                 "valueAsOf":"%s"}
                """
                        .formatted(value, day));
    }

    private static String car() {
        return """
                {"name":"Car","kind":"VEHICLE","valuation":"MANUAL","value":"16500.00",
                 "valueAsOf":"2026-11-01"}
                """;
    }

    private UUID create(ApiClient client, String body) {
        ApiResponse response = client.post("/api/assets", body);
        if (response.status() != 201) {
            throw new AssertionError("could not create an asset: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    /** Another household's home, seeded around uq_households_singleton as AssetCrossHouseholdIT. */
    private UUID theirHome() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID asset = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO users (id, email, display_name)"
                                            + " VALUES (?, 'grace-elsewhere@example.com', 'Grace')",
                                    owner);
                            jdbc.update(
                                    "INSERT INTO households (id, name, base_currency)"
                                            + " VALUES (?, ?, 'USD')",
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
                                            + " valuation) VALUES (?, ?, 'Their home',"
                                            + " 'PROPERTY', 'USD', 'MANUAL')",
                                    asset,
                                    household);
                            jdbc.update(
                                    "INSERT INTO asset_values (id, household_id, asset_id, value,"
                                            + " value_as_of) VALUES (?, ?, ?, 250000.0000,"
                                            + " DATE '2015-02-14')",
                                    UUID.randomUUID(),
                                    household,
                                    asset);
                        });
        return asset;
    }

    private long version(ApiClient client, UUID asset) {
        return json(client.get("/api/assets/" + asset)).get("version").asLong();
    }

    /** Each entry as SOURCE@day, newest first. */
    private List<String> sources(ApiClient client, UUID asset) {
        List<String> found = new ArrayList<>();
        for (JsonNode entry :
                json(client.get("/api/assets/" + asset + "/value-entries")).get("content")) {
            found.add(entry.get("source").asString() + "@" + entry.get("date").asString());
        }
        return found;
    }

    private String entryId(ApiClient client, UUID asset, String sourceAtDay) {
        for (JsonNode entry :
                json(client.get("/api/assets/" + asset + "/value-entries")).get("content")) {
            if ((entry.get("source").asString() + "@" + entry.get("date").asString())
                    .equals(sourceAtDay)) {
                return entry.get("id").asString();
            }
        }
        throw new AssertionError("no entry " + sourceAtDay);
    }

    private static List<String> names(JsonNode places) {
        List<String> found = new ArrayList<>();
        places.forEach(place -> found.add(place.get("name").asString()));
        return found;
    }

    private static JsonNode json(ApiResponse response) {
        return JSON.readTree(response.body());
    }

    /**
     * A file shaped like FHFA's: Ohio as {@link #ohio} says, Columbus and Mansfield, and enough
     * other states and metros to pass the whole-file minimums.
     */
    private String file() {
        StringBuilder csv =
                new StringBuilder(
                        "hpi_type,hpi_flavor,frequency,level,place_name,place_id,yr,period,"
                                + "index_nsa,index_sa\n");
        ohio.forEach(
                (quarter, value) -> {
                    String[] parts = quarter.split("-");
                    csv.append("traditional,purchase-only,quarterly,State,Ohio,OH,")
                            .append(parts[0])
                            .append(',')
                            .append(parts[1])
                            .append(',')
                            .append(scaled(value))
                            .append(",\n");
                });
        pennsylvania.forEach(
                (quarter, value) -> {
                    String[] parts = quarter.split("-");
                    csv.append("traditional,purchase-only,quarterly,State,Pennsylvania,PA,")
                            .append(parts[0])
                            .append(',')
                            .append(parts[1])
                            .append(',')
                            .append(scaled(value))
                            .append(",\n");
                });
        csv.append("traditional,all-transactions,quarterly,State,Ohio,OH,1990,1,")
                .append(scaled("120.30"))
                .append(",\n");
        if (source.only == null) {
            for (int i = 0; i < 50; i++) {
                String code = "" + (char) ('A' + i / 26) + (char) ('A' + i % 26);
                csv.append("traditional,purchase-only,quarterly,State,State ")
                        .append(code)
                        .append(',')
                        .append(code)
                        .append(",2026,3,")
                        .append(scaled("100.00"))
                        .append(",\n");
            }
            for (int i = 0; i < 100; i++) {
                csv.append("traditional,all-transactions,quarterly,MSA,\"Metro ")
                        .append(i)
                        .append(", ZZ\",")
                        .append(20000 + i)
                        .append(",2026,3,")
                        .append(scaled("100.00"))
                        .append(",\n");
            }
        }
        csv.append("traditional,purchase-only,quarterly,MSA,\"Columbus, OH\",18140,2015,1,")
                .append(scaled("190"))
                .append(",\n");
        csv.append("traditional,all-transactions,quarterly,MSA,\"Mansfield, OH\",31900,")
                .append("2015,1,")
                .append(scaled("160.75"))
                .append(",\n");
        csv.append("traditional,all-transactions,quarterly,MSA,\"Mansfield, OH\",31900,")
                .append("2026,3,")
                .append(scaled("301.00"))
                .append(",\n");
        String text = csv.toString();
        return source.ohioName == null
                ? text
                : text.replace(",Ohio,OH,", "," + source.ohioName + ",OH,");
    }

    /** An index as the file writes it, times {@link FakeSource#factor} when a test sets one. */
    private String scaled(String value) {
        BigDecimal factor = source.factor;
        return factor == null ? value : new BigDecimal(value).multiply(factor).toPlainString();
    }

    /** Serves {@link #file()}, or fails, and counts how often it was asked. */
    private final class FakeSource implements HousePriceIndexSource {

        volatile boolean failing;
        volatile String only;
        volatile BigDecimal factor;
        volatile String ohioName;
        volatile int downloads;

        @Override
        public String host() {
            return "www.fhfa.gov";
        }

        @Override
        public HousePriceIndexFile.Contents download() throws Unavailable {
            downloads++;
            if (failing) {
                throw new Unavailable("unreachable");
            }
            try {
                return HousePriceIndexFile.read(file().getBytes(StandardCharsets.UTF_8));
            } catch (HousePriceIndexFile.Refused refused) {
                throw new Unavailable(refused.reason(), refused);
            }
        }
    }
}
