package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A non-metal asset's dated value entries and value history over real HTTP
 * (docs/features/assets.md, "Value history (#102)"): the mandatory set for every route, the rules
 * (latest wins, never the last one, the cap, metals refused) and the older edit path, which must
 * keep adding an entry so a phone a release behind behaves as before.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class AssetValueEntryIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    private static final String HOME =
            """
            {"name":"Home","kind":"PROPERTY","valuation":"MANUAL","value":"410000.00",
             "valueAsOf":"%s"}
            """
                    .formatted(TODAY.minusDays(100));

    private static final String GOLD =
            """
            {"name":"Coins","kind":"PRECIOUS_METAL","valuation":"MANUAL","metal":"GOLD",
             "quantity":"10","unit":"TROY_OUNCE","purity":"0.9999","value":"1000",
             "valueAsOf":"%s","currency":"USD"}
            """
                    .formatted(TODAY);

    private static final String THEIR_HOUSEHOLD = "Hopper";

    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = ?", THEIR_HOUSEHOLD);
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    record Endpoint(String method, String path, String body) {

        ApiResponse callWith(ApiClient client, UUID assetId, UUID entryId) {
            return client.send(
                    method,
                    path.replace("{id}", assetId.toString()).replace("{entry}", entryId.toString()),
                    body);
        }

        @Override
        public String toString() {
            return method + " " + path;
        }
    }

    static List<Endpoint> everyRoute() {
        return List.of(
                new Endpoint("GET", "/api/assets/{id}/value-entries", null),
                new Endpoint("POST", "/api/assets/{id}/value-entries", entry("1", TODAY)),
                new Endpoint("DELETE", "/api/assets/{id}/value-entries/{entry}", null),
                new Endpoint("GET", "/api/assets/{id}/value-history", null),
                new Endpoint("GET", "/api/assets/values/history?kind=PROPERTY", null));
    }

    static List<Endpoint> everyWrite() {
        return everyRoute().stream().filter(endpoint -> !"GET".equals(endpoint.method())).toList();
    }

    enum Transport {
        COOKIE,
        BEARER
    }

    static java.util.stream.Stream<Arguments> writesOnBoth() {
        return everyWrite().stream()
                .flatMap(
                        endpoint ->
                                java.util.Arrays.stream(Transport.values())
                                        .map(transport -> Arguments.of(endpoint, transport)));
    }

    private ApiClient caller(Household household, Transport transport, boolean viewer) {
        if (transport == Transport.COOKIE) {
            return viewer ? household.viewer() : household.owner();
        }
        return viewer
                ? mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone")
                : mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
    }

    // ------------------------------------------------------------------------ the mandatory set

    @ParameterizedTest(name = "{0}")
    @MethodSource("everyRoute")
    void an_unauthenticated_request_is_refused(Endpoint endpoint) {
        seedHousehold();

        assertThat(endpoint.callWith(browser(), UUID.randomUUID(), UUID.randomUUID()).status())
                .isEqualTo(401);
    }

    @ParameterizedTest(name = "{0} over {1}")
    @MethodSource("writesOnBoth")
    void a_viewer_may_write_nothing_whether_or_not_the_ids_exist(
            Endpoint endpoint, Transport transport) {
        Household household = seedHousehold();
        UUID home = create(household.owner(), HOME);
        UUID first = onlyEntry(household.owner(), home);
        ApiClient viewer = caller(household, transport, true);

        ApiResponse real = endpoint.callWith(viewer, home, first);
        ApiResponse unknown = endpoint.callWith(viewer, UUID.randomUUID(), UUID.randomUUID());

        assertThat(real.status()).isEqualTo(403);
        assertThat(real.stringField("code")).isEqualTo("read-only-role");
        assertThat(unknown.status()).isEqualTo(403);
        assertThat(entries(household.owner(), home).path("content")).hasSize(1);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("everyWrite")
    void a_write_without_a_csrf_token_is_refused_on_the_cookie_transport(Endpoint endpoint) {
        Household household = seedHousehold();
        UUID home = create(household.owner(), HOME);
        UUID first = onlyEntry(household.owner(), home);

        ApiResponse refused =
                endpoint.callWith(
                        signIn(OWNER_EMAIL, OWNER_SECRET).withoutCsrfToken(), home, first);

        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.stringField("code")).isEqualTo("csrf-token-required");
        assertThat(entries(household.owner(), home).path("content")).hasSize(1);
    }

    @ParameterizedTest(name = "over {0}")
    @EnumSource(Transport.class)
    void a_viewer_reads_every_route_that_reads(Transport transport) {
        Household household = seedHousehold();
        UUID home = create(household.owner(), HOME);
        ApiClient viewer = caller(household, transport, true);

        assertThat(viewer.get("/api/assets/" + home + "/value-entries").status()).isEqualTo(200);
        assertThat(viewer.get("/api/assets/" + home + "/value-history?range=1y").status())
                .isEqualTo(200);
        assertThat(viewer.get("/api/assets/values/history?kind=PROPERTY&range=all").status())
                .isEqualTo(200);
    }

    @Test
    void a_member_may_write_on_the_bearer_transport_too() {
        Household household = seedHousehold();
        UUID home = create(household.owner(), HOME);
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");

        assertThat(
                        phone.post(
                                        "/api/assets/" + home + "/value-entries",
                                        entry("400000", TODAY.minusDays(50)))
                                .status())
                .isEqualTo(201);
        assertThat(
                        household
                                .member()
                                .post(
                                        "/api/assets/" + home + "/value-entries",
                                        entry("401000", TODAY.minusDays(40)))
                                .status())
                .isEqualTo(201);
    }

    @Test
    void an_unknown_id_is_a_404_on_every_route_that_names_one() {
        Household household = seedHousehold();

        for (Endpoint endpoint : everyRoute()) {
            if (!endpoint.path().contains("{id}")) {
                continue;
            }
            assertThat(
                            endpoint.callWith(
                                            household.owner(), UUID.randomUUID(), UUID.randomUUID())
                                    .status())
                    .as("%s", endpoint)
                    .isEqualTo(404);
        }
    }

    // ------------------------------------------------------------------- another household's data

    @ParameterizedTest(name = "over {0}")
    @EnumSource(Transport.class)
    void another_households_asset_and_entries_are_indistinguishable_from_nothing(
            Transport transport) {
        Household household = seedHousehold();
        ApiClient owner = caller(household, transport, false);
        UUID mine = create(owner, HOME);
        UUID theirs = seedTheirHome();
        UUID theirEntry =
                jdbc.queryForObject(
                        "SELECT id FROM asset_values WHERE asset_id = ?", UUID.class, theirs);

        for (Endpoint endpoint : everyRoute()) {
            if (!endpoint.path().contains("{id}")) {
                continue;
            }
            ApiResponse response = endpoint.callWith(owner, theirs, theirEntry);
            assertThat(response.status()).as("%s", endpoint).isEqualTo(404);
            assertThat(response.stringField("code")).isEqualTo("not-found");
        }
        // Through my own asset's path with their entry id.
        assertThat(owner.delete("/api/assets/" + mine + "/value-entries/" + theirEntry).status())
                .isEqualTo(404);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM asset_values WHERE asset_id = ?",
                                Long.class,
                                theirs))
                .isEqualTo(1);
    }

    @Test
    void the_kind_history_never_includes_another_households_assets() {
        Household household = seedHousehold();
        create(household.owner(), HOME);
        seedTheirHome();

        JsonNode history =
                json(household.owner().get("/api/assets/values/history?kind=PROPERTY&range=all"));

        assertThat(history.path("series")).hasSize(1);
        assertThat(history.path("series").get(0).path("name").asString()).isEqualTo("Home");
    }

    // ------------------------------------------------------------------------------- the entries

    @Test
    void a_new_asset_has_one_entry_its_first_value() {
        Household household = seedHousehold();

        UUID home = create(household.owner(), HOME);

        JsonNode content = entries(household.owner(), home).path("content");
        assertThat(content).hasSize(1);
        assertThat(new BigDecimal(content.get(0).path("value").asString()))
                .isEqualByComparingTo("410000");
        assertThat(content.get(0).path("currency").asString()).isEqualTo("GBP");
        assertThat(content.get(0).path("date").asString())
                .isEqualTo(TODAY.minusDays(100).toString());
        assertThat(content.get(0).path("source").asString()).isEqualTo("MANUAL");
        assertThat(content.get(0).path("createdAt").asString()).isNotBlank();
    }

    @Test
    void adding_a_past_value_is_201_with_a_location_and_lists_newest_date_first() {
        Household household = seedHousehold();
        UUID home = create(household.owner(), HOME);

        ApiResponse added =
                household
                        .owner()
                        .post(
                                "/api/assets/" + home + "/value-entries",
                                entry("380000.50", TODAY.minusDays(200)));

        assertThat(added.status()).isEqualTo(201);
        assertThat(added.header("Location")).isPresent();
        assertThat(added.header("Location").orElseThrow())
                .contains("/api/assets/" + home + "/value-entries/");
        assertThat(added.stringField("source")).isEqualTo("MANUAL");
        assertThat(new BigDecimal(added.stringField("value"))).isEqualByComparingTo("380000.50");
        JsonNode content = entries(household.owner(), home).path("content");
        assertThat(content).hasSize(2);
        assertThat(content.get(0).path("date").asString())
                .isEqualTo(TODAY.minusDays(100).toString());
        assertThat(content.get(1).path("date").asString())
                .isEqualTo(TODAY.minusDays(200).toString());
    }

    @Test
    void a_past_value_does_not_change_the_current_value_but_a_later_one_does() {
        Household household = seedHousehold();
        UUID home = create(household.owner(), HOME);

        household
                .owner()
                .post(
                        "/api/assets/" + home + "/value-entries",
                        entry("1000", TODAY.minusDays(300)));
        assertThat(currentValue(household.owner(), home)).isEqualByComparingTo("410000");

        household.owner().post("/api/assets/" + home + "/value-entries", entry("420000", TODAY));
        assertThat(currentValue(household.owner(), home)).isEqualByComparingTo("420000");
    }

    @Test
    void a_second_value_for_the_same_day_replaces_the_first() {
        Household household = seedHousehold();
        UUID home = create(household.owner(), HOME);
        LocalDate day = TODAY.minusDays(100);

        ApiResponse again =
                household
                        .owner()
                        .post("/api/assets/" + home + "/value-entries", entry("415000", day));

        assertThat(again.status()).isEqualTo(201);
        JsonNode content = entries(household.owner(), home).path("content");
        assertThat(content).hasSize(1);
        assertThat(new BigDecimal(content.get(0).path("value").asString()))
                .isEqualByComparingTo("415000");
    }

    @Test
    void a_future_date_is_refused_naming_the_field() {
        Household household = seedHousehold();
        UUID home = create(household.owner(), HOME);

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/assets/" + home + "/value-entries",
                                entry("1", TODAY.plusDays(2)));

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.stringField("code")).isEqualTo("validation-failed");
        assertThat(refused.body()).contains("\"field\":\"date\"");
        assertThat(entries(household.owner(), home).path("content")).hasSize(1);
    }

    @Test
    void a_date_before_1900_a_negative_or_malformed_value_and_unknown_fields_are_refused() {
        Household household = seedHousehold();
        UUID home = create(household.owner(), HOME);
        String path = "/api/assets/" + home + "/value-entries";

        assertThat(household.owner().post(path, entry("1", LocalDate.of(1899, 12, 31))).status())
                .isEqualTo(400);
        assertThat(household.owner().post(path, entry("-5", TODAY)).status()).isEqualTo(400);
        assertThat(household.owner().post(path, entry("12.34567", TODAY)).status()).isEqualTo(400);
        assertThat(household.owner().post(path, entry("abc", TODAY)).status()).isEqualTo(400);
        assertThat(household.owner().post(path, "{\"date\":\"" + TODAY + "\"}").status())
                .isEqualTo(400);
        assertThat(household.owner().post(path, "{\"value\":\"1\"}").status()).isEqualTo(400);
        assertThat(
                        household
                                .owner()
                                .post(
                                        path,
                                        "{\"value\":\"1\",\"date\":\""
                                                + TODAY
                                                + "\",\"householdId\":\""
                                                + UUID.randomUUID()
                                                + "\"}")
                                .status())
                .isEqualTo(400);
        assertThat(entries(household.owner(), home).path("content")).hasSize(1);
    }

    @Test
    void an_amount_is_refused_beyond_the_currencys_minor_units() {
        Household household = seedHousehold();
        UUID home =
                create(
                        household.owner(),
                        """
                        {"name":"Flat","kind":"PROPERTY","valuation":"MANUAL","value":"5000000",
                         "valueAsOf":"%s","currency":"JPY"}
                        """
                                .formatted(TODAY.minusDays(10)));

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/assets/" + home + "/value-entries",
                                entry("5000000.5", TODAY.minusDays(5)));

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("\"field\":\"value\"");
    }

    // ------------------------------------------------------------------------------- deleting

    @Test
    void an_entry_can_be_deleted_while_another_remains_and_the_value_follows() {
        Household household = seedHousehold();
        UUID home = create(household.owner(), HOME);
        household.owner().post("/api/assets/" + home + "/value-entries", entry("430000", TODAY));
        JsonNode content = entries(household.owner(), home).path("content");
        UUID latest = UUID.fromString(content.get(0).path("id").asString());
        assertThat(currentValue(household.owner(), home)).isEqualByComparingTo("430000");

        ApiResponse deleted =
                household.owner().delete("/api/assets/" + home + "/value-entries/" + latest);

        assertThat(deleted.status()).isEqualTo(204);
        assertThat(entries(household.owner(), home).path("content")).hasSize(1);
        assertThat(currentValue(household.owner(), home)).isEqualByComparingTo("410000");
    }

    @ParameterizedTest(name = "over {0}")
    @EnumSource(Transport.class)
    void the_last_remaining_entry_is_never_deleted(Transport transport) {
        Household household = seedHousehold();
        ApiClient owner = caller(household, transport, false);
        UUID home = create(owner, HOME);
        UUID only = onlyEntry(owner, home);

        ApiResponse refused = owner.delete("/api/assets/" + home + "/value-entries/" + only);

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("asset-value-last");
        assertThat(entries(owner, home).path("content")).hasSize(1);
        assertThat(currentValue(owner, home)).isEqualByComparingTo("410000");
    }

    @Test
    void an_unknown_entry_of_my_own_asset_is_a_404() {
        Household household = seedHousehold();
        UUID home = create(household.owner(), HOME);

        assertThat(
                        household
                                .owner()
                                .delete(
                                        "/api/assets/"
                                                + home
                                                + "/value-entries/"
                                                + UUID.randomUUID())
                                .status())
                .isEqualTo(404);
    }

    // ------------------------------------------------------------------------------- the limits

    @Test
    void an_asset_is_capped_at_a_thousand_entries() {
        Household household = seedHousehold();
        UUID home = create(household.owner(), HOME);
        jdbc.update(
                "INSERT INTO asset_values (id, household_id, asset_id, value, value_as_of)"
                        + " SELECT gen_random_uuid(), household_id, asset_id, 1,"
                        + " DATE '2000-01-01' + g FROM asset_values, generate_series(1, 999) g"
                        + " WHERE asset_id = ?",
                home);

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/assets/" + home + "/value-entries",
                                entry("5", TODAY.minusDays(1)));

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("asset-limit-reached");
        // The day that already has an entry still replaces it: that adds none.
        assertThat(
                        household
                                .owner()
                                .post(
                                        "/api/assets/" + home + "/value-entries",
                                        entry("5", TODAY.minusDays(100)))
                                .status())
                .isEqualTo(201);
    }

    @Test
    void a_metal_holding_is_refused_on_every_route_with_its_own_code() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), GOLD);
        UUID first =
                UUID.fromString(
                        jdbc.queryForObject(
                                "SELECT id::text FROM asset_values WHERE asset_id = ?",
                                String.class,
                                gold));

        for (Endpoint endpoint : everyRoute()) {
            if (!endpoint.path().contains("{id}")) {
                continue;
            }
            ApiResponse response = endpoint.callWith(household.owner(), gold, first);
            assertThat(response.status()).as("%s", endpoint).isEqualTo(400);
            assertThat(response.stringField("code"))
                    .isEqualTo("asset-value-entries-not-for-metals");
        }
        ApiResponse kind = household.owner().get("/api/assets/values/history?kind=PRECIOUS_METAL");
        assertThat(kind.status()).isEqualTo(400);
        assertThat(kind.stringField("code")).isEqualTo("asset-value-entries-not-for-metals");
    }

    // ------------------------------------------------------------------------ the older edit path

    @Test
    void the_older_edit_path_adds_an_entry_and_the_asset_reads_as_before() {
        Household household = seedHousehold();
        UUID home = create(household.owner(), HOME);
        long version = household.owner().get("/api/assets/" + home).numberField("version");

        ApiResponse edited =
                household
                        .owner()
                        .patch(
                                "/api/assets/" + home,
                                "{\"value\":\"450000\",\"valueAsOf\":\""
                                        + TODAY
                                        + "\",\"version\":"
                                        + version
                                        + "}");

        assertThat(edited.status()).isEqualTo(200);
        assertThat(new BigDecimal(edited.stringField("value"))).isEqualByComparingTo("450000");
        assertThat(edited.stringField("valueAsOf")).isEqualTo(TODAY.toString());
        JsonNode content = entries(household.owner(), home).path("content");
        assertThat(content).hasSize(2);
        assertThat(new BigDecimal(content.get(0).path("value").asString()))
                .isEqualByComparingTo("450000");
        assertThat(content.get(0).path("date").asString()).isEqualTo(TODAY.toString());
        // The old history route lists the same two values.
        assertThat(json(household.owner().get("/api/assets/" + home + "/values")).path("content"))
                .hasSize(2);
    }

    @Test
    void editing_the_value_again_the_same_day_replaces_that_days_entry() {
        Household household = seedHousehold();
        UUID home = create(household.owner(), HOME);
        for (String value : List.of("450000", "460000")) {
            long version = household.owner().get("/api/assets/" + home).numberField("version");
            assertThat(
                            household
                                    .owner()
                                    .patch(
                                            "/api/assets/" + home,
                                            "{\"value\":\""
                                                    + value
                                                    + "\",\"valueAsOf\":\""
                                                    + TODAY
                                                    + "\",\"version\":"
                                                    + version
                                                    + "}")
                                    .status())
                    .isEqualTo(200);
        }

        JsonNode content = entries(household.owner(), home).path("content");
        assertThat(content).hasSize(2);
        assertThat(new BigDecimal(content.get(0).path("value").asString()))
                .isEqualByComparingTo("460000");
    }

    @Test
    void an_entry_moves_the_assets_version_so_an_older_client_sees_a_conflict() {
        Household household = seedHousehold();
        UUID home = create(household.owner(), HOME);
        long before = household.owner().get("/api/assets/" + home).numberField("version");

        household
                .owner()
                .post("/api/assets/" + home + "/value-entries", entry("1", TODAY.minusDays(7)));

        assertThat(household.owner().get("/api/assets/" + home).numberField("version"))
                .isGreaterThan(before);
    }

    // ------------------------------------------------------------------------------ the history

    @Test
    void an_assets_history_is_a_step_line_from_its_first_entry_to_today() {
        Household household = seedHousehold();
        UUID home = create(household.owner(), HOME);
        household
                .owner()
                .post(
                        "/api/assets/" + home + "/value-entries",
                        entry("420000", TODAY.minusDays(40)));

        JsonNode all =
                json(household.owner().get("/api/assets/" + home + "/value-history?range=all"));

        assertThat(all.path("assetId").asString()).isEqualTo(home.toString());
        assertThat(all.path("currency").asString()).isEqualTo("GBP");
        JsonNode points = all.path("points");
        assertThat(points).hasSize(3);
        assertThat(points.get(0).path("day").asString()).isEqualTo(TODAY.minusDays(100).toString());
        assertThat(new BigDecimal(points.get(0).path("value").asString()))
                .isEqualByComparingTo("410000");
        assertThat(points.get(1).path("day").asString()).isEqualTo(TODAY.minusDays(40).toString());
        assertThat(new BigDecimal(points.get(2).path("value").asString()))
                .isEqualByComparingTo("420000");
    }

    @Test
    void a_range_starts_with_the_value_in_effect_then_and_the_default_is_a_month() {
        Household household = seedHousehold();
        UUID home = create(household.owner(), HOME);
        household
                .owner()
                .post(
                        "/api/assets/" + home + "/value-entries",
                        entry("420000", TODAY.minusDays(5)));

        JsonNode month = json(household.owner().get("/api/assets/" + home + "/value-history"));
        JsonNode week =
                json(household.owner().get("/api/assets/" + home + "/value-history?range=1w"));

        // The entry from 100 days ago is in effect at the range's start, so the line has a point
        // there; then the change; then today.
        assertThat(month.path("points")).hasSize(3);
        assertThat(new BigDecimal(month.path("points").get(0).path("value").asString()))
                .isEqualByComparingTo("410000");
        assertThat(week.path("points")).hasSize(3);
    }

    @Test
    void an_unknown_range_or_kind_is_a_400_naming_the_field() {
        Household household = seedHousehold();
        UUID home = create(household.owner(), HOME);

        ApiResponse range =
                household.owner().get("/api/assets/" + home + "/value-history?range=2y");
        ApiResponse kind = household.owner().get("/api/assets/values/history?kind=BOAT");
        ApiResponse missing = household.owner().get("/api/assets/values/history");

        assertThat(range.status()).isEqualTo(400);
        assertThat(range.body()).contains("\"field\":\"range\"");
        assertThat(kind.status()).isEqualTo(400);
        assertThat(kind.body()).contains("\"field\":\"kind\"");
        assertThat(missing.status()).isEqualTo(400);
        assertThat(missing.body()).contains("\"field\":\"kind\"");
    }

    @Test
    void a_kinds_history_has_a_line_per_asset_and_a_total_in_the_base_currency() {
        Household household = seedHousehold();
        UUID home = create(household.owner(), HOME);
        create(
                household.owner(),
                """
                {"name":"Cabin","kind":"PROPERTY","valuation":"MANUAL","value":"90000",
                 "valueAsOf":"%s"}
                """
                        .formatted(TODAY.minusDays(20)));
        create(
                household.owner(),
                """
                {"name":"Chalet","kind":"PROPERTY","valuation":"MANUAL","value":"700000",
                 "valueAsOf":"%s","currency":"EUR"}
                """
                        .formatted(TODAY.minusDays(20)));
        create(
                household.owner(),
                """
                {"name":"Subaru","kind":"VEHICLE","valuation":"MANUAL","value":"17000",
                 "valueAsOf":"%s"}
                """
                        .formatted(TODAY.minusDays(20)));

        JsonNode history =
                json(household.owner().get("/api/assets/values/history?kind=PROPERTY&range=all"));

        assertThat(history.path("kind").asString()).isEqualTo("PROPERTY");
        assertThat(history.path("currency").asString()).isEqualTo("GBP");
        assertThat(history.path("series")).hasSize(3);
        // The euro chalet has its own line but is not added to the dollar total.
        JsonNode total = history.path("total");
        assertThat(total).hasSize(3);
        assertThat(total.get(0).path("day").asString()).isEqualTo(TODAY.minusDays(100).toString());
        assertThat(new BigDecimal(total.get(0).path("value").asString()))
                .isEqualByComparingTo("410000");
        assertThat(new BigDecimal(total.get(2).path("value").asString()))
                .isEqualByComparingTo("500000");
        assertThat(home).isNotNull();
    }

    // ------------------------------------------------------------------------------- helpers

    private static String entry(String value, LocalDate date) {
        return "{\"value\":\"%s\",\"date\":\"%s\"}".formatted(value, date);
    }

    private UUID create(ApiClient client, String body) {
        ApiResponse response = client.post("/api/assets", body);
        if (response.status() != 201) {
            throw new AssertionError("could not create an asset: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private JsonNode entries(ApiClient client, UUID asset) {
        return json(client.get("/api/assets/" + asset + "/value-entries?size=200"));
    }

    private UUID onlyEntry(ApiClient client, UUID asset) {
        return UUID.fromString(entries(client, asset).path("content").get(0).path("id").asString());
    }

    private BigDecimal currentValue(ApiClient client, UUID asset) {
        return new BigDecimal(json(client.get("/api/assets/" + asset)).path("value").asString());
    }

    private static JsonNode json(ApiResponse response) {
        return JSON.readTree(response.body());
    }

    /** Another household's home with its one entry, by plain SQL: the API is under test. */
    private UUID seedTheirHome() {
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
                                            + " valuation) VALUES (?, ?, 'Her home', 'PROPERTY',"
                                            + " 'GBP', 'MANUAL')",
                                    asset,
                                    household);
                            jdbc.update(
                                    "INSERT INTO asset_values (id, household_id, asset_id, value,"
                                            + " value_as_of) VALUES (?, ?, ?, 250000, CURRENT_DATE)",
                                    UUID.randomUUID(),
                                    household,
                                    asset);
                        });
        return asset;
    }
}
