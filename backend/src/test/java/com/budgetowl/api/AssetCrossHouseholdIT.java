package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * <b>Another household's asset, and the debt it secures, are indistinguishable from ones that never
 * existed</b> (docs/features/assets.md, threat model; ADR-0008 as amended by ADR-0017).
 *
 * <p>A real signed-in owner of the real household sends the <em>real</em> ids of the other
 * household's asset and debt: every route that names the asset answers {@code 404}, linking to the
 * debt answers {@code 404}, and listing by the debt answers an empty page. The other household's
 * rows are then read back unchanged.
 *
 * <p>The second household is seeded with plain SQL around {@code uq_households_singleton}, exactly
 * as {@code AccountCrossHouseholdIT} does, and the index is restored after each test.
 */
class AssetCrossHouseholdIT extends ApiTestBase {

    private static final String THEIR_HOUSEHOLD = "Hopper";

    private static final String THEIR_ASSET = "Grace's cottage";

    private static final String THEIR_DEBT = "Grace's mortgage";

    @Autowired private PlatformTransactionManager transactionManager;

    private record Theirs(UUID asset, UUID debt) {}

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = ?", THEIR_HOUSEHOLD);
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    /** Every route that names an asset, each with a body that would otherwise be valid. */
    static List<AssetIT.Endpoint> everyRouteNamingAnAsset() {
        return List.of(
                new AssetIT.Endpoint("GET", "/api/assets/{id}", null),
                new AssetIT.Endpoint(
                        "PATCH", "/api/assets/{id}", "{\"name\":\"Mine now\",\"version\":0}"),
                new AssetIT.Endpoint("DELETE", "/api/assets/{id}", null),
                new AssetIT.Endpoint("GET", "/api/assets/{id}/values", null));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("everyRouteNamingAnAsset")
    void answers404AndNever403ForAnotherHouseholdsAsset(AssetIT.Endpoint endpoint) {
        Household household = seedHousehold();
        Theirs theirs = seedASecondHouseholdWithASecuredAsset();

        ApiResponse response = endpoint.callWith(household.owner(), theirs.asset());

        assertThat(response.status()).isEqualTo(404);
        assertThat(response.stringField("code")).isEqualTo("not-found");
        assertThat(response.body()).doesNotContain(THEIR_ASSET);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("everyRouteNamingAnAsset")
    void answers404OnTheBearerTransportToo(AssetIT.Endpoint endpoint) {
        seedHousehold();
        Theirs theirs = seedASecondHouseholdWithASecuredAsset();
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");

        assertThat(endpoint.callWith(phone, theirs.asset()).status()).isEqualTo(404);
    }

    @Test
    void cannotLinkAnAssetToAnotherHouseholdsDebtOnCreateOrEdit() {
        Household household = seedHousehold();
        Theirs theirs = seedASecondHouseholdWithASecuredAsset();
        String home =
                """
                {"name":"Ours","kind":"PROPERTY","valuation":"MANUAL","value":"1000",
                 "valueAsOf":"2026-01-01"%s}
                """;

        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/assets",
                                home.formatted(",\"debtId\":\"" + theirs.debt() + "\""));
        assertThat(created.status()).isEqualTo(404);
        assertThat(created.body()).doesNotContain(THEIR_DEBT);

        ApiResponse ours = household.owner().post("/api/assets", home.formatted(""));
        assertThat(ours.status()).isEqualTo(201);
        ApiResponse linked =
                household
                        .owner()
                        .patch(
                                "/api/assets/" + ours.stringField("id"),
                                "{\"debtId\":\"%s\",\"version\":%d}"
                                        .formatted(theirs.debt(), ours.numberField("version")));
        assertThat(linked.status()).isEqualTo(404);
    }

    @Test
    void listingByAnotherHouseholdsDebtIsAnEmptyPage() {
        Household household = seedHousehold();
        Theirs theirs = seedASecondHouseholdWithASecuredAsset();

        ApiResponse listed = household.owner().get("/api/assets?debtId=" + theirs.debt());

        assertThat(listed.status()).isEqualTo(200);
        assertThat(listed.body()).contains("\"content\":[]").doesNotContain(THEIR_ASSET);
    }

    @Test
    void neitherTheListNorNetWorthCountsAnotherHouseholdsAsset() {
        Household household = seedHousehold();
        seedASecondHouseholdWithASecuredAsset();

        ApiResponse listed = household.owner().get("/api/assets");
        ApiResponse worth = household.owner().get("/api/net-worth");

        assertThat(listed.body()).doesNotContain(THEIR_ASSET);
        assertThat(listed.numberField("totalElements")).isZero();
        assertThat(worth.body()).doesNotContain("250000").doesNotContain(THEIR_ASSET);
        assertThat(worth.numberField("assetCount")).isZero();
    }

    @Test
    void leavesAnotherHouseholdsAssetUntouchedByEveryRefusedWrite() {
        Household household = seedHousehold();
        Theirs theirs = seedASecondHouseholdWithASecuredAsset();
        Map<String, Object> before = theirRow(theirs.asset());

        for (AssetIT.Endpoint endpoint : everyRouteNamingAnAsset()) {
            endpoint.callWith(household.owner(), theirs.asset());
        }
        household
                .owner()
                .post(
                        "/api/assets",
                        """
                        {"name":"Ours","kind":"PROPERTY","valuation":"MANUAL","value":"1",
                         "valueAsOf":"2026-01-01","debtId":"%s"}
                        """
                                .formatted(theirs.debt()));

        assertThat(theirRow(theirs.asset())).isEqualTo(before);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM asset_values WHERE asset_id = ?",
                                Long.class,
                                theirs.asset()))
                .isEqualTo(1L);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT name FROM debts WHERE id = ?", String.class, theirs.debt()))
                .isEqualTo(THEIR_DEBT);
    }

    @Test
    void reallyHasTwoHouseholdsInTheDatabase() {
        seedHousehold();
        seedASecondHouseholdWithASecuredAsset();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM households", Long.class))
                .isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM assets", Long.class)).isEqualTo(1L);
    }

    private Map<String, Object> theirRow(UUID asset) {
        return jdbc.queryForMap(
                "SELECT name, note, debt_id, version, updated_at FROM assets WHERE id = ?", asset);
    }

    /** The other household: an owner, a mortgage, and the cottage it secures, with one value. */
    private Theirs seedASecondHouseholdWithASecuredAsset() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");

        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID debt = UUID.randomUUID();
        UUID asset = UUID.randomUUID();

        // Plain SQL rather than the API: the API is what is under test.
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
                                    """
                                    INSERT INTO household_members (id, household_id, user_id, role)
                                    VALUES (?, ?, ?, 'OWNER')
                                    """,
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                            jdbc.update(
                                    """
                                    INSERT INTO debts (id, household_id, name, kind, type, currency,
                                                       apr, minimum_payment, anchor_balance,
                                                       anchor_date, balance_source)
                                    VALUES (?, ?, ?, 'INSTALLMENT', 'MORTGAGE', 'GBP', 4.500,
                                            1200.0000, 180000.0000, CURRENT_DATE, 'CONFIRMED')
                                    """,
                                    debt,
                                    household,
                                    THEIR_DEBT);
                            jdbc.update(
                                    """
                                    INSERT INTO assets (id, household_id, name, kind, currency,
                                                        valuation, debt_id, note)
                                    VALUES (?, ?, ?, 'PROPERTY', 'GBP', 'MANUAL', ?,
                                            'Left by her aunt')
                                    """,
                                    asset,
                                    household,
                                    THEIR_ASSET,
                                    debt);
                            jdbc.update(
                                    """
                                    INSERT INTO asset_values (id, household_id, asset_id, value,
                                                              value_as_of)
                                    VALUES (?, ?, ?, 250000.0000, CURRENT_DATE)
                                    """,
                                    UUID.randomUUID(),
                                    household,
                                    asset);
                        });
        return new Theirs(asset, debt);
    }
}
