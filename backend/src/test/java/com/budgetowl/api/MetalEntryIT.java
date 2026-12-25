package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * A metal holding's Bought and Sold entries over real HTTP (docs/features/assets.md, "Value
 * history"): the mandatory set for every route, the never-below-zero rule on every date, and the
 * quantity kept in step so an older client still works.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class MetalEntryIT extends ApiTestBase {

    private static final ObjectMapper JSON = JsonMapper.builder().build();

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    private static final String GOLD =
            """
            {"name":"Coins","kind":"PRECIOUS_METAL","valuation":"MANUAL","metal":"GOLD",
             "quantity":"10","unit":"TROY_OUNCE","purity":"0.9999","value":"1000",
             "valueAsOf":"%s","currency":"USD"}
            """
                    .formatted(TODAY);

    private static final String HOME =
            """
            {"name":"Home","kind":"PROPERTY","valuation":"MANUAL","value":"410000.00",
             "valueAsOf":"%s"}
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
                new Endpoint("GET", "/api/assets/{id}/metal-entries", null),
                new Endpoint(
                        "POST",
                        "/api/assets/{id}/metal-entries",
                        "{\"kind\":\"BOUGHT\",\"date\":\"" + TODAY + "\",\"quantity\":\"1\"}"),
                new Endpoint("DELETE", "/api/assets/{id}/metal-entries/{entry}", null),
                new Endpoint("GET", "/api/assets/metals/history", null));
    }

    static List<Endpoint> everyWrite() {
        return everyRoute().stream().filter(endpoint -> !"GET".equals(endpoint.method())).toList();
    }

    // ------------------------------------------------------------------------ the mandatory set

    @ParameterizedTest(name = "{0}")
    @MethodSource("everyRoute")
    void an_unauthenticated_request_is_refused(Endpoint endpoint) {
        seedHousehold();

        assertThat(endpoint.callWith(browser(), UUID.randomUUID(), UUID.randomUUID()).status())
                .isEqualTo(401);
    }

    enum Transport {
        COOKIE,
        BEARER
    }

    static java.util.stream.Stream<org.junit.jupiter.params.provider.Arguments> writesOnBoth() {
        return everyWrite().stream()
                .flatMap(
                        endpoint ->
                                java.util.Arrays.stream(Transport.values())
                                        .map(
                                                transport ->
                                                        org.junit.jupiter.params.provider.Arguments
                                                                .of(endpoint, transport)));
    }

    private ApiClient caller(Household household, Transport transport, boolean viewer) {
        if (transport == Transport.COOKIE) {
            return viewer ? household.viewer() : household.owner();
        }
        return viewer
                ? mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone")
                : mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
    }

    @ParameterizedTest(name = "{0} over {1}")
    @MethodSource("writesOnBoth")
    void a_viewer_may_write_nothing_whether_or_not_the_ids_exist(
            Endpoint endpoint, Transport transport) {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), GOLD);
        UUID entry = onlyEntry(household.owner(), gold);
        ApiClient viewer = caller(household, transport, true);

        ApiResponse real = endpoint.callWith(viewer, gold, entry);
        ApiResponse unknown = endpoint.callWith(viewer, UUID.randomUUID(), UUID.randomUUID());

        assertThat(real.status()).isEqualTo(403);
        assertThat(real.stringField("code")).isEqualTo("read-only-role");
        assertThat(unknown.status()).isEqualTo(403);
        assertThat(entries(household.owner(), gold).path("content")).hasSize(1);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("everyWrite")
    void a_write_without_a_csrf_token_is_refused_on_the_cookie_transport(Endpoint endpoint) {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), GOLD);
        UUID entry = onlyEntry(household.owner(), gold);

        ApiResponse refused =
                endpoint.callWith(
                        signIn(OWNER_EMAIL, OWNER_SECRET).withoutCsrfToken(), gold, entry);

        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.stringField("code")).isEqualTo("csrf-token-required");
        assertThat(entries(household.owner(), gold).path("content")).hasSize(1);
    }

    @Test
    void a_viewer_reads_the_entries_and_the_history() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), GOLD);

        assertThat(household.viewer().get("/api/assets/" + gold + "/metal-entries").status())
                .isEqualTo(200);
        assertThat(household.viewer().get("/api/assets/metals/history?range=1w").status())
                .isEqualTo(200);
    }

    @Test
    void the_bearer_transport_authorizes_identically() {
        Household household = seedHousehold();
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
        ApiClient viewersPhone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone");
        UUID gold = create(phone, GOLD);

        assertThat(phone.post("/api/assets/" + gold + "/metal-entries", bought("1")).status())
                .isEqualTo(201);
        assertThat(viewersPhone.get("/api/assets/" + gold + "/metal-entries").status())
                .isEqualTo(200);
        assertThat(viewersPhone.get("/api/assets/metals/history").status()).isEqualTo(200);
        assertThat(
                        viewersPhone
                                .post("/api/assets/" + gold + "/metal-entries", bought("1"))
                                .status())
                .isEqualTo(403);
        assertThat(
                        phone.post(
                                        "/api/assets/" + UUID.randomUUID() + "/metal-entries",
                                        bought("1"))
                                .status())
                .isEqualTo(404);
    }

    @Test
    void a_member_may_write() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), GOLD);

        assertThat(
                        household
                                .member()
                                .post("/api/assets/" + gold + "/metal-entries", bought("1"))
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

    @Test
    void an_asset_that_is_not_a_metal_holding_has_no_entries() {
        Household household = seedHousehold();
        UUID home = create(household.owner(), HOME);

        assertThat(household.owner().get("/api/assets/" + home + "/metal-entries").status())
                .isEqualTo(404);
        assertThat(
                        household
                                .owner()
                                .post("/api/assets/" + home + "/metal-entries", bought("1"))
                                .status())
                .isEqualTo(404);
    }

    // ------------------------------------------------------------------- another household's data

    @ParameterizedTest(name = "over {0}")
    @org.junit.jupiter.params.provider.EnumSource(Transport.class)
    void another_households_holding_and_entries_are_indistinguishable_from_nothing(
            Transport transport) {
        Household household = seedHousehold();
        ApiClient owner = caller(household, transport, false);
        UUID mine = create(owner, GOLD);
        UUID theirs = seedTheirGold();
        UUID theirEntry =
                jdbc.queryForObject(
                        "SELECT id FROM metal_entries WHERE asset_id = ?", UUID.class, theirs);

        for (Endpoint endpoint : everyRoute()) {
            if (!endpoint.path().contains("{id}")) {
                continue;
            }
            ApiResponse response = endpoint.callWith(owner, theirs, theirEntry);
            assertThat(response.status()).as("%s", endpoint).isEqualTo(404);
            assertThat(response.stringField("code")).isEqualTo("not-found");
        }
        // And through my own asset's path with their entry id.
        assertThat(
                        household
                                .owner()
                                .delete("/api/assets/" + mine + "/metal-entries/" + theirEntry)
                                .status())
                .isEqualTo(404);
        assertThat(owner.post("/api/assets/" + theirs + "/metal-entries", bought("1")).status())
                .isEqualTo(404);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM metal_entries WHERE asset_id = ?",
                                Long.class,
                                theirs))
                .isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT quantity FROM assets WHERE id = ?",
                                java.math.BigDecimal.class,
                                theirs))
                .isEqualByComparingTo("3");
    }

    // ------------------------------------------------------------------------------- the entries

    @Test
    void a_new_metal_holding_starts_with_one_bought_entry_of_its_quantity_dated_today() {
        Household household = seedHousehold();

        UUID gold = create(household.owner(), GOLD);

        JsonNode entries = entries(household.owner(), gold).path("content");
        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).path("kind").asString()).isEqualTo("BOUGHT");
        assertThat(entries.get(0).path("quantity").asString()).isEqualTo("10.000000");
        assertThat(entries.get(0).path("date").asString()).isEqualTo(TODAY.toString());
    }

    @Test
    void a_purchase_adds_to_the_quantity_and_moves_the_version() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), GOLD);
        long before = household.owner().get("/api/assets/" + gold).numberField("version");

        ApiResponse recorded =
                household
                        .owner()
                        .post(
                                "/api/assets/" + gold + "/metal-entries",
                                bought("2.5", TODAY.minusDays(30)));

        assertThat(recorded.status()).isEqualTo(201);
        assertThat(recorded.header("Location")).isPresent();
        assertThat(recorded.stringField("kind")).isEqualTo("BOUGHT");
        assertThat(recorded.stringField("quantity")).isEqualTo("2.500000");
        assertThat(recorded.stringField("holdingQuantity")).isEqualTo("12.500000");
        ApiResponse asset = household.owner().get("/api/assets/" + gold);
        assertThat(asset.stringField("quantity")).isEqualTo("12.500000");
        assertThat(asset.numberField("version")).isGreaterThan(before);
    }

    @Test
    void a_sale_subtracts_and_selling_everything_leaves_a_holding_of_zero() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), GOLD);

        ApiResponse partly =
                household.owner().post("/api/assets/" + gold + "/metal-entries", sold("4"));
        ApiResponse rest =
                household.owner().post("/api/assets/" + gold + "/metal-entries", sold("6"));

        assertThat(partly.stringField("holdingQuantity")).isEqualTo("6.000000");
        assertThat(rest.status()).isEqualTo(201);
        assertThat(household.owner().get("/api/assets/" + gold).stringField("quantity"))
                .isEqualTo("0.000000");
        // A holding of nothing can still be renamed, by a client that never heard of entries.
        long version = household.owner().get("/api/assets/" + gold).numberField("version");
        assertThat(
                        household
                                .owner()
                                .patch(
                                        "/api/assets/" + gold,
                                        "{\"name\":\"Sold coins\",\"version\":" + version + "}")
                                .status())
                .isEqualTo(200);
    }

    @Test
    void selling_more_than_was_held_is_refused_with_a_code_and_changes_nothing() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), GOLD);

        ApiResponse refused =
                household.owner().post("/api/assets/" + gold + "/metal-entries", sold("10.000001"));

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.stringField("code")).isEqualTo("metal-quantity-negative");
        assertThat(refused.stringField("date")).isEqualTo(TODAY.toString());
        assertThat(refused.stringField("short")).isEqualTo("0.000001");
        assertThat(refused.body()).contains("\"quantity\"");
        assertThat(entries(household.owner(), gold).path("content")).hasSize(1);
        assertThat(household.owner().get("/api/assets/" + gold).stringField("quantity"))
                .isEqualTo("10.000000");
    }

    @Test
    void a_backdated_sale_is_refused_when_it_would_go_negative_on_any_date_in_between() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), GOLD);
        redateOpening(gold, TODAY.minusDays(20));
        assertThat(
                        household
                                .owner()
                                .post(
                                        "/api/assets/" + gold + "/metal-entries",
                                        sold("8", TODAY.minusDays(10)))
                                .status())
                .isEqualTo(201);

        // Fine today (2 held) but not on day -10, when only 2 were left: selling 3 then breaks it.
        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/assets/" + gold + "/metal-entries",
                                sold("3", TODAY.minusDays(10)));

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.stringField("code")).isEqualTo("metal-quantity-negative");
        assertThat(refused.stringField("date")).isEqualTo(TODAY.minusDays(10).toString());
        assertThat(refused.stringField("short")).isEqualTo("1");
        // Before the holding was first bought there was nothing to sell.
        ApiResponse tooEarly =
                household
                        .owner()
                        .post(
                                "/api/assets/" + gold + "/metal-entries",
                                sold("1", TODAY.minusDays(25)));
        assertThat(tooEarly.status()).isEqualTo(400);
        assertThat(tooEarly.stringField("code")).isEqualTo("metal-quantity-negative");
    }

    @Test
    void a_purchase_and_a_sale_on_the_same_day_net_out_in_either_order() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), GOLD);
        redateOpening(gold, TODAY.minusDays(20));
        String day = TODAY.minusDays(30).toString();

        // Nothing was held on the 30th-ago, so the sale first would go below zero on its own...
        assertThat(
                        household
                                .owner()
                                .post(
                                        "/api/assets/" + gold + "/metal-entries",
                                        sold("2", TODAY.minusDays(30)))
                                .status())
                .isEqualTo(400);
        // ...but together with a purchase that day the day nets to zero or more, and is allowed.
        assertThat(
                        household
                                .owner()
                                .post(
                                        "/api/assets/" + gold + "/metal-entries",
                                        bought("2", TODAY.minusDays(30)))
                                .status())
                .isEqualTo(201);
        assertThat(
                        household
                                .owner()
                                .post(
                                        "/api/assets/" + gold + "/metal-entries",
                                        sold("2", TODAY.minusDays(30)))
                                .status())
                .as("the day %s nets to zero", day)
                .isEqualTo(201);
    }

    @Test
    void deleting_a_purchase_a_later_sale_depends_on_is_refused() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), GOLD);
        redateOpening(gold, TODAY.minusDays(20));
        UUID extra =
                UUID.fromString(
                        household
                                .owner()
                                .post(
                                        "/api/assets/" + gold + "/metal-entries",
                                        bought("5", TODAY.minusDays(15)))
                                .stringField("id"));
        household
                .owner()
                .post("/api/assets/" + gold + "/metal-entries", sold("12", TODAY.minusDays(5)));

        ApiResponse refused =
                household.owner().delete("/api/assets/" + gold + "/metal-entries/" + extra);

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.stringField("code")).isEqualTo("metal-quantity-negative");
        assertThat(entries(household.owner(), gold).path("content")).hasSize(3);
        assertThat(household.owner().get("/api/assets/" + gold).stringField("quantity"))
                .isEqualTo("3.000000");
    }

    @Test
    void deleting_an_entry_puts_the_quantity_back_in_step() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), GOLD);
        UUID extra =
                UUID.fromString(
                        household
                                .owner()
                                .post("/api/assets/" + gold + "/metal-entries", bought("5"))
                                .stringField("id"));

        ApiResponse deleted =
                household.owner().delete("/api/assets/" + gold + "/metal-entries/" + extra);

        assertThat(deleted.status()).isEqualTo(204);
        assertThat(household.owner().get("/api/assets/" + gold).stringField("quantity"))
                .isEqualTo("10.000000");
        assertThat(entries(household.owner(), gold).path("content")).hasSize(1);
        assertThat(
                        household
                                .owner()
                                .delete("/api/assets/" + gold + "/metal-entries/" + extra)
                                .status())
                .isEqualTo(404);
    }

    @Test
    void the_entries_are_listed_newest_first_and_paginated() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), GOLD);
        household
                .owner()
                .post("/api/assets/" + gold + "/metal-entries", bought("1", TODAY.minusDays(9)));
        household
                .owner()
                .post("/api/assets/" + gold + "/metal-entries", bought("2", TODAY.minusDays(3)));

        JsonNode page =
                json(household.owner().get("/api/assets/" + gold + "/metal-entries?size=2"));

        assertThat(page.path("totalElements").asInt()).isEqualTo(3);
        assertThat(page.path("content")).hasSize(2);
        assertThat(page.path("content").get(0).path("date").asString()).isEqualTo(TODAY.toString());
        assertThat(page.path("content").get(1).path("date").asString())
                .isEqualTo(TODAY.minusDays(3).toString());
    }

    @Test
    void deleting_the_asset_deletes_its_entries() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), GOLD);

        assertThat(household.owner().delete("/api/assets/" + gold).status()).isEqualTo(204);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM metal_entries", Long.class)).isZero();
    }

    @Test
    void a_holding_is_limited_to_a_thousand_entries() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), GOLD);
        jdbc.update(
                """
                INSERT INTO metal_entries (id, household_id, asset_id, kind, entry_date, quantity)
                SELECT gen_random_uuid(), household_id, id, 'BOUGHT', CURRENT_DATE, 0.000001
                  FROM assets, generate_series(1, 999) WHERE id = ?
                """,
                gold);

        ApiResponse refused =
                household.owner().post("/api/assets/" + gold + "/metal-entries", bought("1"));

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("asset-limit-reached");
    }

    // ------------------------------------------------------------------------------ validation

    static List<String> badBodies() {
        return List.of(
                "{\"date\":\"2026-01-01\",\"quantity\":\"1\"}",
                "{\"kind\":\"GIFTED\",\"date\":\"2026-01-01\",\"quantity\":\"1\"}",
                "{\"kind\":\"BOUGHT\",\"quantity\":\"1\"}",
                "{\"kind\":\"BOUGHT\",\"date\":\"not-a-date\",\"quantity\":\"1\"}",
                "{\"kind\":\"BOUGHT\",\"date\":\"2026-01-01\"}",
                "{\"kind\":\"BOUGHT\",\"date\":\"2026-01-01\",\"quantity\":\"\"}",
                "{\"kind\":\"BOUGHT\",\"date\":\"2026-01-01\",\"quantity\":\"lots\"}",
                "{\"kind\":\"BOUGHT\",\"date\":\"2026-01-01\",\"quantity\":\"-1\"}",
                "{\"kind\":\"BOUGHT\",\"date\":\"2026-01-01\",\"quantity\":\"1.0000001\"}",
                "{\"kind\":\"BOUGHT\",\"date\":\"2026-01-01\",\"quantity\":\"1e3\"}",
                "{\"kind\":\"BOUGHT\",\"date\":\"2026-01-01\",\"quantity\":1}",
                "{\"kind\":\"BOUGHT\",\"date\":\"2026-01-01\",\"quantity\":\"1000000000\"}",
                "{\"kind\":\"BOUGHT\",\"date\":\"2026-01-01\",\"quantity\":\"1\",\"price\":\"5\"}",
                "{\"kind\":\"BOUGHT\",\"date\":\"2026-01-01\",\"quantity\":\"1\","
                        + "\"householdId\":\"00000000-0000-0000-0000-000000000001\"}");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("badBodies")
    void a_malformed_entry_is_a_400_and_records_nothing(String body) {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), GOLD);

        ApiResponse refused =
                household.owner().post("/api/assets/" + gold + "/metal-entries", body);

        assertThat(refused.status()).isEqualTo(400);
        assertThat(entries(household.owner(), gold).path("content")).hasSize(1);
    }

    @Test
    void a_zero_quantity_is_refused_naming_the_field() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), GOLD);

        ApiResponse refused =
                household.owner().post("/api/assets/" + gold + "/metal-entries", bought("0"));

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.stringField("code")).isEqualTo("validation-failed");
        assertThat(refused.body()).contains("quantity");
    }

    @Test
    void a_date_in_the_future_or_before_1900_is_refused() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), GOLD);

        assertThat(
                        household
                                .owner()
                                .post(
                                        "/api/assets/" + gold + "/metal-entries",
                                        bought("1", TODAY.plusDays(5)))
                                .status())
                .isEqualTo(400);
        assertThat(
                        household
                                .owner()
                                .post(
                                        "/api/assets/" + gold + "/metal-entries",
                                        bought("1", LocalDate.of(1899, 12, 31)))
                                .status())
                .isEqualTo(400);
    }

    // ----------------------------------------------- the older edit path stays consistent (#80)

    @Test
    void raising_the_quantity_on_the_older_edit_path_records_a_purchase_of_the_difference_today() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), GOLD);
        redateOpening(gold, TODAY.minusDays(40));

        ApiResponse edited = patchQuantity(household.owner(), gold, "12.5");

        assertThat(edited.status()).isEqualTo(200);
        assertThat(edited.stringField("quantity")).isEqualTo("12.500000");
        JsonNode entries = entries(household.owner(), gold).path("content");
        assertThat(entries).hasSize(2);
        assertThat(entries.get(0).path("kind").asString()).isEqualTo("BOUGHT");
        assertThat(entries.get(0).path("quantity").asString()).isEqualTo("2.500000");
        assertThat(entries.get(0).path("date").asString()).isEqualTo(TODAY.toString());
    }

    @Test
    void lowering_it_records_a_sale_of_the_difference_today() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), GOLD);
        redateOpening(gold, TODAY.minusDays(40));

        patchQuantity(household.owner(), gold, "4");

        JsonNode entries = entries(household.owner(), gold).path("content");
        assertThat(entries.get(0).path("kind").asString()).isEqualTo("SOLD");
        assertThat(entries.get(0).path("quantity").asString()).isEqualTo("6.000000");
        assertThat(household.owner().get("/api/assets/" + gold).stringField("quantity"))
                .startsWith("4");
    }

    @Test
    void an_edit_that_leaves_the_quantity_alone_records_nothing() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), GOLD);
        long version = household.owner().get("/api/assets/" + gold).numberField("version");

        household
                .owner()
                .patch(
                        "/api/assets/" + gold,
                        "{\"name\":\"Renamed\",\"quantity\":\"10\",\"purity\":\"0.999\",\"version\":"
                                + version
                                + "}");

        assertThat(entries(household.owner(), gold).path("content")).hasSize(1);
    }

    @Test
    void an_edit_that_would_take_the_holding_below_zero_on_a_later_date_is_refused_whole() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), GOLD);
        redateOpening(gold, TODAY.minusDays(40));
        // 5 more bought tomorrow (a household east of the server): 15 held in all.
        household
                .owner()
                .post("/api/assets/" + gold + "/metal-entries", bought("5", TODAY.plusDays(1)));

        // Selling 14 today leaves 10 - 14 < 0 today, even though the total stays above zero.
        ApiResponse refused = patchQuantity(household.owner(), gold, "1");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.stringField("code")).isEqualTo("metal-quantity-negative");
        assertThat(entries(household.owner(), gold).path("content")).hasSize(2);
        assertThat(household.owner().get("/api/assets/" + gold).stringField("quantity"))
                .isEqualTo("15.000000");
    }

    @Test
    void typing_zero_on_the_older_edit_path_is_still_refused() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), GOLD);

        assertThat(patchQuantity(household.owner(), gold, "0").status()).isEqualTo(400);
    }

    // ---------------------------------------------------------------------------------- helpers

    private ApiResponse patchQuantity(ApiClient client, UUID asset, String quantity) {
        long version = client.get("/api/assets/" + asset).numberField("version");
        return client.patch(
                "/api/assets/" + asset,
                "{\"quantity\":\"" + quantity + "\",\"version\":" + version + "}");
    }

    private static String bought(String quantity) {
        return bought(quantity, TODAY);
    }

    private static String bought(String quantity, LocalDate date) {
        return "{\"kind\":\"BOUGHT\",\"date\":\"%s\",\"quantity\":\"%s\"}"
                .formatted(date, quantity);
    }

    private static String sold(String quantity) {
        return sold(quantity, TODAY);
    }

    private static String sold(String quantity, LocalDate date) {
        return "{\"kind\":\"SOLD\",\"date\":\"%s\",\"quantity\":\"%s\"}".formatted(date, quantity);
    }

    /**
     * Moves the holding's opening entry back: the API dates it today, an upgrade dates it earlier.
     */
    private void redateOpening(UUID asset, LocalDate date) {
        jdbc.update("UPDATE metal_entries SET entry_date = ? WHERE asset_id = ?", date, asset);
    }

    private UUID create(ApiClient client, String body) {
        ApiResponse response = client.post("/api/assets", body);
        if (response.status() != 201) {
            throw new AssertionError("could not create an asset: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private JsonNode entries(ApiClient client, UUID asset) {
        return json(client.get("/api/assets/" + asset + "/metal-entries?size=200"));
    }

    private UUID onlyEntry(ApiClient client, UUID asset) {
        return UUID.fromString(entries(client, asset).path("content").get(0).path("id").asString());
    }

    private static JsonNode json(ApiResponse response) {
        return JSON.readTree(response.body());
    }

    /** Another household's 3 oz of gold with its one entry, by plain SQL: the API is under test. */
    private UUID seedTheirGold() {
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
                                            + " 'MANUAL', 'GOLD', 3, 'TROY_OUNCE', 0.9999)",
                                    asset,
                                    household);
                            jdbc.update(
                                    "INSERT INTO metal_entries (id, household_id, asset_id, kind,"
                                            + " entry_date, quantity)"
                                            + " VALUES (?, ?, ?, 'BOUGHT', CURRENT_DATE, 3)",
                                    UUID.randomUUID(),
                                    household,
                                    asset);
                        });
        return asset;
    }
}
