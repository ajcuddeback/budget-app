package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.budgetowl.admin.service.AdminService;
import com.budgetowl.asset.service.VehicleEstimates;
import com.budgetowl.common.jobs.BackgroundJobs;
import com.budgetowl.common.jobs.JobResult;
import com.budgetowl.common.jobs.JobStatus;
import com.budgetowl.instance.service.VinDecoder;
import com.budgetowl.instance.service.VinDecoder.Decoded;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A vehicle's details, its estimated value and the VIN lookup over real HTTP (#151, #63,
 * docs/features/assets.md "Vehicle value"): the mandatory set, the curve as value entries, the
 * rules that turn it off, an older client's edit, and the lookup's switch, limits and refusals. The
 * decoder is a recording stand-in: nothing here reaches the internet.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@CoversMoneyWrites(
        value = {"AssetService#create", "AssetService#update"},
        writers = {com.budgetowl.asset.service.AssetService.class})
class VehicleIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    /** Fourteen whole months ago: fifteen points, the purchase and fourteen anniversaries. */
    private static LocalDate bought() {
        return today().minusMonths(14);
    }

    /**
     * Ten days before {@link #BOUGHT}: no anniversary falls on today, so a value typed today stays
     * the newest entry until the next point.
     */
    private static LocalDate boughtOffAnniversary() {
        return bought().minusDays(10);
    }

    /** Between two anniversaries, so a typed value never shares a day with a point. */
    private static LocalDate typed() {
        return today().minusDays(45);
    }

    private static final String VIN = "19XFC1F35ME000000";

    private static String car() {
        return """
            {"name":"Civic","kind":"VEHICLE","valuation":"MANUAL","value":"24000.00",
             "valueAsOf":"%s"}
            """
                .formatted(typed());
    }

    private static String home() {
        return """
            {"name":"Home","kind":"PROPERTY","valuation":"MANUAL","value":"410000.00",
             "valueAsOf":"%s"}
            """
                .formatted(today());
    }

    private static final String THEIR_HOUSEHOLD = "Hopper";

    @Autowired private RecordingDecoder decoder;
    @Autowired private VehicleEstimates estimates;
    @Autowired private BackgroundJobs jobs;
    @Autowired private PlatformTransactionManager transactionManager;

    @TestConfiguration
    static class StandIn {

        @Bean
        @Primary
        RecordingDecoder recordingDecoder() {
            return new RecordingDecoder();
        }
    }

    /** Records each VIN it is asked about and answers what the test says. */
    static final class RecordingDecoder implements VinDecoder {

        final List<String> asked = new CopyOnWriteArrayList<>();
        volatile Decoded answer = new Decoded(2021, "HONDA", "Civic", "EX");
        volatile boolean fail;

        @Override
        public String host() {
            return "vpic.test";
        }

        @Override
        public Decoded decode(String vin) throws Unavailable {
            asked.add(vin);
            if (fail) {
                throw new Unavailable("timeout");
            }
            return answer;
        }
    }

    @BeforeEach
    void resetTheDecoder() {
        decoder.asked.clear();
        decoder.answer = new Decoded(2021, "HONDA", "Civic", "EX");
        decoder.fail = false;
    }

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = ?", THEIR_HOUSEHOLD);
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    // ------------------------------------------------------------------------ the mandatory set

    @Test
    void an_unauthenticated_request_is_refused() {
        seedHousehold();
        ApiClient nobody = browser();

        assertThat(nobody.put("/api/assets/" + UUID.randomUUID() + "/vehicle", "{}").status())
                .isEqualTo(401);
        assertThat(nobody.post("/api/vin-lookup", lookup(VIN)).status()).isEqualTo(401);
        assertThat(nobody.get("/api/vin-lookup").status()).isEqualTo(401);
    }

    @Test
    void a_viewer_may_write_nothing_whether_or_not_the_ids_exist_on_either_transport() {
        Household household = seedHousehold();
        UUID car = create(household.owner(), car());
        switchLookup(household.owner(), true);

        for (ApiClient viewer :
                List.of(household.viewer(), mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone"))) {
            ApiResponse real = viewer.put(vehiclePath(car), estimateOn(version(household, car)));
            ApiResponse unknown =
                    viewer.put(vehiclePath(UUID.randomUUID()), estimateOn(version(household, car)));
            ApiResponse looked = viewer.post("/api/vin-lookup", lookup(VIN));

            assertThat(real.status()).isEqualTo(403);
            assertThat(real.stringField("code")).isEqualTo("read-only-role");
            assertThat(unknown.status()).isEqualTo(403);
            assertThat(looked.status()).isEqualTo(403);
        }
        assertThat(decoder.asked).isEmpty();
        assertThat(asset(household.owner(), car).path("estimate").isNull()).isTrue();
    }

    @Test
    void a_write_without_a_csrf_token_is_refused_on_the_cookie_transport() {
        Household household = seedHousehold();
        UUID car = create(household.owner(), car());
        switchLookup(household.owner(), true);
        ApiClient forged = signIn(OWNER_EMAIL, OWNER_SECRET).withoutCsrfToken();

        ApiResponse saved = forged.put(vehiclePath(car), estimateOn(version(household, car)));
        ApiResponse looked = forged.post("/api/vin-lookup", lookup(VIN));

        assertThat(saved.status()).isEqualTo(403);
        assertThat(saved.stringField("code")).isEqualTo("csrf-token-required");
        assertThat(looked.status()).isEqualTo(403);
        assertThat(decoder.asked).isEmpty();
    }

    @Test
    void a_member_may_write_on_the_bearer_transport_too() {
        Household household = seedHousehold();
        UUID car = create(household.owner(), car());
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");

        assertThat(phone.put(vehiclePath(car), estimateOn(version(household, car))).status())
                .isEqualTo(200);
        assertThat(
                        household
                                .member()
                                .put(vehiclePath(car), estimateOn(version(household, car)))
                                .status())
                .isEqualTo(200);
    }

    @Test
    void the_purchase_cannot_be_cleared_while_the_estimate_needs_it() {
        Household household = seedHousehold();
        UUID car = create(household.owner(), car());
        household.owner().put(vehiclePath(car), estimateOn(version(household, car)));

        // The details replace what is stored, and an estimate that is on needs its purchase.
        ApiResponse refused =
                household.owner().put(vehiclePath(car), details(version(household, car)));

        assertThat(refused.status()).isEqualTo(400);
        assertThat(field(refused)).isEqualTo("purchasePrice");
        assertThat(asset(household.owner(), car).path("vehicle").path("purchasePrice").asString())
                .isEqualTo("32000.0000");
    }

    @Test
    void an_unknown_id_and_another_households_vehicle_are_the_same_404() {
        Household household = seedHousehold();
        UUID theirs = seedTheirCar();

        ApiResponse unknown = household.owner().put(vehiclePath(UUID.randomUUID()), details(0));
        ApiResponse foreign = household.owner().put(vehiclePath(theirs), details(0));

        assertThat(unknown.status()).isEqualTo(404);
        assertThat(foreign.status()).isEqualTo(404);
        assertThat(foreign.stringField("code")).isEqualTo("not-found");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT vehicle_make IS NULL FROM assets WHERE id = ?",
                                Boolean.class,
                                theirs))
                .isTrue();
    }

    @Test
    void a_stale_version_is_a_409() {
        Household household = seedHousehold();
        UUID car = create(household.owner(), car());

        ApiResponse stale = household.owner().put(vehiclePath(car), details(99));

        assertThat(stale.status()).isEqualTo(409);
        assertThat(stale.stringField("code")).isEqualTo("stale-version");
    }

    @Test
    void only_a_vehicle_has_vehicle_details() {
        Household household = seedHousehold();
        UUID home = create(household.owner(), home());

        ApiResponse refused =
                household.owner().put(vehiclePath(home), details(version(household, home)));

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.stringField("code")).isEqualTo("validation-failed");
        assertThat(field(refused)).isEqualTo("kind");
        assertThat(asset(household.owner(), home).path("vehicle").isNull()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "\"yearlyRate\":\"4.9\"",
                "\"yearlyRate\":\"41\"",
                "\"yearlyRate\":\"15.25\"",
                "\"yearlyRate\":15",
                "\"modelYear\":1899",
                "\"make\":\""
                        + "M"
                        + "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\"",
                "\"vin\":\"19XFC1F35ME00000O\"",
                "\"purchasePrice\":\"-1\"",
                "\"purchasePrice\":\"12.123\"",
                "\"purchaseDate\":\"2999-01-01\"",
                "\"startFrom\":\"TOMORROW\"",
                "\"estimate\":\"HOUSE_PRICE_INDEX\"",
                "\"householdId\":\"00000000-0000-0000-0000-000000000001\""
            })
    void a_malformed_detail_is_refused_and_nothing_is_saved(String bad) {
        Household household = seedHousehold();
        UUID car = create(household.owner(), car());

        ApiResponse refused =
                household
                        .owner()
                        .put(
                                vehiclePath(car),
                                "{\"purchasePrice\":\"32000\",\"purchaseDate\":\"%s\",%s,\"version\":%d}"
                                        .formatted(bought(), bad, version(household, car)));

        assertThat(refused.status()).isEqualTo(400);
        JsonNode stored = asset(household.owner(), car);
        assertThat(stored.path("vehicle").path("purchasePrice").isNull()).isTrue();
        assertThat(stored.path("estimate").isNull()).isTrue();
    }

    // -------------------------------------------------------------------------------- the details

    @Test
    void details_are_saved_and_the_vin_never_comes_back_whole() {
        Household household = seedHousehold();
        UUID car = create(household.owner(), car());

        ApiResponse saved =
                household
                        .owner()
                        .put(
                                vehiclePath(car),
                                """
                                {"modelYear":2021,"make":" Honda ","model":"Civic","trim":"EX",
                                 "vin":" 19xfc1f35me000000 ","purchasePrice":"32000.00",
                                 "purchaseDate":"%s","boughtNew":false,"version":%d}
                                """
                                        .formatted(bought(), version(household, car)));

        assertThat(saved.status()).isEqualTo(200);
        JsonNode vehicle = JSON.readTree(saved.body()).path("vehicle");
        assertThat(vehicle.path("modelYear").asInt()).isEqualTo(2021);
        assertThat(vehicle.path("make").asString()).isEqualTo("Honda");
        assertThat(vehicle.path("vinEnding").asString()).isEqualTo("000000");
        assertThat(saved.body()).doesNotContain("19XFC1F35ME").doesNotContain("19xfc1f35me");
        assertThat(asset(household.viewer(), car).toString()).doesNotContain("19XFC1F35ME");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT vehicle_vin FROM assets WHERE id = ?", String.class, car))
                .isEqualTo(VIN);
        // Saving details is not an estimate: the value is the one typed.
        assertThat(JSON.readTree(saved.body()).path("estimate").isNull()).isTrue();
        assertThat(value(saved)).isEqualByComparingTo("24000");
    }

    @Test
    void an_absent_vin_is_kept_and_a_null_one_forgotten() {
        Household household = seedHousehold();
        UUID car = create(household.owner(), car());
        household
                .owner()
                .put(
                        vehiclePath(car),
                        "{\"vin\":\"%s\",\"version\":%d}".formatted(VIN, version(household, car)));

        household
                .owner()
                .put(
                        vehiclePath(car),
                        "{\"make\":\"Honda\",\"version\":%d}".formatted(version(household, car)));
        assertThat(asset(household.owner(), car).path("vehicle").path("vinEnding").asString())
                .isEqualTo("000000");

        household
                .owner()
                .put(
                        vehiclePath(car),
                        "{\"vin\":null,\"version\":%d}".formatted(version(household, car)));
        assertThat(asset(household.owner(), car).path("vehicle").path("vinEnding").isNull())
                .isTrue();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT vehicle_vin IS NULL FROM assets WHERE id = ?",
                                Boolean.class,
                                car))
                .isTrue();
    }

    // ------------------------------------------------------------------------------- the estimate

    @Test
    void turning_the_estimate_on_writes_the_curve_and_the_value_follows_it() {
        Household household = seedHousehold();
        UUID car = create(household.owner(), car());

        ApiResponse on =
                household.owner().put(vehiclePath(car), estimateOn(version(household, car)));

        assertThat(on.status()).isEqualTo(200);
        JsonNode body = JSON.readTree(on.body());
        assertThat(body.path("estimate").asString()).isEqualTo("DEPRECIATION");
        assertThat(body.path("valuation").asString()).isEqualTo("MANUAL");
        // 32,000 × (0.85 − 0.15 × 0.85 × 2/12): fourteen months of a used car at 15 %.
        assertThat(value(on)).isEqualByComparingTo("26520.00");
        assertThat(body.path("valueAsOf").asString()).isEqualTo(bought().plusMonths(14).toString());
        assertThat(body.path("valueSource").asString()).isEqualTo("ESTIMATE");
        JsonNode vehicle = body.path("vehicle");
        assertThat(vehicle.path("estimateRate").asString()).isEqualTo("15.0");
        assertThat(vehicle.path("estimateFrom").asString()).isEqualTo("PURCHASE");
        assertThat(vehicle.path("estimateStartDate").asString()).isEqualTo(bought().toString());
        assertThat(new BigDecimal(vehicle.path("estimateStartValue").asString()))
                .isEqualByComparingTo("32000");
        assertThat(vehicle.path("newCarFirstYear").asBoolean()).isFalse();
        // The value shown is the estimate already: nothing to wait for.
        assertThat(vehicle.path("estimateShowsFrom").isNull()).isTrue();
        assertThat(estimatePoints(car)).isEqualTo(15);
        // The typed value is still in its history.
        assertThat(manualEntries(car)).isEqualTo(1);
    }

    @Test
    void a_new_car_takes_its_bigger_first_year_drop() {
        Household household = seedHousehold();
        UUID car = create(household.owner(), car());

        ApiResponse on =
                household
                        .owner()
                        .put(
                                vehiclePath(car),
                                """
                                {"purchasePrice":"32000.00","purchaseDate":"%s","boughtNew":true,
                                 "estimate":"DEPRECIATION","version":%d}
                                """
                                        .formatted(bought(), version(household, car)));

        // 32,000 × (0.80 − 0.80 × 0.15 × 2/12)
        assertThat(value(on)).isEqualByComparingTo("24960.00");
        assertThat(JSON.readTree(on.body()).path("vehicle").path("newCarFirstYear").asBoolean())
                .isTrue();
    }

    @Test
    void the_value_history_and_net_worth_follow_the_curve() {
        Household household = seedHousehold();
        UUID car = create(household.owner(), car());
        household.owner().put(vehiclePath(car), estimateOn(version(household, car)));

        JsonNode history =
                JSON.readTree(
                        household
                                .viewer()
                                .get("/api/assets/" + car + "/value-history?range=all")
                                .body());
        JsonNode netWorth = JSON.readTree(household.viewer().get("/api/net-worth").body());

        assertThat(history.path("points").get(0).path("day").asString())
                .isEqualTo(bought().toString());
        assertThat(new BigDecimal(history.path("points").get(0).path("value").asString()))
                .isEqualByComparingTo("32000");
        assertThat(history.path("points").size()).isGreaterThanOrEqualTo(15);
        assertThat(new BigDecimal(netWorth.path("assets").asString()))
                .isEqualByComparingTo("26520.00");
    }

    @Test
    void equity_against_a_linked_car_loan_uses_the_estimate() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID car = create(owner, car());
        UUID loan = createDebt(owner, "Car loan", "10000.00", "5.0", "300.00", null);
        owner.patch(
                "/api/assets/" + car,
                "{\"debtId\":\"%s\",\"version\":%d}".formatted(loan, version(household, car)));

        ApiResponse on = owner.put(vehiclePath(car), estimateOn(version(household, car)));

        assertThat(new BigDecimal(JSON.readTree(on.body()).path("equity").asString()))
                .isEqualByComparingTo("16520.00");
    }

    @Test
    void saving_the_same_settings_again_changes_no_entry() {
        Household household = seedHousehold();
        UUID car = create(household.owner(), car());
        household.owner().put(vehiclePath(car), estimateOn(version(household, car)));
        List<UUID> before = estimateIds(car);

        household.owner().put(vehiclePath(car), estimateOn(version(household, car)));

        assertThat(estimateIds(car)).containsExactlyInAnyOrderElementsOf(before);
    }

    @Test
    void a_changed_rate_redraws_the_curve_from_its_start() {
        Household household = seedHousehold();
        UUID car = create(household.owner(), car());
        household.owner().put(vehiclePath(car), estimateOn(version(household, car)));

        ApiResponse redrawn =
                household
                        .owner()
                        .put(
                                vehiclePath(car),
                                """
                                {"purchasePrice":"32000.00","purchaseDate":"%s","boughtNew":false,
                                 "yearlyRate":"20","version":%d}
                                """
                                        .formatted(bought(), version(household, car)));

        // Still on (absent leaves it), now at 20 %: 32,000 × (0.80 − 0.20 × 0.80 × 2/12).
        assertThat(JSON.readTree(redrawn.body()).path("estimate").asString())
                .isEqualTo("DEPRECIATION");
        assertThat(value(redrawn)).isEqualByComparingTo("24746.67");
        assertThat(estimatePoints(car)).isEqualTo(15);
    }

    @Test
    void the_curve_can_start_from_the_latest_typed_value() {
        Household household = seedHousehold();
        UUID car = create(household.owner(), car());

        ApiResponse on =
                household
                        .owner()
                        .put(
                                vehiclePath(car),
                                """
                                {"purchasePrice":"32000.00","purchaseDate":"%s",
                                 "startFrom":"VALUE","estimate":"DEPRECIATION","version":%d}
                                """
                                        .formatted(bought(), version(household, car)));

        JsonNode vehicle = JSON.readTree(on.body()).path("vehicle");
        assertThat(vehicle.path("estimateFrom").asString()).isEqualTo("VALUE");
        assertThat(vehicle.path("estimateStartDate").asString()).isEqualTo(typed().toString());
        assertThat(new BigDecimal(vehicle.path("estimateStartValue").asString()))
                .isEqualByComparingTo("24000");
        // One anniversary of the typed value has passed: 24,000 × (1 − 0.15/12).
        assertThat(value(on)).isEqualByComparingTo("23700.00");
        assertThat(estimatePoints(car)).isEqualTo(1);
    }

    @Test
    void an_estimate_needs_what_was_paid_and_when() {
        Household household = seedHousehold();
        UUID car = create(household.owner(), car());

        ApiResponse noPrice =
                household
                        .owner()
                        .put(
                                vehiclePath(car),
                                "{\"purchaseDate\":\"%s\",\"estimate\":\"DEPRECIATION\",\"version\":%d}"
                                        .formatted(bought(), version(household, car)));
        ApiResponse noDate =
                household
                        .owner()
                        .put(
                                vehiclePath(car),
                                "{\"purchasePrice\":\"32000\",\"estimate\":\"DEPRECIATION\",\"version\":%d}"
                                        .formatted(version(household, car)));
        ApiResponse byPatch =
                household
                        .owner()
                        .patch(
                                "/api/assets/" + car,
                                "{\"estimate\":\"DEPRECIATION\",\"version\":%d}"
                                        .formatted(version(household, car)));

        assertThat(field(noPrice)).isEqualTo("purchasePrice");
        assertThat(field(noDate)).isEqualTo("purchaseDate");
        assertThat(byPatch.status()).isEqualTo(400);
        assertThat(field(byPatch)).isEqualTo("purchasePrice");
        assertThat(estimatePoints(car)).isZero();
    }

    @Test
    void a_sold_car_is_not_estimated_but_one_sold_while_estimated_keeps_its_details_editable() {
        Household household = seedHousehold();
        UUID sold = create(household.owner(), car());
        sell(household, sold);

        ApiResponse byPut =
                household.owner().put(vehiclePath(sold), estimateOn(version(household, sold)));
        ApiResponse byPatch =
                household
                        .owner()
                        .patch(
                                "/api/assets/" + sold,
                                "{\"estimate\":\"DEPRECIATION\",\"version\":%d}"
                                        .formatted(version(household, sold)));

        for (ApiResponse refused : List.of(byPut, byPatch)) {
            assertThat(refused.status()).isEqualTo(400);
            assertThat(field(refused)).isEqualTo("estimate");
        }
        assertThat(estimatePoints(sold)).isZero();
        assertThat(asset(household.owner(), sold).path("estimate").isNull()).isTrue();

        UUID estimated = create(household.owner(), car());
        household.owner().put(vehiclePath(estimated), estimateOn(version(household, estimated)));
        sell(household, estimated);
        ApiResponse edited =
                household
                        .owner()
                        .put(vehiclePath(estimated), estimateOn(version(household, estimated)));
        assertThat(edited.status()).as(edited.body()).isEqualTo(200);
    }

    @Test
    void the_curve_would_pass_the_cap_on_values_and_is_refused_whole() {
        Household household = seedHousehold();
        UUID car = create(household.owner(), car());
        UUID householdId =
                jdbc.queryForObject(
                        "SELECT household_id FROM assets WHERE id = ?", UUID.class, car);
        jdbc.update(
                "INSERT INTO asset_values (id, household_id, asset_id, value, value_as_of)"
                        + " SELECT gen_random_uuid(), ?, ?, 1000, DATE '1950-01-01' + n"
                        + " FROM generate_series(1, 990) AS n",
                householdId,
                car);

        ApiResponse refused =
                household.owner().put(vehiclePath(car), estimateOn(version(household, car)));

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("asset-limit-reached");
        assertThat(estimatePoints(car)).isZero();
        assertThat(asset(household.owner(), car).path("estimate").isNull()).isTrue();
    }

    // ------------------------------------------------------------------- what turns it off (#63)

    @Test
    void typing_a_different_value_turns_the_estimate_off_and_it_holds_from_its_day() {
        Household household = seedHousehold();
        UUID car = create(household.owner(), car());
        household.owner().put(vehiclePath(car), estimateOn(version(household, car)));

        ApiResponse typed =
                household
                        .owner()
                        .patch(
                                "/api/assets/" + car,
                                "{\"value\":\"21000.00\",\"valueAsOf\":\"%s\",\"version\":%d}"
                                        .formatted(today(), version(household, car)));

        assertThat(typed.status()).isEqualTo(200);
        assertThat(JSON.readTree(typed.body()).path("estimate").isNull()).isTrue();
        assertThat(value(typed)).isEqualByComparingTo("21000");
        assertThat(JSON.readTree(typed.body()).path("valueSource").asString()).isEqualTo("MANUAL");
        // The curve's past stays as history; the settings stay for turning it back on.
        assertThat(estimatePoints(car)).isEqualTo(15);
        assertThat(JSON.readTree(typed.body()).path("vehicle").path("estimateRate").asString())
                .isEqualTo("15.0");
    }

    @Test
    void a_past_typed_value_removes_the_points_after_it() {
        Household household = seedHousehold();
        UUID car = create(household.owner(), car());
        household.owner().put(vehiclePath(car), estimateOn(version(household, car)));
        LocalDate earlier = bought().plusMonths(10).plusDays(3);

        ApiResponse added =
                household
                        .owner()
                        .post(
                                "/api/assets/" + car + "/value-entries",
                                "{\"value\":\"27000\",\"date\":\"%s\"}".formatted(earlier));

        assertThat(added.status()).isEqualTo(201);
        assertThat(asset(household.owner(), car).path("estimate").isNull()).isTrue();
        // The purchase and ten anniversaries stay; the four after the typed day go.
        assertThat(estimatePoints(car)).isEqualTo(11);
        // The latest entry is now the member's typed 24,000.
        assertThat(new BigDecimal(asset(household.owner(), car).path("value").asString()))
                .isEqualByComparingTo("24000");
    }

    @Test
    void an_older_client_renaming_the_car_leaves_the_estimate_on() {
        Household household = seedHousehold();
        UUID car = create(household.owner(), car());
        household.owner().put(vehiclePath(car), estimateOn(version(household, car)));
        List<UUID> before = estimateIds(car);
        JsonNode now = asset(household.owner(), car);

        // What a 0.6 phone sends: a rename alone, then a rename with the value it read.
        ApiResponse renamed =
                household
                        .owner()
                        .patch(
                                "/api/assets/" + car,
                                "{\"name\":\"Our Civic\",\"version\":%d}"
                                        .formatted(now.path("version").asLong()));
        JsonNode after = JSON.readTree(renamed.body());
        ApiResponse echoed =
                household
                        .owner()
                        .patch(
                                "/api/assets/" + car,
                                "{\"name\":\"The Civic\",\"valuation\":\"MANUAL\",\"value\":\"%s\",\"valueAsOf\":\"%s\",\"version\":%d}"
                                        .formatted(
                                                after.path("value").asString(),
                                                after.path("valueAsOf").asString(),
                                                after.path("version").asLong()));

        assertThat(renamed.status()).isEqualTo(200);
        assertThat(echoed.status()).isEqualTo(200);
        JsonNode body = JSON.readTree(echoed.body());
        assertThat(body.path("name").asString()).isEqualTo("The Civic");
        assertThat(body.path("estimate").asString()).isEqualTo("DEPRECIATION");
        assertThat(value(echoed)).isEqualByComparingTo("26520.00");
        assertThat(manualEntries(car)).isEqualTo(1);
        assertThat(estimateIds(car)).containsExactlyInAnyOrderElementsOf(before);
    }

    @Test
    void an_older_clients_echo_of_a_value_typed_today_leaves_a_new_estimate_on() {
        Household household = seedHousehold();
        // Created and estimated the same day, bought off the anniversary of today: the shown value
        // is still the typed one, a MANUAL entry, until the first point after it.
        UUID car = create(household.owner(), carTypedOn(today()));
        ApiResponse on =
                household
                        .owner()
                        .put(
                                vehiclePath(car),
                                estimateOn(
                                        version(household, car),
                                        boughtOffAnniversary(),
                                        "PURCHASE"));
        // The card says when the estimate takes over from the value typed today.
        assertThat(JSON.readTree(on.body()).path("vehicle").path("estimateShowsFrom").asString())
                .isEqualTo(boughtOffAnniversary().plusMonths(15).toString());

        ApiResponse echoed = echo(household, car);

        assertThat(echoed.status()).isEqualTo(200);
        assertThat(JSON.readTree(echoed.body()).path("estimate").asString())
                .isEqualTo("DEPRECIATION");
        assertThat(value(echoed)).isEqualByComparingTo("24000");
        assertThat(estimatePoints(car)).isEqualTo(15);
        assertThat(manualEntries(car)).isEqualTo(1);
    }

    @Test
    void an_older_clients_echo_in_the_first_month_after_a_value_start_leaves_it_on() {
        Household household = seedHousehold();
        UUID car = create(household.owner(), carTypedOn(today().minusDays(10)));
        household
                .owner()
                .put(vehiclePath(car), estimateOn(version(household, car), bought(), "VALUE"));

        ApiResponse echoed = echo(household, car);

        assertThat(echoed.status()).isEqualTo(200);
        assertThat(JSON.readTree(echoed.body()).path("estimate").asString())
                .isEqualTo("DEPRECIATION");
        assertThat(value(echoed)).isEqualByComparingTo("24000");
        assertThat(manualEntries(car)).isEqualTo(1);
    }

    @Test
    void an_older_clients_echo_of_an_unchanged_typed_entry_leaves_the_estimate_on() {
        Household household = seedHousehold();
        UUID car = create(household.owner(), car());
        household
                .owner()
                .put(
                        vehiclePath(car),
                        estimateOn(version(household, car), boughtOffAnniversary(), "PURCHASE"));
        String current = asset(household.owner(), car).path("value").asString();
        ApiResponse entered =
                household
                        .owner()
                        .post(
                                "/api/assets/" + car + "/value-entries",
                                "{\"value\":\"%s\",\"date\":\"%s\"}".formatted(current, today()));
        assertThat(entered.status()).isEqualTo(201);
        assertThat(asset(household.owner(), car).path("estimate").asString())
                .isEqualTo("DEPRECIATION");

        ApiResponse echoed = echo(household, car);

        assertThat(echoed.status()).isEqualTo(200);
        assertThat(JSON.readTree(echoed.body()).path("estimate").asString())
                .isEqualTo("DEPRECIATION");
        assertThat(value(echoed)).isEqualByComparingTo(current);
        assertThat(estimatePoints(car)).isEqualTo(15);
    }

    @Test
    void an_explicit_null_turns_it_off_and_naming_it_turns_it_back_on() {
        Household household = seedHousehold();
        UUID car = create(household.owner(), car());
        household.owner().put(vehiclePath(car), estimateOn(version(household, car)));

        ApiResponse off =
                household
                        .owner()
                        .patch(
                                "/api/assets/" + car,
                                "{\"estimate\":null,\"version\":%d}"
                                        .formatted(version(household, car)));
        assertThat(JSON.readTree(off.body()).path("estimate").isNull()).isTrue();
        assertThat(estimatePoints(car)).isEqualTo(15);

        jdbc.update(
                "DELETE FROM asset_values WHERE asset_id = ? AND source = 'ESTIMATE'"
                        + " AND value_as_of > ?",
                car,
                bought().plusMonths(5));
        ApiResponse on =
                household
                        .owner()
                        .patch(
                                "/api/assets/" + car,
                                "{\"estimate\":\"DEPRECIATION\",\"version\":%d}"
                                        .formatted(version(household, car)));

        assertThat(JSON.readTree(on.body()).path("estimate").asString()).isEqualTo("DEPRECIATION");
        assertThat(value(on)).isEqualByComparingTo("26520.00");
        assertThat(estimatePoints(car)).isEqualTo(15);
    }

    // ------------------------------------------------------------------------------- the job

    @Test
    void the_job_writes_a_missing_point_and_a_second_run_changes_nothing() {
        Household household = seedHousehold();
        UUID car = create(household.owner(), car());
        UUID home = create(household.owner(), home());
        household.owner().put(vehiclePath(car), estimateOn(version(household, car)));
        jdbc.update(
                "DELETE FROM asset_values WHERE asset_id = ? AND value_as_of = ?",
                car,
                bought().plusMonths(14));

        assertThat(estimates.refreshAll()).isEqualTo(1);
        assertThat(estimatePoints(car)).isEqualTo(15);
        assertThat(estimates.refreshAll()).isZero();
        assertThat(estimatePoints(home)).isZero();
    }

    @Test
    void a_car_whose_next_point_would_pass_the_cap_stops_being_estimated_and_the_job_succeeds() {
        Household household = seedHousehold();
        UUID car = create(household.owner(), car());
        household.owner().put(vehiclePath(car), estimateOn(version(household, car)));
        UUID householdId =
                jdbc.queryForObject(
                        "SELECT household_id FROM assets WHERE id = ?", UUID.class, car);
        // The newest point goes missing, and the household's own values fill the rest of the cap.
        jdbc.update(
                "DELETE FROM asset_values WHERE asset_id = ? AND value_as_of = ?",
                car,
                bought().plusMonths(14));
        long held =
                jdbc.queryForObject(
                        "SELECT count(*) FROM asset_values WHERE asset_id = ?", Long.class, car);
        jdbc.update(
                "INSERT INTO asset_values (id, household_id, asset_id, value, value_as_of)"
                        + " SELECT gen_random_uuid(), ?, ?, 1000, DATE '1950-01-01' + n"
                        + " FROM generate_series(1, ?) AS n",
                householdId,
                car,
                (int) (1000 - held));

        assertThat(estimates.refreshAll()).isEqualTo(1);

        assertThat(asset(household.owner(), car).path("estimate").isNull()).isTrue();
        assertThat(estimatePoints(car)).isEqualTo(14);
        assertThat(jobs.statuses())
                .filteredOn(status -> status.key().equals(VehicleEstimates.JOB_KEY))
                .singleElement()
                .extracting(JobStatus::lastResult)
                .isEqualTo(JobResult.SUCCEEDED);
        assertThat(estimates.refreshAll()).isZero();
    }

    @Test
    void the_job_leaves_a_car_whose_estimate_is_off_alone() {
        Household household = seedHousehold();
        UUID car = create(household.owner(), car());
        household.owner().put(vehiclePath(car), estimateOn(version(household, car)));
        household
                .owner()
                .patch(
                        "/api/assets/" + car,
                        "{\"estimate\":null,\"version\":%d}".formatted(version(household, car)));
        jdbc.update("DELETE FROM asset_values WHERE asset_id = ? AND source = 'ESTIMATE'", car);

        assertThat(estimates.refreshAll()).isZero();
        assertThat(estimatePoints(car)).isZero();
    }

    // ---------------------------------------------------------------------------- the VIN lookup

    @Test
    void the_lookup_is_off_by_default_and_then_sends_nothing() {
        Household household = seedHousehold();

        ApiResponse status = household.viewer().get("/api/vin-lookup");
        ApiResponse refused = household.member().post("/api/vin-lookup", lookup(VIN));

        assertThat(status.status()).isEqualTo(200);
        assertThat(JSON.readTree(status.body()).path("enabled").asBoolean()).isFalse();
        assertThat(JSON.readTree(status.body()).path("source").asString()).isEqualTo("vpic.test");
        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.stringField("code")).isEqualTo("vin-lookup-off");
        assertThat(decoder.asked).isEmpty();
    }

    @Test
    void with_the_lookup_on_a_member_gets_the_year_make_model_and_trim_and_nothing_is_saved() {
        Household household = seedHousehold();
        UUID car = create(household.owner(), car());
        switchLookup(household.owner(), true);

        ApiResponse decoded =
                household.member().post("/api/vin-lookup", lookup(" 19xfc1f35me000000 "));

        assertThat(decoded.status()).isEqualTo(200);
        JsonNode body = JSON.readTree(decoded.body());
        assertThat(body.path("modelYear").asInt()).isEqualTo(2021);
        assertThat(body.path("make").asString()).isEqualTo("HONDA");
        assertThat(body.path("model").asString()).isEqualTo("Civic");
        assertThat(body.path("trim").asString()).isEqualTo("EX");
        assertThat(decoder.asked).containsExactly(VIN);
        assertThat(asset(household.owner(), car).path("vehicle").path("make").isNull()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"19XFC1F35ME00000", "19XFC1F35ME00000O", "19XFC1F35ME00000I", ""})
    void anything_but_a_vin_is_refused_before_anything_is_sent(String vin) {
        Household household = seedHousehold();
        switchLookup(household.owner(), true);

        ApiResponse refused = household.member().post("/api/vin-lookup", lookup(vin));

        assertThat(refused.status()).isEqualTo(400);
        assertThat(field(refused)).isEqualTo("vin");
        assertThat(decoder.asked).isEmpty();
    }

    @Test
    void a_vin_the_decoder_knows_nothing_of_and_a_decoder_that_fails_say_so() {
        Household household = seedHousehold();
        switchLookup(household.owner(), true);

        decoder.answer = new VinDecoder.Decoded(null, null, null, null);
        ApiResponse unknown = household.member().post("/api/vin-lookup", lookup(VIN));
        decoder.fail = true;
        ApiResponse failed = household.member().post("/api/vin-lookup", lookup(VIN));

        assertThat(unknown.status()).isEqualTo(422);
        assertThat(unknown.stringField("code")).isEqualTo("vin-not-decoded");
        assertThat(failed.status()).isEqualTo(502);
        assertThat(failed.stringField("code")).isEqualTo("vin-lookup-unavailable");
        assertThat(failed.body()).doesNotContain(VIN);
    }

    @Test
    void a_member_may_look_up_twenty_vins_an_hour() {
        Household household = seedHousehold();
        switchLookup(household.owner(), true);

        for (int i = 0; i < 20; i++) {
            assertThat(household.member().post("/api/vin-lookup", lookup(VIN)).status())
                    .isEqualTo(200);
        }
        ApiResponse limited = household.member().post("/api/vin-lookup", lookup(VIN));

        assertThat(limited.status()).isEqualTo(429);
        assertThat(limited.header("Retry-After")).isPresent();
        assertThat(decoder.asked).hasSize(20);
        // Another member has a limit of their own.
        assertThat(household.owner().post("/api/vin-lookup", lookup(VIN)).status()).isEqualTo(200);
    }

    @Test
    void only_the_administrator_switches_the_lookup_and_the_console_names_the_host() {
        Household household = seedHousehold();
        long version = household.owner().get("/api/admin/settings").numberField("version");

        ApiResponse byMember =
                household
                        .member()
                        .patch(
                                "/api/admin/settings",
                                "{\"vinLookupEnabled\":true,\"version\":" + version + "}");
        ApiResponse byAdministrator =
                household
                        .owner()
                        .patch(
                                "/api/admin/settings",
                                "{\"vinLookupEnabled\":true,\"version\":" + version + "}");

        assertThat(byMember.status()).isEqualTo(403);
        assertThat(byAdministrator.status()).isEqualTo(200);
        JsonNode settings = JSON.readTree(byAdministrator.body());
        assertThat(settings.path("vinLookupEnabled").asBoolean()).isTrue();
        assertThat(settings.path("vinLookupSource").asString()).isEqualTo("vpic.test");
    }

    @Test
    void switching_the_lookup_writes_the_audit_line_naming_the_field_and_who() {
        Household household = seedHousehold();
        long version = household.owner().get("/api/admin/settings").numberField("version");
        ListAppender<ILoggingEvent> audit = new ListAppender<>();
        Logger adminLog = (Logger) LoggerFactory.getLogger(AdminService.class);
        audit.list = new java.util.concurrent.CopyOnWriteArrayList<>();
        audit.start();
        adminLog.addAppender(audit);
        try {
            ApiResponse switched =
                    household
                            .owner()
                            .patch(
                                    "/api/admin/settings",
                                    "{\"vinLookupEnabled\":true,\"version\":" + version + "}");
            assertThat(switched.status()).isEqualTo(200);
        } finally {
            adminLog.detachAppender(audit);
        }

        assertThat(audit.list.stream().map(ILoggingEvent::getFormattedMessage))
                .singleElement()
                .asString()
                .startsWith("instance settings changed")
                .contains("byUserId=" + userIdOf(OWNER_EMAIL))
                .endsWith("fields=vinLookupEnabled");
    }

    // ------------------------------------------------------------------------------- helpers

    private static String vehiclePath(UUID asset) {
        return "/api/assets/" + asset + "/vehicle";
    }

    private static String lookup(String vin) {
        return "{\"vin\":\"" + vin + "\"}";
    }

    private static String details(long version) {
        return "{\"modelYear\":2021,\"make\":\"Honda\",\"model\":\"Civic\",\"version\":%d}"
                .formatted(version);
    }

    private static String estimateOn(long version) {
        return """
               {"modelYear":2021,"make":"Honda","model":"Civic","purchasePrice":"32000.00",
                "purchaseDate":"%s","boughtNew":false,"estimate":"DEPRECIATION","version":%d}
               """
                .formatted(bought(), version);
    }

    private static String estimateOn(long version, LocalDate bought, String startFrom) {
        return """
               {"purchasePrice":"32000.00","purchaseDate":"%s","boughtNew":false,
                "startFrom":"%s","estimate":"DEPRECIATION","version":%d}
               """
                .formatted(bought, startFrom, version);
    }

    private static String carTypedOn(LocalDate day) {
        return """
               {"name":"Civic","kind":"VEHICLE","valuation":"MANUAL","value":"24000.00",
                "valueAsOf":"%s"}
               """
                .formatted(day);
    }

    /** What a 0.6 phone sends with a rename: the value and day it read, unchanged. */
    private static ApiResponse echo(Household household, UUID car) {
        JsonNode now = asset(household.owner(), car);
        return household
                .owner()
                .patch(
                        "/api/assets/" + car,
                        "{\"name\":\"Our Civic\",\"valuation\":\"MANUAL\",\"value\":\"%s\",\"valueAsOf\":\"%s\",\"version\":%d}"
                                .formatted(
                                        now.path("value").asString(),
                                        now.path("valueAsOf").asString(),
                                        now.path("version").asLong()));
    }

    private static void sell(Household household, UUID asset) {
        ApiResponse sold =
                household
                        .owner()
                        .post(
                                "/api/assets/" + asset + "/sale",
                                "{\"date\":\"%s\",\"amount\":\"20000.00\"}".formatted(today()));
        assertThat(sold.status()).as(sold.body()).isEqualTo(200);
    }

    private void switchLookup(ApiClient administrator, boolean on) {
        long version = administrator.get("/api/admin/settings").numberField("version");
        ApiResponse switched =
                administrator.patch(
                        "/api/admin/settings",
                        "{\"vinLookupEnabled\":%s,\"version\":%d}".formatted(on, version));
        assertThat(switched.status()).isEqualTo(200);
    }

    private UUID create(ApiClient client, String body) {
        ApiResponse response = client.post("/api/assets", body);
        if (response.status() != 201) {
            throw new AssertionError("could not create an asset: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private static JsonNode asset(ApiClient client, UUID asset) {
        return JSON.readTree(client.get("/api/assets/" + asset).body());
    }

    private static long version(Household household, UUID asset) {
        return household.owner().get("/api/assets/" + asset).numberField("version");
    }

    private static BigDecimal value(ApiResponse response) {
        return new BigDecimal(JSON.readTree(response.body()).path("value").asString());
    }

    private static String field(ApiResponse response) {
        return JSON.readTree(response.body()).path("params").path("field").asString();
    }

    private long estimatePoints(UUID asset) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM asset_values WHERE asset_id = ? AND source = 'ESTIMATE'",
                Long.class,
                asset);
    }

    private long manualEntries(UUID asset) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM asset_values WHERE asset_id = ? AND source = 'MANUAL'",
                Long.class,
                asset);
    }

    private List<UUID> estimateIds(UUID asset) {
        return jdbc.queryForList(
                "SELECT id FROM asset_values WHERE asset_id = ? AND source = 'ESTIMATE'",
                UUID.class,
                asset);
    }

    /** Another household's car with its one value, by plain SQL: the API is under test. */
    private UUID seedTheirCar() {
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
                                            + " valuation) VALUES (?, ?, 'Theirs', 'VEHICLE',"
                                            + " 'GBP', 'MANUAL')",
                                    asset,
                                    household);
                            jdbc.update(
                                    "INSERT INTO asset_values (id, household_id, asset_id, value,"
                                            + " value_as_of) VALUES (?, ?, ?, 9000, ?)",
                                    UUID.randomUUID(),
                                    household,
                                    asset,
                                    today());
                        });
        return asset;
    }
}
