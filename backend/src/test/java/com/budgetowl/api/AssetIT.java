package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Assets, equity and net worth over real HTTP (docs/features/assets.md): the mandatory set for
 * every route, and the counting rules that make net worth true.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class AssetIT extends ApiTestBase {

    private static final ObjectMapper JSON = JsonMapper.builder().build();

    private static final String TODAY = LocalDate.now(ZoneOffset.UTC).toString();

    private static final String HOME =
            """
            {"name":"Home","kind":"PROPERTY","valuation":"MANUAL","value":"410000.00",
             "valueAsOf":"%s"}
            """
                    .formatted(TODAY);

    record Endpoint(String method, String path, String body) {

        ApiResponse callWith(ApiClient client, UUID assetId) {
            return client.send(method, path.replace("{id}", assetId.toString()), body);
        }

        @Override
        public String toString() {
            return method + " " + path;
        }
    }

    /** The routes of the feature doc's API table. */
    static List<Endpoint> everyRoute() {
        return List.of(
                new Endpoint("GET", "/api/assets", null),
                new Endpoint("POST", "/api/assets", HOME),
                new Endpoint("GET", "/api/assets/{id}", null),
                new Endpoint("PATCH", "/api/assets/{id}", "{\"name\":\"Renamed\",\"version\":0}"),
                new Endpoint("DELETE", "/api/assets/{id}", null),
                new Endpoint("GET", "/api/assets/{id}/values", null),
                new Endpoint("GET", "/api/net-worth", null),
                new Endpoint("GET", "/api/metal-prices", null));
    }

    static List<Endpoint> everyWrite() {
        return everyRoute().stream().filter(endpoint -> !"GET".equals(endpoint.method())).toList();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("everyRoute")
    void an_unauthenticated_request_is_refused(Endpoint endpoint) {
        seedHousehold();

        ApiResponse refused = endpoint.callWith(browser(), UUID.randomUUID());

        assertThat(refused.status()).isEqualTo(401);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("everyWrite")
    void a_viewer_may_write_nothing(Endpoint endpoint) {
        Household household = seedHousehold();
        UUID home = create(household.owner(), HOME);

        ApiResponse refused = endpoint.callWith(household.viewer(), home);

        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.stringField("code")).isEqualTo("read-only-role");
        assertThat(household.owner().get("/api/assets/" + home).stringField("name"))
                .isEqualTo("Home");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("everyWrite")
    void a_viewer_gets_403_for_an_id_that_does_not_exist_too(Endpoint endpoint) {
        Household household = seedHousehold();

        ApiResponse refused = endpoint.callWith(household.viewer(), UUID.randomUUID());

        assertThat(refused.status()).isEqualTo(403);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("everyWrite")
    void a_write_without_a_csrf_token_is_refused_on_the_cookie_transport(Endpoint endpoint) {
        Household household = seedHousehold();
        UUID home = create(household.owner(), HOME);

        ApiResponse refused =
                endpoint.callWith(signIn(OWNER_EMAIL, OWNER_SECRET).withoutCsrfToken(), home);

        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.stringField("code")).isEqualTo("csrf-token-required");
    }

    @Test
    void an_id_that_belongs_to_nothing_is_a_404_on_every_route_that_names_one() {
        Household household = seedHousehold();

        for (Endpoint endpoint : everyRoute()) {
            if (!endpoint.path().contains("{id}")) {
                continue;
            }
            assertThat(endpoint.callWith(household.owner(), UUID.randomUUID()).status())
                    .as("%s", endpoint)
                    .isEqualTo(404);
        }
    }

    @Test
    void the_bearer_transport_authorizes_identically() {
        Household household = seedHousehold();
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
        ApiClient viewersPhone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone");

        UUID home = create(phone, HOME);

        assertThat(viewersPhone.get("/api/assets/" + home).status()).isEqualTo(200);
        assertThat(viewersPhone.get("/api/net-worth").status()).isEqualTo(200);
        assertThat(viewersPhone.post("/api/assets", HOME).status()).isEqualTo(403);
        assertThat(phone.get("/api/assets/" + UUID.randomUUID()).status()).isEqualTo(404);
    }

    @Test
    void a_malformed_value_is_refused_naming_the_field() {
        Household household = seedHousehold();

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/assets",
                                """
                                {"name":"Home","kind":"PROPERTY","valuation":"MANUAL",
                                 "value":"lots","valueAsOf":"%s"}
                                """
                                        .formatted(TODAY));

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("\"value\"");
    }

    @Test
    void a_manual_asset_needs_a_value_and_its_date() {
        Household household = seedHousehold();

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/assets",
                                "{\"name\":\"Home\",\"kind\":\"PROPERTY\",\"valuation\":\"MANUAL\","
                                        + "\"value\":\"410000\"}");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("valueAsOf");
    }

    @Test
    void a_value_dated_in_the_future_is_refused() {
        Household household = seedHousehold();

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/assets",
                                """
                                {"name":"Home","kind":"PROPERTY","valuation":"MANUAL",
                                 "value":"1","valueAsOf":"%s"}
                                """
                                        .formatted(LocalDate.now(ZoneOffset.UTC).plusDays(5)));

        assertThat(refused.status()).isEqualTo(400);
    }

    @Test
    void a_metal_holding_without_its_purity_is_refused() {
        Household household = seedHousehold();

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/assets",
                                """
                                {"name":"Coins","kind":"PRECIOUS_METAL","valuation":"MANUAL",
                                 "value":"2300","valueAsOf":"%s","metal":"GOLD","quantity":"1",
                                 "unit":"TROY_OUNCE"}
                                """
                                        .formatted(TODAY));

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("purity");
    }

    @Test
    void a_home_has_no_metal_facts() {
        Household household = seedHousehold();

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/assets",
                                """
                                {"name":"Home","kind":"PROPERTY","valuation":"MANUAL",
                                 "value":"1","valueAsOf":"%s","metal":"GOLD"}
                                """
                                        .formatted(TODAY));

        assertThat(refused.status()).isEqualTo(400);
    }

    @Test
    void a_live_price_is_refused_while_live_prices_are_switched_off() {
        Household household = seedHousehold();

        ApiResponse refused = household.owner().post("/api/assets", liveGold("2"));

        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.stringField("code")).isEqualTo("metal-prices-off");
    }

    @Test
    void a_live_holding_is_worth_its_troy_ounces_at_purity_at_the_stored_spot_price()
            throws Exception {
        Household household = seedHousehold();
        switchLivePricesOn();
        storePrice("GOLD", LocalDate.now(ZoneOffset.UTC), "2341.10");

        UUID coins =
                create(
                        household.owner(),
                        """
                        {"name":"Sovereigns","kind":"PRECIOUS_METAL","valuation":"LIVE_PRICE",
                         "metal":"GOLD","quantity":"311.034768","unit":"GRAM","purity":"0.9167"}
                        """);

        JsonNode read = json(household.owner().get("/api/assets/" + coins));
        // 311.034768 g is exactly 10 troy oz: 10 × 0.9167 × 2341.10 = 21460.86370, half-even to
        // cents.
        assertThat(read.get("value").asString()).isEqualTo("21460.8600");
        assertThat(read.get("currency").asString()).isEqualTo("USD");
        assertThat(read.get("price").get("price").asString()).isEqualTo("2341.1000");
        assertThat(read.get("valueAsOf").isNull()).isTrue();
    }

    @Test
    void a_live_holding_with_no_stored_price_has_no_value_rather_than_zero() throws Exception {
        Household household = seedHousehold();
        switchLivePricesOn();

        UUID coins = create(household.owner(), liveGold("1"));

        JsonNode read = json(household.owner().get("/api/assets/" + coins));
        assertThat(read.get("value").isNull()).isTrue();
        JsonNode worth = json(household.owner().get("/api/net-worth"));
        assertThat(worth.get("assets").asString()).isEqualTo("0.0000");
    }

    @Test
    void switching_live_prices_off_keeps_the_last_stored_price() throws Exception {
        Household household = seedHousehold();
        switchLivePricesOn();
        storePrice("SILVER", LocalDate.now(ZoneOffset.UTC).minusDays(3), "30.00");
        UUID bars =
                create(
                        household.owner(),
                        """
                        {"name":"Bars","kind":"PRECIOUS_METAL","valuation":"LIVE_PRICE",
                         "metal":"SILVER","quantity":"10","unit":"TROY_OUNCE","purity":"0.999"}
                        """);
        jdbc.update("UPDATE instance_settings SET metal_prices_enabled = false");

        JsonNode read = json(household.owner().get("/api/assets/" + bars));

        assertThat(read.get("value").asString()).isEqualTo("299.7000");
    }

    @Test
    void equity_is_the_value_less_the_secured_debts_balance() throws Exception {
        Household household = seedHousehold();
        UUID mortgage = mortgage(household.owner(), "268000.00");

        UUID home =
                create(
                        household.owner(),
                        HOME.replace(
                                "}", ",\"currency\":\"GBP\",\"debtId\":\"" + mortgage + "\"}"));

        JsonNode read = json(household.owner().get("/api/assets/" + home));
        assertThat(read.get("equity").asString()).isEqualTo("142000.0000");
        assertThat(read.get("debtBalance").asString()).isEqualTo("268000.0000");
        assertThat(read.get("debtName").asString()).isEqualTo("Mortgage");
        JsonNode secured = json(household.owner().get("/api/assets?debtId=" + mortgage));
        assertThat(secured.get("content")).hasSize(1);
        assertThat(secured.get("content").get(0).get("id").asString()).isEqualTo(home.toString());
    }

    @Test
    void a_debt_secures_at_most_one_asset() {
        Household household = seedHousehold();
        UUID mortgage = mortgage(household.owner(), "268000.00");
        create(household.owner(), HOME.replace("}", ",\"debtId\":\"" + mortgage + "\"}"));

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/assets",
                                HOME.replace("Home", "Cabin")
                                        .replace("}", ",\"debtId\":\"" + mortgage + "\"}"));

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("asset-debt-taken");
    }

    @Test
    void a_debt_that_is_not_this_households_is_a_404() {
        Household household = seedHousehold();

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/assets",
                                HOME.replace("}", ",\"debtId\":\"" + UUID.randomUUID() + "\"}"));

        assertThat(refused.status()).isEqualTo(404);
    }

    @Test
    void deleting_the_debt_leaves_the_asset_unlinked() throws Exception {
        Household household = seedHousehold();
        UUID mortgage = mortgage(household.owner(), "268000.00");
        UUID home =
                create(household.owner(), HOME.replace("}", ",\"debtId\":\"" + mortgage + "\"}"));

        assertThat(household.owner().delete("/api/debts/" + mortgage).status()).isEqualTo(204);

        JsonNode read = json(household.owner().get("/api/assets/" + home));
        assertThat(read.get("debtId").isNull()).isTrue();
        assertThat(read.get("equityReason").asString()).isEqualTo("no-debt");
    }

    @Test
    void a_new_value_adds_to_the_history_and_moves_the_version() throws Exception {
        Household household = seedHousehold();
        UUID home = create(household.owner(), HOME.replace(TODAY, yesterday()));
        long version = household.owner().get("/api/assets/" + home).numberField("version");

        ApiResponse updated =
                household
                        .owner()
                        .patch(
                                "/api/assets/" + home,
                                "{\"value\":\"415000\",\"valueAsOf\":\"%s\",\"version\":%d}"
                                        .formatted(TODAY, version));

        assertThat(updated.status()).isEqualTo(200);
        assertThat(json(updated).get("value").asString()).isEqualTo("415000.0000");
        assertThat(updated.numberField("version")).isGreaterThan(version);
        JsonNode history = json(household.owner().get("/api/assets/" + home + "/values"));
        assertThat(history.get("totalElements").asLong()).isEqualTo(2L);
        assertThat(history.get("content").get(0).get("value").asString()).isEqualTo("415000.0000");
    }

    @Test
    void a_stale_version_is_refused() {
        Household household = seedHousehold();
        UUID home = create(household.owner(), HOME);

        ApiResponse refused =
                household
                        .owner()
                        .patch("/api/assets/" + home, "{\"name\":\"House\",\"version\":99}");

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("stale-version");
    }

    @Test
    void net_worth_counts_a_card_once_and_a_secured_pair_once_each() throws Exception {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        // An account at 100 (ApiTestBase.createAccount), and a card at -300 that is also a debt.
        createAccount(owner, "Checking", null);
        UUID card =
                UUID.fromString(
                        owner.post(
                                        "/api/accounts",
                                        """
                                        {"name":"Visa","type":"CREDIT_CARD","currency":"GBP",
                                         "openingBalance":"-300.00"}
                                        """)
                                .stringField("id"));
        ApiResponse added =
                owner.post(
                        "/api/accounts/" + card + "/debt",
                        "{\"minimumPayment\":\"25\",\"apr\":\"20\"}");
        assertThat(added.status()).isEqualTo(201);
        UUID mortgage = mortgage(owner, "268000.00");
        create(owner, HOME.replace("}", ",\"debtId\":\"" + mortgage + "\"}"));

        JsonNode worth = json(owner.get("/api/net-worth"));

        assertThat(worth.get("currency").asString()).isEqualTo("GBP");
        assertThat(worth.get("assets").asString()).isEqualTo("410000.0000");
        assertThat(worth.get("accounts").asString()).isEqualTo("-200.0000");
        assertThat(worth.get("debts").asString()).isEqualTo("268000.0000");
        assertThat(worth.get("netWorth").asString()).isEqualTo("141800.0000");
        assertThat(worth.get("assetsByKind").get(0).get("kind").asString()).isEqualTo("PROPERTY");
    }

    @Test
    void net_worth_leaves_another_currency_out_and_lists_it() throws Exception {
        Household household = seedHousehold();
        create(household.owner(), HOME.replace("}", ",\"currency\":\"EUR\"}"));

        JsonNode worth = json(household.owner().get("/api/net-worth"));

        assertThat(worth.get("assets").asString()).isEqualTo("0.0000");
        assertThat(worth.get("notInTotal")).hasSize(1);
        assertThat(worth.get("notInTotal").get(0).get("currency").asString()).isEqualTo("EUR");
        assertThat(worth.get("notInTotal").get(0).get("part").asString()).isEqualTo("ASSET");
    }

    @Test
    void the_trend_is_of_what_the_assets_were_worth_at_each_month_end() throws Exception {
        Household household = seedHousehold();
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate twoMonthsAgo = today.minusMonths(2).withDayOfMonth(1);
        UUID home = create(household.owner(), HOME.replace(TODAY, twoMonthsAgo.toString()));
        long version = household.owner().get("/api/assets/" + home).numberField("version");
        household
                .owner()
                .patch(
                        "/api/assets/" + home,
                        "{\"value\":\"420000\",\"valueAsOf\":\"%s\",\"version\":%d}"
                                .formatted(today, version));

        JsonNode trend = json(household.owner().get("/api/net-worth")).get("trend");

        assertThat(trend).hasSize(3);
        assertThat(trend.get(0).get("assets").asString()).isEqualTo("410000.0000");
        assertThat(trend.get(2).get("assets").asString()).isEqualTo("420000.0000");
    }

    @Test
    void metal_prices_are_readable_by_any_member_and_name_their_source() throws Exception {
        Household household = seedHousehold();
        storePrice("GOLD", LocalDate.now(ZoneOffset.UTC), "2341.10");

        JsonNode prices = json(household.viewer().get("/api/metal-prices"));

        assertThat(prices.get("enabled").asBoolean()).isFalse();
        assertThat(prices.get("source").asString()).isEqualTo("metal-prices.invalid");
        assertThat(prices.get("prices").get(0).get("symbol").asString()).isEqualTo("XAU");
    }

    @Test
    void only_the_administrator_switches_live_prices_on() throws Exception {
        Household household = seedHousehold();
        long version = household.owner().get("/api/admin/settings").numberField("version");

        ApiResponse byMember =
                household
                        .member()
                        .patch(
                                "/api/admin/settings",
                                "{\"metalPricesEnabled\":true,\"version\":" + version + "}");
        ApiResponse byAdministrator =
                household
                        .owner()
                        .patch(
                                "/api/admin/settings",
                                "{\"metalPricesEnabled\":true,\"version\":" + version + "}");

        assertThat(byMember.status()).isEqualTo(403);
        assertThat(byAdministrator.status()).isEqualTo(200);
        JsonNode settings = json(byAdministrator);
        assertThat(settings.get("metalPricesEnabled").asBoolean()).isTrue();
        assertThat(settings.get("metalPricesSource").asString()).isEqualTo("metal-prices.invalid");
    }

    @Test
    void an_edit_renames_annotates_and_links_then_clears_the_note_and_the_loan() throws Exception {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID mortgage = mortgage(owner, "268000.00");
        UUID home = create(owner, HOME);
        String path = "/api/assets/" + home;

        ApiResponse linked =
                owner.patch(
                        path,
                        "{\"name\":\"House\",\"note\":\"Valued by the agent\",\"debtId\":\"%s\",\"version\":%d}"
                                .formatted(mortgage, owner.get(path).numberField("version")));
        assertThat(linked.status()).isEqualTo(200);
        assertThat(json(linked).get("name").asString()).isEqualTo("House");
        assertThat(json(linked).get("note").asString()).isEqualTo("Valued by the agent");
        assertThat(json(linked).get("equity").asString()).isEqualTo("142000.0000");

        ApiResponse cleared =
                owner.patch(
                        path,
                        "{\"note\":null,\"debtId\":null,\"version\":%d}"
                                .formatted(owner.get(path).numberField("version")));
        assertThat(cleared.status()).isEqualTo(200);
        assertThat(json(cleared).get("note").isNull()).isTrue();
        assertThat(json(cleared).get("debtId").isNull()).isTrue();
    }

    @Test
    void a_home_is_given_no_metal_facts_by_an_edit_either() {
        Household household = seedHousehold();
        UUID home = create(household.owner(), HOME);
        String path = "/api/assets/" + home;

        ApiResponse refused =
                household
                        .owner()
                        .patch(
                                path,
                                "{\"quantity\":\"2\",\"version\":%d}"
                                        .formatted(
                                                household
                                                        .owner()
                                                        .get(path)
                                                        .numberField("version")));

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("metal");
    }

    @Test
    void a_holdings_weight_changes_on_its_own_and_its_value_with_it() throws Exception {
        Household household = seedHousehold();
        switchLivePricesOn();
        storePrice("GOLD", LocalDate.now(ZoneOffset.UTC), "2000.00");
        UUID coins = create(household.owner(), liveGold("1"));
        String path = "/api/assets/" + coins;

        ApiResponse heavier =
                household
                        .owner()
                        .patch(
                                path,
                                "{\"quantity\":\"2\",\"version\":%d}"
                                        .formatted(
                                                household
                                                        .owner()
                                                        .get(path)
                                                        .numberField("version")));

        assertThat(heavier.status()).isEqualTo(200);
        JsonNode read = json(heavier);
        assertThat(read.get("metal").asString()).isEqualTo("GOLD");
        assertThat(read.get("purity").asString()).isEqualTo("0.9999");
        // 2 oz × 0.9999 × 2000.00
        assertThat(read.get("value").asString()).isEqualTo("3999.6000");
    }

    @Test
    void a_holding_moves_between_a_typed_value_and_the_spot_price() throws Exception {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        switchLivePricesOn();
        storePrice("GOLD", LocalDate.now(ZoneOffset.UTC), "2000.00");
        UUID coins =
                create(
                        owner,
                        """
                        {"name":"Coins","kind":"PRECIOUS_METAL","valuation":"MANUAL",
                         "currency":"USD","value":"1900","valueAsOf":"%s","metal":"GOLD",
                         "quantity":"1","unit":"TROY_OUNCE","purity":"1"}
                        """
                                .formatted(TODAY));
        String path = "/api/assets/" + coins;

        ApiResponse live =
                owner.patch(
                        path,
                        "{\"valuation\":\"LIVE_PRICE\",\"version\":%d}"
                                .formatted(owner.get(path).numberField("version")));
        assertThat(live.status()).isEqualTo(200);
        assertThat(json(live).get("value").asString()).isEqualTo("2000.0000");

        ApiResponse typed =
                owner.patch(
                        path,
                        "{\"value\":\"1\",\"valueAsOf\":\"%s\",\"version\":%d}"
                                .formatted(TODAY, owner.get(path).numberField("version")));
        assertThat(typed.status()).isEqualTo(400);

        // Back to the value typed before: its history is still there.
        ApiResponse manual =
                owner.patch(
                        path,
                        "{\"valuation\":\"MANUAL\",\"version\":%d}"
                                .formatted(owner.get(path).numberField("version")));
        assertThat(manual.status()).isEqualTo(200);
        assertThat(json(manual).get("value").asString()).isEqualTo("1900.0000");
    }

    @Test
    void a_holding_that_never_had_a_typed_value_needs_one_to_leave_the_spot_price() {
        Household household = seedHousehold();
        switchLivePricesOn();
        UUID coins = create(household.owner(), liveGold("1"));
        String path = "/api/assets/" + coins;

        ApiResponse refused =
                household
                        .owner()
                        .patch(
                                path,
                                "{\"valuation\":\"MANUAL\",\"version\":%d}"
                                        .formatted(
                                                household
                                                        .owner()
                                                        .get(path)
                                                        .numberField("version")));

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("value");
    }

    @Test
    void only_a_dollar_metal_holding_can_follow_the_spot_price() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        switchLivePricesOn();
        UUID home = create(owner, HOME);
        // In the household's pounds.
        UUID coins =
                create(
                        owner,
                        """
                        {"name":"Coins","kind":"PRECIOUS_METAL","valuation":"MANUAL",
                         "value":"1500","valueAsOf":"%s","metal":"GOLD","quantity":"1",
                         "unit":"TROY_OUNCE","purity":"1"}
                        """
                                .formatted(TODAY));

        for (UUID asset : List.of(home, coins)) {
            String path = "/api/assets/" + asset;
            ApiResponse refused =
                    owner.patch(
                            path,
                            "{\"valuation\":\"LIVE_PRICE\",\"version\":%d}"
                                    .formatted(owner.get(path).numberField("version")));
            assertThat(refused.status()).as("%s", asset).isEqualTo(400);
            assertThat(refused.body()).contains("valuation");
        }
    }

    @Test
    void a_new_asset_names_a_currency_it_can_be_in() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        switchLivePricesOn();

        ApiResponse unknown =
                owner.post("/api/assets", HOME.replace("}", ",\"currency\":\"XXZ\"}"));
        ApiResponse liveInEuros =
                owner.post("/api/assets", liveGold("1").replace("}", ",\"currency\":\"EUR\"}"));
        ApiResponse liveWithAValue =
                owner.post(
                        "/api/assets",
                        liveGold("1")
                                .replace("}", ",\"value\":\"1\",\"valueAsOf\":\"" + TODAY + "\"}"));

        assertThat(unknown.status()).isEqualTo(400);
        assertThat(unknown.body()).contains("currency");
        assertThat(liveInEuros.status()).isEqualTo(400);
        assertThat(liveInEuros.body()).contains("currency");
        assertThat(liveWithAValue.status()).isEqualTo(400);
        assertThat(liveWithAValue.body()).contains("value");
    }

    @Test
    void a_second_value_on_the_same_day_replaces_the_first() throws Exception {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        UUID home = create(owner, HOME);
        String path = "/api/assets/" + home;

        ApiResponse corrected =
                owner.patch(
                        path,
                        "{\"value\":\"405000\",\"valueAsOf\":\"%s\",\"version\":%d}"
                                .formatted(TODAY, owner.get(path).numberField("version")));

        assertThat(corrected.status()).isEqualTo(200);
        JsonNode history = json(owner.get(path + "/values"));
        assertThat(history.get("totalElements").asLong()).isEqualTo(1L);
        assertThat(history.get("content").get(0).get("value").asString()).isEqualTo("405000.0000");
    }

    @Test
    void a_household_holds_at_most_a_hundred_assets() {
        Household household = seedHousehold();
        for (int i = 0; i < 100; i++) {
            create(household.owner(), HOME.replace("Home", "Home " + i));
        }

        ApiResponse refused = household.owner().post("/api/assets", HOME);

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("asset-limit-reached");
    }

    // ------------------------------------------------------------------------------ helpers

    private UUID create(ApiClient client, String body) {
        ApiResponse response = client.post("/api/assets", body);
        if (response.status() != 201) {
            throw new AssertionError("could not create an asset: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private static String liveGold(String ounces) {
        return """
               {"name":"Coins","kind":"PRECIOUS_METAL","valuation":"LIVE_PRICE","metal":"GOLD",
                "quantity":"%s","unit":"TROY_OUNCE","purity":"0.9999"}
               """
                .formatted(ounces);
    }

    private UUID mortgage(ApiClient client, String balance) {
        ApiResponse response =
                client.post(
                        "/api/debts",
                        """
                        {"name":"Mortgage","kind":"INSTALLMENT","type":"MORTGAGE",
                         "balance":"%s","balanceDate":"%s","apr":"6.1","minimumPayment":"1800"}
                        """
                                .formatted(balance, TODAY));
        if (response.status() != 201) {
            throw new AssertionError("could not create a mortgage: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private void switchLivePricesOn() {
        jdbc.update("UPDATE instance_settings SET metal_prices_enabled = true");
    }

    private void storePrice(String metal, LocalDate day, String price) {
        Instant at = day.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds(3600);
        jdbc.update(
                "INSERT INTO metal_prices (metal, price_day, price, currency, taken_at, fetched_at)"
                        + " VALUES (?, ?, ?::numeric, 'USD', ?, ?)",
                metal,
                day,
                price,
                java.sql.Timestamp.from(at),
                java.sql.Timestamp.from(at));
    }

    private static String yesterday() {
        return LocalDate.now(ZoneOffset.UTC).minusDays(1).toString();
    }

    private static JsonNode json(ApiResponse response) {
        return JSON.readTree(response.body());
    }
}
