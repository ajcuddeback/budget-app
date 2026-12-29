package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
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
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Investments over real HTTP (#99, docs/features/assets.md "Investments"): the mandatory set for
 * every route, positions, entries, typed and feed prices, the value by the day, and the asset, net
 * worth and value history that read them.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@CoversMoneyWrites(
        value = {
            "InvestmentService#addEntry",
            "InvestmentService#addPosition",
            "InvestmentService#deleteEntry"
        },
        writers = {com.budgetowl.asset.service.InvestmentService.class})
class InvestmentIT extends ApiTestBase {

    private static final ObjectMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static final String BROKERAGE =
            """
            {"name":"Brokerage","kind":"INVESTMENT","valuation":"HOLDINGS","currency":"USD"}
            """;

    private static final String THEIR_HOUSEHOLD = "Hopper";

    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = ?", THEIR_HOUSEHOLD);
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    static List<Endpoint> everyRoute() {
        return List.of(
                new Endpoint("GET", "/api/assets/{id}/positions", null),
                new Endpoint("POST", "/api/assets/{id}/positions", position("BND", "1", null)),
                new Endpoint(
                        "PATCH", "/api/assets/{id}/positions/{position}", "{\"type\":\"FUND\"}"),
                new Endpoint("DELETE", "/api/assets/{id}/positions/{position}", null),
                new Endpoint("GET", "/api/assets/{id}/positions/{position}/entries", null),
                new Endpoint(
                        "POST",
                        "/api/assets/{id}/positions/{position}/entries",
                        bought("1", today())),
                new Endpoint(
                        "DELETE", "/api/assets/{id}/positions/{position}/entries/{entry}", null),
                new Endpoint(
                        "POST",
                        "/api/assets/{id}/positions/{position}/prices",
                        "{\"date\":\"" + today() + "\",\"price\":\"10\"}"));
    }

    static List<Endpoint> everyWrite() {
        return everyRoute().stream().filter(endpoint -> !"GET".equals(endpoint.method())).toList();
    }

    enum Transport {
        COOKIE,
        BEARER
    }

    static Stream<Arguments> writesOnBoth() {
        return everyWrite().stream()
                .flatMap(
                        endpoint ->
                                Arrays.stream(Transport.values())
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

        assertThat(
                        endpoint.callWith(
                                        browser(),
                                        UUID.randomUUID(),
                                        UUID.randomUUID(),
                                        UUID.randomUUID())
                                .status())
                .isEqualTo(401);
    }

    @ParameterizedTest(name = "{0} over {1}")
    @MethodSource("writesOnBoth")
    void a_viewer_may_write_nothing_whether_or_not_the_ids_exist(
            Endpoint endpoint, Transport transport) {
        Household household = seedHousehold();
        UUID brokerage = create(household.owner(), BROKERAGE);
        UUID vti = addPosition(household.owner(), brokerage, position("VTI", "10", "200"));
        UUID entry = onlyEntry(household.owner(), brokerage, vti);
        ApiClient viewer = caller(household, transport, true);

        ApiResponse real = endpoint.callWith(viewer, brokerage, vti, entry);
        ApiResponse unknown =
                endpoint.callWith(viewer, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());

        assertThat(real.status()).isEqualTo(403);
        assertThat(real.stringField("code")).isEqualTo("read-only-role");
        assertThat(unknown.status()).isEqualTo(403);
        JsonNode holdings = holdings(household.owner(), brokerage);
        assertThat(holdings.path("positions")).hasSize(1);
        assertThat(holdings.path("positions").get(0).path("quantity").asString())
                .isEqualTo("10.00000000");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("everyWrite")
    void a_write_without_a_csrf_token_is_refused_on_the_cookie_transport(Endpoint endpoint) {
        Household household = seedHousehold();
        UUID brokerage = create(household.owner(), BROKERAGE);
        UUID vti = addPosition(household.owner(), brokerage, position("VTI", "10", "200"));
        UUID entry = onlyEntry(household.owner(), brokerage, vti);

        ApiResponse refused =
                endpoint.callWith(
                        signIn(OWNER_EMAIL, OWNER_SECRET).withoutCsrfToken(),
                        brokerage,
                        vti,
                        entry);

        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.stringField("code")).isEqualTo("csrf-token-required");
    }

    @Test
    void a_viewer_reads_and_a_member_writes() {
        Household household = seedHousehold();
        UUID brokerage = create(household.owner(), BROKERAGE);

        assertThat(
                        household
                                .member()
                                .post(
                                        "/api/assets/" + brokerage + "/positions",
                                        position("VTI", "1", "200"))
                                .status())
                .isEqualTo(201);
        assertThat(household.viewer().get("/api/assets/" + brokerage + "/positions").status())
                .isEqualTo(200);
    }

    @Test
    void the_bearer_transport_authorizes_identically() {
        seedHousehold();
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
        ApiClient viewersPhone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone");
        UUID brokerage = create(phone, BROKERAGE);

        assertThat(
                        phone.post(
                                        "/api/assets/" + brokerage + "/positions",
                                        position("VTI", "1", "200"))
                                .status())
                .isEqualTo(201);
        assertThat(viewersPhone.get("/api/assets/" + brokerage + "/positions").status())
                .isEqualTo(200);
        assertThat(
                        viewersPhone
                                .post(
                                        "/api/assets/" + brokerage + "/positions",
                                        position("BND", "1", null))
                                .status())
                .isEqualTo(403);
    }

    @Test
    void an_unknown_id_is_a_404_and_so_is_an_asset_that_is_not_an_investment() {
        Household household = seedHousehold();
        UUID home =
                create(
                        household.owner(),
                        """
                        {"name":"Home","kind":"PROPERTY","valuation":"MANUAL","value":"1000",
                         "valueAsOf":"%s"}
                        """
                                .formatted(today()));

        for (Endpoint endpoint : everyRoute()) {
            assertThat(
                            endpoint.callWith(
                                            household.owner(),
                                            UUID.randomUUID(),
                                            UUID.randomUUID(),
                                            UUID.randomUUID())
                                    .status())
                    .as("%s", endpoint)
                    .isEqualTo(404);
        }
        assertThat(household.owner().get("/api/assets/" + home + "/positions").status())
                .isEqualTo(404);
        assertThat(
                        household
                                .owner()
                                .post(
                                        "/api/assets/" + home + "/positions",
                                        position("VTI", "1", null))
                                .status())
                .isEqualTo(404);
    }

    @ParameterizedTest(name = "over {0}")
    @EnumSource(Transport.class)
    void another_households_investment_and_positions_are_indistinguishable_from_nothing(
            Transport transport) {
        Household household = seedHousehold();
        ApiClient owner = caller(household, transport, false);
        UUID mine = create(owner, BROKERAGE);
        UUID myPosition = addPosition(owner, mine, position("VTI", "1", "10"));
        Theirs theirs = seedTheirInvestment();

        for (Endpoint endpoint : everyRoute()) {
            ApiResponse response =
                    endpoint.callWith(owner, theirs.asset(), theirs.position(), theirs.entry());
            assertThat(response.status()).as("%s", endpoint).isEqualTo(404);
            assertThat(response.stringField("code")).isEqualTo("not-found");
        }
        // Their position and entry under my own investment's path.
        assertThat(owner.delete("/api/assets/" + mine + "/positions/" + theirs.position()).status())
                .isEqualTo(404);
        assertThat(
                        owner.delete(
                                        "/api/assets/"
                                                + mine
                                                + "/positions/"
                                                + myPosition
                                                + "/entries/"
                                                + theirs.entry())
                                .status())
                .isEqualTo(404);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT quantity FROM investment_positions WHERE id = ?",
                                BigDecimal.class,
                                theirs.position()))
                .isEqualByComparingTo("3");
    }

    // ---------------------------------------------------------------------------- the values

    @Test
    void a_new_investment_valued_from_its_holdings_is_worth_quantity_times_price() {
        Household household = seedHousehold();
        UUID brokerage = create(household.owner(), BROKERAGE);
        assertThat(household.owner().get("/api/assets/" + brokerage).body())
                .contains("\"value\":null");

        ApiResponse added =
                household
                        .owner()
                        .post(
                                "/api/assets/" + brokerage + "/positions",
                                position("vti ", "10.5", "200.25"));

        assertThat(added.status()).isEqualTo(201);
        assertThat(added.header("Location")).isPresent();
        assertThat(added.stringField("symbol")).isEqualTo("VTI");
        // 10.5 × 200.25 = 2102.625, rounded half-even to cents once.
        assertThat(added.stringField("value")).isEqualTo("2102.6200");
        ApiResponse asset = household.owner().get("/api/assets/" + brokerage);
        assertThat(asset.stringField("valuation")).isEqualTo("HOLDINGS");
        assertThat(asset.stringField("value")).isEqualTo("2102.6200");
        assertThat(asset.numberField("positionCount")).isEqualTo(1);
        assertThat(asset.numberField("unpricedPositions")).isZero();
    }

    @Test
    void holdings_carry_cash_an_allocation_by_type_and_the_unpriced() {
        Household household = seedHousehold();
        UUID brokerage = create(household.owner(), BROKERAGE);
        addPosition(household.owner(), brokerage, position("VTI", "10", "300"));
        addPosition(household.owner(), brokerage, typed("BND", "BOND", "20", "50"));
        addPosition(household.owner(), brokerage, typed("XYZ", "STOCK", "5", null));
        addPosition(household.owner(), brokerage, cash("1000.00"));

        JsonNode holdings = holdings(household.owner(), brokerage);

        assertThat(holdings.path("total").asString()).isEqualTo("5000.0000");
        assertThat(holdings.path("unpriced").asInt()).isEqualTo(1);
        assertThat(holdings.path("positions")).hasSize(3);
        assertThat(holdings.path("cash").path("value").asString()).isEqualTo("1000.0000");
        // A type with nothing priced is left out, and the unpriced holding with it.
        assertThat(holdings.path("allocation").toString()).doesNotContain("STOCK");
        assertThat(holdings.path("allocation").toString())
                .contains("{\"type\":\"BOND\",\"value\":\"1000.0000\",\"share\":\"0.2000\"}")
                .contains("{\"type\":\"FUND\",\"value\":\"3000.0000\",\"share\":\"0.6000\"}")
                .contains("{\"type\":\"CASH\",\"value\":\"1000.0000\",\"share\":\"0.2000\"}");
        assertThat(
                        household
                                .owner()
                                .get("/api/assets/" + brokerage)
                                .numberField("unpricedPositions"))
                .isEqualTo(1);
    }

    @Test
    void an_investment_typed_by_hand_keeps_its_value_until_positions_are_added() {
        Household household = seedHousehold();
        UUID brokerage =
                create(
                        household.owner(),
                        """
                        {"name":"Old brokerage","kind":"INVESTMENT","valuation":"MANUAL",
                         "value":"5000","valueAsOf":"%s","currency":"USD"}
                        """
                                .formatted(today().minusMonths(3)));
        assertThat(household.owner().get("/api/assets/" + brokerage).stringField("value"))
                .isEqualTo("5000.0000");

        addPosition(
                household.owner(),
                brokerage,
                "{\"symbol\":\"VTI\",\"type\":\"FUND\",\"quantity\":\"10\",\"date\":\"%s\",\"price\":\"700\"}"
                        .formatted(today().minusMonths(1)));

        ApiResponse asset = household.owner().get("/api/assets/" + brokerage);
        assertThat(asset.stringField("valuation")).isEqualTo("HOLDINGS");
        assertThat(asset.stringField("value")).isEqualTo("7000.0000");
        // Its line: the typed value until the first entry, then the holdings.
        JsonNode line =
                json(household.owner().get("/api/assets/" + brokerage + "/value-history?range=1y"));
        assertThat(line.path("points").get(0).path("value").asString()).isEqualTo("5000.0000");
        assertThat(line.path("points").get(line.path("points").size() - 1).path("value").asString())
                .isEqualTo("7000.0000");
    }

    @Test
    void a_write_that_would_make_an_investment_worth_more_than_a_trillion_is_refused() {
        Household household = seedHousehold();
        UUID brokerage = create(household.owner(), BROKERAGE);

        ApiResponse huge =
                household
                        .owner()
                        .post(
                                "/api/assets/" + brokerage + "/positions",
                                position("VTI", "999999999", "999999"));

        assertRefused(huge, 400, "investment-value-too-large");
        assertThat(count("investment_positions")).isZero();
        assertThat(count("investment_entries")).isZero();

        // 750 billion is allowed; a price that takes it past a trillion is not, and is not kept.
        UUID vti = addPosition(household.owner(), brokerage, position("VTI", "500000000", "1500"));
        assertRefused(
                price(household.owner(), brokerage, vti, "2100"),
                400,
                "investment-value-too-large");
        assertThat(household.owner().get("/api/assets/" + brokerage).stringField("value"))
                .isEqualTo("750000000000.0000");
        // So is a purchase that would (800 million at 1500).
        assertRefused(
                household
                        .owner()
                        .post(
                                "/api/assets/" + brokerage + "/positions/" + vti + "/entries",
                                bought("300000000", today())),
                400,
                "investment-value-too-large");
        // And a purchase past the most a position holds is a 400, never the database's refusal.
        assertRefused(
                household
                        .owner()
                        .post(
                                "/api/assets/" + brokerage + "/positions/" + vti + "/entries",
                                bought("600000000", today())),
                400,
                "validation-failed");
        assertThat(count("investment_entries")).isEqualTo(1);
    }

    @Test
    void a_sale_that_lowers_an_investment_already_past_a_trillion_is_allowed() {
        Household household = seedHousehold();
        UUID brokerage = create(household.owner(), BROKERAGE);
        UUID vti =
                addPosition(
                        household.owner(),
                        brokerage,
                        "{\"symbol\":\"VTI\",\"type\":\"FUND\",\"quantity\":\"500000000\","
                                + "\"date\":\"%s\",\"price\":\"1500\"}"
                                        .formatted(today().minusDays(10)));
        // Past the cap from five days ago, as an older release or the bank could leave it.
        jdbc.update(
                "INSERT INTO investment_prices (id, household_id, asset_id, position_id, price_date,"
                        + " price, source) SELECT gen_random_uuid(), household_id, asset_id, id, ?,"
                        + " 2500, 'MANUAL' FROM investment_positions WHERE id = ?",
                today().minusDays(5),
                vti);

        // Buying more raises the peak: refused.
        assertRefused(
                household
                        .owner()
                        .post(
                                "/api/assets/" + brokerage + "/positions/" + vti + "/entries",
                                bought("1", today())),
                400,
                "investment-value-too-large");
        // Selling lowers today and leaves the peak where it was: allowed.
        ApiResponse sold =
                household
                        .owner()
                        .post(
                                "/api/assets/" + brokerage + "/positions/" + vti + "/entries",
                                sold("100000000", today()));
        assertThat(sold.status()).as(sold.body()).isEqualTo(201);
    }

    @Test
    void a_phone_a_release_behind_renames_a_holdings_investment_without_switching_it() {
        Household household = seedHousehold();
        UUID brokerage = create(household.owner(), BROKERAGE);
        addPosition(household.owner(), brokerage, position("VTI", "10", "300"));
        long version = household.owner().get("/api/assets/" + brokerage).numberField("version");

        // An older phone knows no HOLDINGS: its edit says MANUAL and carries no value.
        ApiResponse renamed =
                household
                        .owner()
                        .patch(
                                "/api/assets/" + brokerage,
                                "{\"name\":\"Old brokerage\",\"valuation\":\"MANUAL\",\"version\":%d}"
                                        .formatted(version));

        assertThat(renamed.status()).isEqualTo(200);
        assertThat(renamed.stringField("name")).isEqualTo("Old brokerage");
        assertThat(renamed.stringField("valuation")).isEqualTo("HOLDINGS");
        assertThat(renamed.stringField("value")).isEqualTo("3000.0000");

        // With the value it is typed from then on, as a new client sends it.
        ApiResponse typed =
                household
                        .owner()
                        .patch(
                                "/api/assets/" + brokerage,
                                ("{\"valuation\":\"MANUAL\",\"value\":\"3500\",\"valueAsOf\":\"%s\","
                                                + "\"version\":%d}")
                                        .formatted(today(), renamed.numberField("version")));

        assertThat(typed.status()).isEqualTo(200);
        assertThat(typed.stringField("valuation")).isEqualTo("MANUAL");
        assertThat(typed.stringField("value")).isEqualTo("3500.0000");
    }

    @Test
    void the_kind_history_and_net_worth_include_an_investment() {
        Household household = seedHousehold();
        UUID brokerage =
                create(
                        household.owner(),
                        """
                        {"name":"ISA","kind":"INVESTMENT","valuation":"HOLDINGS","currency":"GBP"}
                        """);
        addPosition(household.owner(), brokerage, position("VUSA", "100", "80"));

        JsonNode kind =
                json(household.owner().get("/api/assets/values/history?kind=INVESTMENT&range=1m"));
        assertThat(kind.path("series")).hasSize(1);
        JsonNode netWorth = json(household.owner().get("/api/net-worth"));
        assertThat(netWorth.path("assets").asString()).isEqualTo("8000.0000");
        assertThat(netWorth.path("assetsByKind").toString()).contains("INVESTMENT");
    }

    @Test
    void the_feeds_prices_value_a_usd_investment_and_never_one_in_another_currency() {
        Household household = seedHousehold();
        UUID usd = create(household.owner(), BROKERAGE);
        UUID gbp =
                create(
                        household.owner(),
                        """
                        {"name":"ISA","kind":"INVESTMENT","valuation":"HOLDINGS","currency":"GBP"}
                        """);
        addPosition(household.owner(), usd, position("VTI", "2", null));
        addPosition(household.owner(), gbp, position("VTI", "2", null));
        jdbc.update(
                "INSERT INTO security_prices (symbol, price_day, price, currency, taken_at,"
                        + " fetched_at) VALUES ('VTI', ?, 250.5, 'USD', now(), now())",
                today());

        JsonNode inDollars = holdings(household.owner(), usd).path("positions").get(0);
        assertThat(inDollars.path("value").asString()).isEqualTo("501.0000");
        assertThat(inDollars.path("price").path("source").asString()).isEqualTo("FEED");
        assertThat(
                        holdings(household.owner(), gbp)
                                .path("positions")
                                .get(0)
                                .path("priced")
                                .asBoolean())
                .isFalse();
    }

    @Test
    void a_typed_price_wins_over_the_feeds_on_the_same_day_and_replaces_its_own() {
        Household household = seedHousehold();
        UUID brokerage = create(household.owner(), BROKERAGE);
        UUID vti = addPosition(household.owner(), brokerage, position("VTI", "2", null));
        jdbc.update(
                "INSERT INTO security_prices (symbol, price_day, price, currency, taken_at,"
                        + " fetched_at) VALUES ('VTI', ?, 250, 'USD', now(), now())",
                today());

        price(household.owner(), brokerage, vti, "300");
        ApiResponse replaced = price(household.owner(), brokerage, vti, "310");

        assertThat(replaced.status()).isEqualTo(201);
        assertThat(replaced.stringField("value")).isEqualTo("620.0000");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM investment_prices WHERE position_id = ?",
                                Long.class,
                                vti))
                .isEqualTo(1);
    }

    // -------------------------------------------------------------------------- the entries

    @Test
    void the_entry_a_position_is_added_with_is_its_opening_entry_and_later_ones_are_not() {
        Household household = seedHousehold();
        UUID brokerage = create(household.owner(), BROKERAGE);
        UUID vti =
                addPosition(
                        household.owner(),
                        brokerage,
                        "{\"symbol\":\"VTI\",\"type\":\"FUND\",\"quantity\":\"10\",\"date\":\"%s\"}"
                                .formatted(today().minusDays(10)));
        String path = "/api/assets/" + brokerage + "/positions/" + vti + "/entries";

        ApiResponse added = household.owner().post(path, bought("2", today()));

        assertThat(json(added).path("entry").path("opening").asBoolean()).isFalse();
        JsonNode content = entries(household.owner(), brokerage, vti).path("content");
        assertThat(content.get(0).path("opening").asBoolean()).isFalse();
        assertThat(content.get(1).path("opening").asBoolean()).isTrue();
        assertThat(content.get(1).path("date").asString())
                .isEqualTo(today().minusDays(10).toString());
    }

    @Test
    void entries_move_the_quantity_and_a_position_never_goes_below_zero_on_any_date() {
        Household household = seedHousehold();
        UUID brokerage = create(household.owner(), BROKERAGE);
        UUID vti =
                addPosition(
                        household.owner(),
                        brokerage,
                        "{\"symbol\":\"VTI\",\"type\":\"FUND\",\"quantity\":\"10\",\"date\":\"%s\"}"
                                .formatted(today().minusDays(10)));
        String entries = "/api/assets/" + brokerage + "/positions/" + vti + "/entries";

        ApiResponse sold = household.owner().post(entries, sold("4", today().minusDays(5)));
        assertThat(sold.status()).isEqualTo(201);
        assertThat(sold.stringField("positionQuantity")).isEqualTo("6.00000000");

        ApiResponse oversold = household.owner().post(entries, sold("1", today().minusDays(20)));
        assertThat(oversold.status()).isEqualTo(400);
        assertThat(oversold.stringField("code")).isEqualTo("investment-quantity-negative");
        assertThat(oversold.stringField("date")).isEqualTo(today().minusDays(20).toString());
        assertThat(oversold.stringField("short")).isEqualTo("1");

        UUID opening =
                UUID.fromString(
                        entries(household.owner(), brokerage, vti)
                                .path("content")
                                .get(1)
                                .path("id")
                                .asString());
        ApiResponse needed = household.owner().delete(entries + "/" + opening);
        assertThat(needed.status()).isEqualTo(400);
        assertThat(needed.stringField("code")).isEqualTo("investment-quantity-negative");
        assertThat(needed.stringField("short")).isEqualTo("4");

        ApiResponse everything = household.owner().post(entries, sold("6.00000000", today()));
        assertThat(everything.status()).isEqualTo(201);
        assertThat(everything.stringField("positionQuantity")).isEqualTo("0.00000000");
    }

    @Test
    void every_refusal_names_its_field_and_changes_nothing() {
        Household household = seedHousehold();
        UUID brokerage = create(household.owner(), BROKERAGE);
        addPosition(household.owner(), brokerage, position("VTI", "1", null));
        addPosition(household.owner(), brokerage, cash("10"));
        String positions = "/api/assets/" + brokerage + "/positions";

        assertRefused(
                household.owner().post(positions, position("VTI", "1", null)),
                409,
                "investment-position-exists");
        assertRefused(
                household.owner().post(positions, cash("5")), 409, "investment-position-exists");
        assertRefused(
                household.owner().post(positions, position("BAD TICKER", "1", null)),
                400,
                "validation-failed");
        assertRefused(
                household.owner().post(positions, position("../etc", "1", null)),
                400,
                "validation-failed");
        assertRefused(
                household.owner().post(positions, position("ABCDEFGHIJKLMNOP", "1", null)),
                400,
                "validation-failed");
        assertRefused(
                household.owner().post(positions, position("BND", "0", null)),
                400,
                "validation-failed");
        assertRefused(
                household.owner().post(positions, position("BND", "1.123456789", null)),
                400,
                "validation-failed");
        assertRefused(
                household.owner().post(positions, position("BND", "1", "-1")),
                400,
                "validation-failed");
        assertRefused(
                household.owner().post(positions, position("BND", "1", "1000000")),
                400,
                "validation-failed");
        assertRefused(
                household
                        .owner()
                        .post(
                                positions,
                                "{\"symbol\":\"BND\",\"type\":\"FUND\",\"quantity\":\"1\",\"date\":\"%s\"}"
                                        .formatted(today().plusDays(3))),
                400,
                "validation-failed");
        assertRefused(
                household
                        .owner()
                        .post(
                                positions,
                                "{\"type\":\"FUND\",\"quantity\":\"1\",\"householdId\":\"%s\"}"
                                        .formatted(UUID.randomUUID())),
                400,
                null);
        assertThat(holdings(household.owner(), brokerage).path("positions")).hasSize(1);
    }

    @Test
    void cash_is_an_amount_at_the_currencys_minor_unit_and_has_no_ticker_or_price() {
        Household household = seedHousehold();
        UUID brokerage = create(household.owner(), BROKERAGE);
        String positions = "/api/assets/" + brokerage + "/positions";

        assertRefused(household.owner().post(positions, cash("10.001")), 400, "validation-failed");
        assertRefused(
                household
                        .owner()
                        .post(
                                positions,
                                "{\"symbol\":\"USD\",\"type\":\"CASH\",\"quantity\":\"10\"}"),
                400,
                "validation-failed");
        UUID cash = addPosition(household.owner(), brokerage, cash("10.25"));
        assertRefused(price(household.owner(), brokerage, cash, "1"), 400, "validation-failed");
        assertRefused(
                household.owner().patch(positions + "/" + cash, "{\"type\":\"FUND\"}"),
                400,
                "validation-failed");
    }

    @Test
    void a_position_is_renamed_and_retyped_and_deleted_with_its_entries() {
        Household household = seedHousehold();
        UUID brokerage = create(household.owner(), BROKERAGE);
        UUID vti = addPosition(household.owner(), brokerage, position("VTI", "1", "10"));
        String path = "/api/assets/" + brokerage + "/positions/" + vti;

        ApiResponse changed =
                household.owner().patch(path, "{\"name\":\"Total market\",\"type\":\"STOCK\"}");
        assertThat(changed.status()).isEqualTo(200);
        assertThat(changed.stringField("name")).isEqualTo("Total market");
        assertThat(changed.stringField("type")).isEqualTo("STOCK");
        assertThat(household.owner().patch(path, "{\"name\":null}").body())
                .contains("\"name\":null");

        assertThat(household.owner().delete(path).status()).isEqualTo(204);
        assertThat(count("investment_entries")).isZero();
        assertThat(count("investment_prices")).isZero();
    }

    @Test
    void an_investment_cannot_follow_its_holdings_unless_it_is_one_and_a_home_cannot() {
        Household household = seedHousehold();

        ApiResponse home =
                household
                        .owner()
                        .post(
                                "/api/assets",
                                "{\"name\":\"Home\",\"kind\":\"PROPERTY\",\"valuation\":\"HOLDINGS\"}");

        assertThat(home.status()).isEqualTo(400);
        assertThat(home.body()).contains("valuation");
    }

    @Test
    void the_investment_prices_switch_needs_a_key_and_any_member_may_ask_whether_it_is_on() {
        Household household = seedHousehold();

        JsonNode feed = json(household.viewer().get("/api/security-prices"));
        assertThat(feed.path("enabled").asBoolean()).isFalse();
        assertThat(feed.path("configured").asBoolean()).isFalse();
        assertThat(feed.path("source").asString()).isEqualTo("security-prices.invalid");
        JsonNode settings = json(household.owner().get("/api/admin/settings"));
        assertThat(settings.path("securityPricesEnabled").asBoolean()).isFalse();
        assertThat(settings.path("securityPricesConfigured").asBoolean()).isFalse();
        ApiResponse on =
                household
                        .owner()
                        .patch(
                                "/api/admin/settings",
                                "{\"securityPricesEnabled\":true,\"version\":%d}"
                                        .formatted(settings.path("version").asLong()));
        assertThat(on.status()).isEqualTo(422);
        assertThat(on.stringField("code")).isEqualTo("security-prices-no-key");
    }

    // ------------------------------------------------------------------- retries (ADR-0063)

    @Test
    void a_retried_new_position_is_added_once_and_the_investment_is_worth_it_once() {
        Household household = seedHousehold();
        UUID brokerage = create(household.owner(), BROKERAGE);

        Retry.twice(
                household.owner(),
                "POST",
                "/api/assets/" + brokerage + "/positions",
                position("VTI", "10", "200.00"));

        assertThat(count("investment_positions")).isEqualTo(1);
        ApiResponse asset = household.owner().get("/api/assets/" + brokerage);
        assertThat(asset.numberField("positionCount")).isEqualTo(1);
        assertThat(asset.stringField("value")).isEqualTo("2000.0000");
    }

    @Test
    void a_retried_bought_entry_adds_its_quantity_once() {
        Household household = seedHousehold();
        UUID brokerage = create(household.owner(), BROKERAGE);
        UUID vti = addPosition(household.owner(), brokerage, position("VTI", "10", "200.00"));
        long entriesBefore = count("investment_entries");

        ApiResponse first =
                Retry.twice(
                        household.owner(),
                        "POST",
                        "/api/assets/" + brokerage + "/positions/" + vti + "/entries",
                        bought("2", today()));

        assertThat(first.stringField("positionQuantity")).isEqualTo("12.00000000");
        assertThat(count("investment_entries")).isEqualTo(entriesBefore + 1);
        assertThat(household.owner().get("/api/assets/" + brokerage).stringField("value"))
                .isEqualTo("2400.0000");
    }

    // ------------------------------------------------------------------------------- helpers

    private record Theirs(UUID asset, UUID position, UUID entry) {}

    private void assertRefused(ApiResponse response, int status, String code) {
        assertThat(response.status()).as(response.body()).isEqualTo(status);
        if (code != null) {
            assertThat(response.stringField("code")).isEqualTo(code);
        }
    }

    private static String position(String symbol, String quantity, String price) {
        return typed(symbol, "FUND", quantity, price);
    }

    private static String typed(String symbol, String type, String quantity, String price) {
        return "{\"symbol\":\"%s\",\"type\":\"%s\",\"quantity\":\"%s\"%s}"
                .formatted(
                        symbol,
                        type,
                        quantity,
                        price == null ? "" : ",\"price\":\"" + price + "\"");
    }

    private static String cash(String amount) {
        return "{\"type\":\"CASH\",\"quantity\":\"%s\"}".formatted(amount);
    }

    private static String bought(String quantity, LocalDate date) {
        return "{\"kind\":\"BOUGHT\",\"date\":\"%s\",\"quantity\":\"%s\"}"
                .formatted(date, quantity);
    }

    private static String sold(String quantity, LocalDate date) {
        return "{\"kind\":\"SOLD\",\"date\":\"%s\",\"quantity\":\"%s\"}".formatted(date, quantity);
    }

    private ApiResponse price(ApiClient client, UUID asset, UUID position, String price) {
        return client.post(
                "/api/assets/" + asset + "/positions/" + position + "/prices",
                "{\"date\":\"%s\",\"price\":\"%s\"}".formatted(today(), price));
    }

    private UUID create(ApiClient client, String body) {
        ApiResponse response = client.post("/api/assets", body);
        if (response.status() != 201) {
            throw new AssertionError("could not create an asset: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private UUID addPosition(ApiClient client, UUID asset, String body) {
        ApiResponse response = client.post("/api/assets/" + asset + "/positions", body);
        if (response.status() != 201) {
            throw new AssertionError("could not add a position: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private JsonNode holdings(ApiClient client, UUID asset) {
        return json(client.get("/api/assets/" + asset + "/positions"));
    }

    private JsonNode entries(ApiClient client, UUID asset, UUID position) {
        return json(client.get("/api/assets/" + asset + "/positions/" + position + "/entries"));
    }

    private UUID onlyEntry(ApiClient client, UUID asset, UUID position) {
        return UUID.fromString(
                entries(client, asset, position).path("content").get(0).path("id").asString());
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private static JsonNode json(ApiResponse response) {
        return JSON.readTree(response.body());
    }

    /** Another household's investment holding 3 of VTI, by plain SQL: the API is under test. */
    private Theirs seedTheirInvestment() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID asset = UUID.randomUUID();
        UUID position = UUID.randomUUID();
        UUID entry = UUID.randomUUID();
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
                                            + " valuation) VALUES (?, ?, 'Her ISA', 'INVESTMENT',"
                                            + " 'USD', 'HOLDINGS')",
                                    asset,
                                    household);
                            jdbc.update(
                                    "INSERT INTO investment_positions (id, household_id, asset_id,"
                                            + " symbol, security_type, quantity)"
                                            + " VALUES (?, ?, ?, 'VTI', 'FUND', 3)",
                                    position,
                                    household,
                                    asset);
                            jdbc.update(
                                    "INSERT INTO investment_entries (id, household_id, asset_id,"
                                            + " position_id, kind, entry_date, quantity)"
                                            + " VALUES (?, ?, ?, ?, 'BOUGHT', CURRENT_DATE, 3)",
                                    entry,
                                    household,
                                    asset,
                                    position);
                        });
        return new Theirs(asset, position, entry);
    }
}
