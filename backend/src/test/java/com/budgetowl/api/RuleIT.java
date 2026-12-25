package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Rules over real HTTP against real PostgreSQL (#97, docs/features/transaction-rules.md): they file
 * and rename new imported rows, never a row someone filed, never move money, and Apply to past rows
 * is previewed and can be undone.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class RuleIT extends ImportApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final String CSV =
            """
            Date,Description,Reference,Amount
            03/08/2026,KROGER #123,TX-1,-54.20
            04/08/2026,SQ *BLUE BOTTLE 0412,TX-2,-3.50
            05/08/2026,ACME PAYROLL,TX-3,2400.00
            """;

    /** Every rule route, for {@link AuthorizationIT}'s sweep and the viewer test below. */
    static List<AuthorizationIT.Endpoint> everyRoute() {
        UUID any = UUID.fromString("00000000-0000-4000-8000-00000000f00d");
        return List.of(
                new AuthorizationIT.Endpoint("GET", "/api/rules", null),
                new AuthorizationIT.Endpoint("POST", "/api/rules", ruleBody("EXACT", "X", null)),
                new AuthorizationIT.Endpoint(
                        "PATCH",
                        "/api/rules/" + any,
                        "{\"matchKind\":\"EXACT\",\"matchText\":\"X\",\"renameTo\":\"Y\","
                                + "\"version\":0}"),
                new AuthorizationIT.Endpoint("DELETE", "/api/rules/" + any, null),
                new AuthorizationIT.Endpoint(
                        "PUT", "/api/rules/order", "{\"ids\":[\"" + any + "\"]}"),
                new AuthorizationIT.Endpoint("POST", "/api/rules/" + any + "/apply-preview", null),
                new AuthorizationIT.Endpoint("POST", "/api/rules/" + any + "/apply", null),
                new AuthorizationIT.Endpoint("POST", "/api/rule-runs/" + any + "/undo", null));
    }

    static List<AuthorizationIT.Endpoint> writes() {
        return everyRoute().stream().filter(route -> !route.method().equals("GET")).toList();
    }

    private static String ruleBody(String kind, String text, UUID categoryId) {
        return "{\"matchKind\":\""
                + kind
                + "\",\"matchText\":\""
                + text
                + "\",\"renameTo\":\"Clean\""
                + (categoryId == null ? "" : ",\"categoryId\":\"" + categoryId + "\"")
                + "}";
    }

    private static JsonNode read(ApiResponse response) {
        return JSON.readTree(response.body());
    }

    private UUID createRule(ApiClient client, String body) {
        ApiResponse created = client.post("/api/rules", body);
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private List<Map<String, Object>> ledger() {
        return jdbc.queryForList(
                """
                SELECT t.id, p.name AS payee, t.category_id, t.amount::text AS amount
                  FROM transactions t LEFT JOIN payees p ON p.id = t.payee_id
                 ORDER BY t.date, t.amount
                """);
    }

    // ------------------------------------------------------------------------------ the list

    @Test
    void a_new_rule_goes_first_and_the_order_can_be_changed() {
        Household household = seedHousehold();
        UUID groceries = createCategory(household.owner(), "Food", "EXPENSE", null);
        UUID first =
                createRule(
                        household.owner(),
                        "{\"matchKind\":\"CONTAINS\",\"matchText\":\"kroger\",\"categoryId\":\""
                                + groceries
                                + "\"}");
        UUID second =
                createRule(
                        household.owner(),
                        "{\"matchKind\":\"STARTS_WITH\",\"matchText\":\"SQ *BLUE\","
                                + "\"renameTo\":\"Blue Bottle\",\"amountMax\":\"20\"}");

        JsonNode listed = read(household.viewer().get("/api/rules"));
        assertThat(listed.get("content").get(0).get("id").asString()).isEqualTo(second.toString());
        assertThat(listed.get("content").get(0).get("amountMax").asString()).isEqualTo("20.0000");
        assertThat(listed.get("content").get(1).get("categoryName").asString()).isEqualTo("Food");

        ApiResponse reordered =
                household
                        .member()
                        .put(
                                "/api/rules/order",
                                "{\"ids\":[\"" + first + "\",\"" + second + "\"]}");

        assertThat(reordered.status()).as(reordered.body()).isEqualTo(200);
        assertThat(read(reordered).get("content").get(0).get("id").asString())
                .isEqualTo(first.toString());
        assertThat(
                        household
                                .owner()
                                .put("/api/rules/order", "{\"ids\":[\"" + first + "\"]}")
                                .stringField("code"))
                .as("a list missing a rule is a stale list")
                .isEqualTo("stale-version");
    }

    @Test
    void a_rule_needs_something_to_do_and_a_category_of_this_household_that_is_not_archived() {
        Household household = seedHousehold();
        UUID old = createCategory(household.owner(), "Old", "EXPENSE", null);
        household.owner().post("/api/categories/" + old + "/archive", null);

        ApiResponse nothing =
                household
                        .owner()
                        .post("/api/rules", "{\"matchKind\":\"EXACT\",\"matchText\":\"x\"}");
        ApiResponse archived =
                household
                        .owner()
                        .post(
                                "/api/rules",
                                "{\"matchKind\":\"EXACT\",\"matchText\":\"x\",\"categoryId\":\""
                                        + old
                                        + "\"}");
        ApiResponse unknown =
                household
                        .owner()
                        .post(
                                "/api/rules",
                                "{\"matchKind\":\"EXACT\",\"matchText\":\"x\",\"categoryId\":\""
                                        + UUID.randomUUID()
                                        + "\"}");
        ApiResponse blank =
                household
                        .owner()
                        .post(
                                "/api/rules",
                                "{\"matchKind\":\"EXACT\",\"matchText\":\"   \","
                                        + "\"renameTo\":\"y\"}");
        ApiResponse backwards =
                household
                        .owner()
                        .post(
                                "/api/rules",
                                "{\"matchKind\":\"EXACT\",\"matchText\":\"x\",\"renameTo\":\"y\","
                                        + "\"amountMin\":\"10\",\"amountMax\":\"5\"}");

        assertThat(nothing.status()).isEqualTo(400);
        assertThat(archived.status()).isEqualTo(400);
        assertThat(unknown.status()).isEqualTo(404);
        assertThat(blank.status()).isEqualTo(400);
        assertThat(backwards.status()).isEqualTo(400);
        assertThat(count("payee_rules")).isZero();
    }

    @Test
    void an_edit_needs_the_version_read_and_replaces_every_field() {
        Household household = seedHousehold();
        UUID rule = createRule(household.owner(), ruleBody("CONTAINS", "kroger", null));

        ApiResponse stale =
                household
                        .owner()
                        .patch(
                                "/api/rules/" + rule,
                                "{\"matchKind\":\"EXACT\",\"matchText\":\"KROGER\","
                                        + "\"renameTo\":\"Kroger\",\"version\":7}");
        ApiResponse edited =
                household
                        .owner()
                        .patch(
                                "/api/rules/" + rule,
                                "{\"matchKind\":\"EXACT\",\"matchText\":\"KROGER\","
                                        + "\"renameTo\":\"Kroger\",\"version\":0}");

        assertThat(stale.stringField("code")).isEqualTo("stale-version");
        assertThat(edited.status()).as(edited.body()).isEqualTo(200);
        assertThat(edited.stringField("matchKind")).isEqualTo("EXACT");
        assertThat(edited.stringField("renameTo")).isEqualTo("Kroger");
        assertThat(household.owner().delete("/api/rules/" + rule).status()).isEqualTo(204);
        assertThat(household.owner().delete("/api/rules/" + rule).status()).isEqualTo(404);
    }

    // ----------------------------------------------------------------------------- roles

    @ParameterizedTest(name = "{0}")
    @MethodSource("writes")
    void a_viewer_may_change_nothing(AuthorizationIT.Endpoint endpoint) {
        Household household = seedHousehold();

        ApiResponse response = endpoint.callWith(household.viewer());

        assertThat(response.status()).isEqualTo(403);
        assertThat(response.stringField("code")).isEqualTo("read-only-role");
    }

    @Test
    void a_viewer_cannot_change_a_rule_that_exists_either() {
        Household household = seedHousehold();
        UUID rule = createRule(household.owner(), ruleBody("CONTAINS", "kroger", null));

        assertThat(household.viewer().delete("/api/rules/" + rule).status()).isEqualTo(403);
        assertThat(household.viewer().post("/api/rules/" + rule + "/apply", null).status())
                .isEqualTo(403);
        assertThat(count("payee_rules")).isEqualTo(1);
    }

    // ---------------------------------------------------------------------------- on import

    @Test
    void an_import_files_and_renames_new_rows_and_the_preview_says_which() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", "2211");
        UUID groceries = createCategory(household.owner(), "Food", "EXPENSE", null);
        createRule(
                household.owner(),
                "{\"matchKind\":\"CONTAINS\",\"matchText\":\"kroger\",\"categoryId\":\""
                        + groceries
                        + "\",\"renameTo\":\"Kroger\"}");
        byte[] file = utf8(CSV);

        ApiResponse previewed = preview(household.owner(), account, "CSV", file, CSV_OPTIONS);
        JsonNode rules = read(previewed).get("rules");

        assertThat(rules).hasSize(1);
        assertThat(rules.get(0).get("payeeName").asString()).isEqualTo("KROGER #123");
        assertThat(rules.get(0).get("categoryName").asString()).isEqualTo("Food");
        assertThat(rules.get(0).get("renameTo").asString()).isEqualTo("Kroger");
        assertThat(count("transactions")).as("a preview writes nothing").isZero();

        ApiResponse committed =
                commit(
                        household.owner(),
                        account,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        previewed.stringField("previewDigest"),
                        null);

        assertThat(committed.status()).as(committed.body()).isEqualTo(201);
        List<Map<String, Object>> rows = ledger();
        assertThat(rows.get(0))
                .containsEntry("payee", "Kroger")
                .containsEntry("category_id", groceries);
        assertThat(rows.get(1).get("category_id")).isNull();
        assertThat(household.owner().get("/api/accounts/" + account).stringField("balance"))
                .as("a rule moves no money: the balance is the preview's")
                .isEqualTo(previewed.stringField("balanceAfter"));
    }

    @Test
    void a_row_left_out_in_the_review_is_saved_as_the_file_has_it() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", "2211");
        UUID groceries = createCategory(household.owner(), "Food", "EXPENSE", null);
        createRule(
                household.owner(),
                "{\"matchKind\":\"CONTAINS\",\"matchText\":\"kroger\",\"categoryId\":\""
                        + groceries
                        + "\",\"renameTo\":\"Kroger\"}");
        byte[] file = utf8(CSV);
        ApiResponse previewed = preview(household.owner(), account, "CSV", file, CSV_OPTIONS);
        int row = read(previewed).get("rules").get(0).get("row").asInt();

        ApiResponse committed =
                commit(
                        household.owner(),
                        account,
                        "CSV",
                        file,
                        CSV_OPTIONS,
                        previewed.stringField("previewDigest"),
                        "\"skipRules\":[" + row + "]");

        assertThat(committed.status()).as(committed.body()).isEqualTo(201);
        assertThat(ledger().get(0))
                .containsEntry("payee", "KROGER #123")
                .containsEntry("category_id", null);
    }

    @Test
    void the_first_rule_in_order_wins_on_import() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", "2211");
        UUID food = createCategory(household.owner(), "Food", "EXPENSE", null);
        UUID shops = createCategory(household.owner(), "Shops", "EXPENSE", null);
        createRule(
                household.owner(),
                "{\"matchKind\":\"CONTAINS\",\"matchText\":\"o\",\"categoryId\":\""
                        + shops
                        + "\"}");
        // Created second, so it is first.
        createRule(
                household.owner(),
                "{\"matchKind\":\"STARTS_WITH\",\"matchText\":\"kroger\",\"categoryId\":\""
                        + food
                        + "\"}");

        previewThenCommit(household.owner(), account, "CSV", utf8(CSV), CSV_OPTIONS);

        List<Map<String, Object>> rows = ledger();
        assertThat(rows.get(0))
                .containsEntry("payee", "KROGER #123")
                .containsEntry("category_id", food);
        assertThat(rows.get(1).get("category_id")).as("BLUE BOTTLE contains an o").isEqualTo(shops);
    }

    @Test
    void a_payee_rule_from_the_check_in_carries_over_and_files_new_rows() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", "2211");
        UUID food = createCategory(household.owner(), "Food", "EXPENSE", null);
        UUID payee = UUID.randomUUID();
        UUID householdId = jdbc.queryForObject("SELECT id FROM households", UUID.class);
        jdbc.update(
                "INSERT INTO payees (id, household_id, name) VALUES (?, ?, 'kroger #123')",
                payee,
                householdId);
        // The shape the check-in (and the previous release) writes.
        jdbc.update(
                "INSERT INTO payee_rules (id, household_id, payee_id, category_id)"
                        + " VALUES (gen_random_uuid(), ?, ?, ?)",
                householdId,
                payee,
                food);

        JsonNode listed = read(household.owner().get("/api/rules")).get("content").get(0);
        previewThenCommit(household.owner(), account, "CSV", utf8(CSV), CSV_OPTIONS);

        assertThat(listed.get("matchKind").asString()).isEqualTo("EXACT");
        assertThat(listed.get("matchText").asString()).isEqualTo("kroger #123");
        assertThat(ledger().get(0)).containsEntry("category_id", food);
        assertThat(household.owner().get("/api/payee-rules").body())
                .as("a phone a release behind still lists it")
                .contains("kroger #123");
    }

    // ------------------------------------------------------------------ apply to past rows

    @Test
    void apply_to_past_rows_files_only_rows_that_still_need_a_category_and_undo_puts_them_back() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", "2211");
        UUID food = createCategory(household.owner(), "Food", "EXPENSE", null);
        UUID other = createCategory(household.owner(), "Odds and ends", "EXPENSE", null);
        List<String> ids = new ArrayList<>();
        ids.add(transaction(household.owner(), account, "-10.00", "KROGER #1", null));
        ids.add(transaction(household.owner(), account, "-20.00", "KROGER #2", null));
        String filed = transaction(household.owner(), account, "-30.00", "KROGER #3", other);
        String balanceBefore =
                household.owner().get("/api/accounts/" + account).stringField("balance");
        UUID rule =
                createRule(
                        household.owner(),
                        "{\"matchKind\":\"CONTAINS\",\"matchText\":\"kroger\",\"categoryId\":\""
                                + food
                                + "\",\"renameTo\":\"Kroger\"}");

        JsonNode previewed =
                read(household.member().post("/api/rules/" + rule + "/apply-preview", null));
        assertThat(previewed.get("count").asInt()).isEqualTo(2);
        assertThat(count("rule_runs")).as("a preview writes nothing").isZero();

        ApiResponse applied = household.member().post("/api/rules/" + rule + "/apply", null);
        assertThat(applied.status()).as(applied.body()).isEqualTo(200);
        assertThat(applied.numberField("filed")).isEqualTo(2);
        assertThat(categoryOf(ids.get(0))).isEqualTo(food);
        assertThat(payeeOf(ids.get(1))).isEqualTo("Kroger");
        assertThat(categoryOf(filed)).as("a row someone filed is never changed").isEqualTo(other);
        assertThat(payeeOf(filed)).isEqualTo("KROGER #3");
        assertThat(household.owner().get("/api/accounts/" + account).stringField("balance"))
                .as("a rule moves no money")
                .isEqualTo(balanceBefore);
        assertThat(
                        read(household.owner().get("/api/rules"))
                                .get("content")
                                .get(0)
                                .get("lastRun")
                                .get("filed")
                                .asInt())
                .isEqualTo(2);

        // Somebody refiles one by hand; undo leaves it.
        jdbc.update(
                "UPDATE transactions SET category_id = ? WHERE id = ?::uuid", other, ids.get(1));
        ApiResponse undone =
                household
                        .owner()
                        .post("/api/rule-runs/" + applied.stringField("id") + "/undo", null);

        assertThat(undone.status()).as(undone.body()).isEqualTo(200);
        assertThat(undone.numberField("restored")).isEqualTo(1);
        assertThat(undone.numberField("leftAlone")).isEqualTo(1);
        assertThat(categoryOf(ids.get(0))).isNull();
        assertThat(payeeOf(ids.get(0))).isEqualTo("KROGER #1");
        assertThat(categoryOf(ids.get(1))).isEqualTo(other);
        assertThat(
                        household
                                .owner()
                                .post("/api/rule-runs/" + applied.stringField("id") + "/undo", null)
                                .status())
                .as("a run is undone once")
                .isEqualTo(409);
    }

    @Test
    void apply_to_past_rows_leaves_a_row_a_higher_rule_claims() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", "2211");
        UUID food = createCategory(household.owner(), "Food", "EXPENSE", null);
        String row = transaction(household.owner(), account, "-10.00", "KROGER #1", null);
        UUID lower =
                createRule(
                        household.owner(),
                        "{\"matchKind\":\"CONTAINS\",\"matchText\":\"kroger\",\"categoryId\":\""
                                + food
                                + "\"}");
        createRule(
                household.owner(),
                "{\"matchKind\":\"EXACT\",\"matchText\":\"kroger #1\",\"renameTo\":\"K\"}");

        ApiResponse applied = household.owner().post("/api/rules/" + lower + "/apply", null);

        assertThat(applied.numberField("filed")).isZero();
        assertThat(categoryOf(row)).isNull();
    }

    @Test
    void another_households_ids_are_not_found() {
        Household household = seedHousehold();
        UUID unknown = UUID.randomUUID();

        assertThat(household.owner().post("/api/rules/" + unknown + "/apply", null).status())
                .isEqualTo(404);
        assertThat(household.owner().post("/api/rule-runs/" + unknown + "/undo", null).status())
                .isEqualTo(404);
        assertThat(
                        household
                                .owner()
                                .post(
                                        "/api/rules",
                                        "{\"matchKind\":\"EXACT\",\"matchText\":\"x\","
                                                + "\"renameTo\":\"y\",\"accountId\":\""
                                                + unknown
                                                + "\"}")
                                .status())
                .isEqualTo(404);
    }

    @Test
    void apply_to_past_rows_leaves_a_split_row_whose_lines_carry_its_categories() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", "2211");
        UUID food = createCategory(household.owner(), "Food", "EXPENSE", null);
        UUID home = createCategory(household.owner(), "Household goods", "EXPENSE", null);
        String plain = transaction(household.owner(), account, "-10.00", "KROGER #1", null);
        String split = transaction(household.owner(), account, "-30.00", "KROGER #2", null);
        // One line with no category: the row still "needs a category" in the ledger, yet it has
        // no category of its own to give, so a rule must leave it.
        ApiResponse divided =
                household
                        .owner()
                        .patch(
                                "/api/transactions/" + split,
                                "{\"version\":0,\"splits\":[{\"amount\":\"-20.00\",\"categoryId\":\""
                                        + home
                                        + "\"},{\"amount\":\"-10.00\",\"categoryId\":null}]}");
        assertThat(divided.status()).as(divided.body()).isEqualTo(200);
        String balanceBefore =
                household.owner().get("/api/accounts/" + account).stringField("balance");
        UUID rule =
                createRule(
                        household.owner(),
                        "{\"matchKind\":\"CONTAINS\",\"matchText\":\"kroger\",\"categoryId\":\""
                                + food
                                + "\"}");

        JsonNode previewed =
                read(household.owner().post("/api/rules/" + rule + "/apply-preview", null));
        assertThat(previewed.get("count").asInt()).as("only the unsplit row").isEqualTo(1);
        ApiResponse applied = household.owner().post("/api/rules/" + rule + "/apply", null);

        assertThat(applied.status()).as(applied.body()).isEqualTo(200);
        assertThat(applied.numberField("filed")).isEqualTo(1);
        assertThat(categoryOf(plain)).isEqualTo(food);
        assertThat(categoryOf(split)).as("a split row keeps no category of its own").isNull();
        assertThat(
                        jdbc.queryForList(
                                "SELECT category_id FROM transaction_splits"
                                        + " WHERE transaction_id = ?::uuid ORDER BY position",
                                UUID.class,
                                split))
                .as("its lines are as the person left them")
                .containsExactly(home, null);
        assertThat(household.owner().get("/api/accounts/" + account).stringField("balance"))
                .as("a rule moves no money")
                .isEqualTo(balanceBefore);
    }

    @Test
    void undo_leaves_a_row_that_has_since_been_filed_in_an_envelope() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", "2211");
        UUID food = createCategory(household.owner(), "Food", "EXPENSE", null);
        String row = transaction(household.owner(), account, "-10.00", "KROGER #1", null);
        UUID rule =
                createRule(
                        household.owner(),
                        "{\"matchKind\":\"CONTAINS\",\"matchText\":\"kroger\",\"categoryId\":\""
                                + food
                                + "\"}");
        ApiResponse applied = household.owner().post("/api/rules/" + rule + "/apply", null);
        assertThat(applied.numberField("filed")).isEqualTo(1);
        ApiResponse envelope =
                household
                        .owner()
                        .post(
                                "/api/envelopes",
                                "{\"name\":\"Food\",\"period\":\"2026-11\",\"amount\":\"400.00\","
                                        + "\"categoryId\":\""
                                        + food
                                        + "\"}");
        assertThat(envelope.status()).as(envelope.body()).isEqualTo(201);
        ApiResponse filed =
                household
                        .owner()
                        .post(
                                "/api/envelopes/" + envelope.stringField("id") + "/entries",
                                "{\"transactionId\":\"" + row + "\"}");
        assertThat(filed.status()).as(filed.body()).isEqualTo(201);

        ApiResponse undone =
                household
                        .owner()
                        .post("/api/rule-runs/" + applied.stringField("id") + "/undo", null);

        assertThat(undone.numberField("restored")).isZero();
        assertThat(undone.numberField("leftAlone")).isEqualTo(1);
        assertThat(categoryOf(row)).as("an envelope's row keeps its category").isEqualTo(food);
    }

    // -------------------------------------------------------------------------- transports

    @ParameterizedTest(name = "{0}")
    @MethodSource("writes")
    void a_write_without_a_csrf_token_is_refused_on_the_cookie_transport(
            AuthorizationIT.Endpoint endpoint) {
        seedHousehold();

        ApiResponse refused =
                endpoint.callWith(signIn(OWNER_EMAIL, OWNER_SECRET).withoutCsrfToken());

        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.stringField("code")).isEqualTo("csrf-token-required");
        assertThat(count("payee_rules")).isZero();
    }

    @Test
    void the_bearer_transport_authorizes_identically() {
        seedHousehold();
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
        ApiClient viewersPhone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone");

        ApiResponse created = phone.post("/api/rules", ruleBody("CONTAINS", "kroger", null));

        assertThat(created.status()).as("CSRF does not apply to a bearer request").isEqualTo(201);
        assertThat(viewersPhone.get("/api/rules").status()).isEqualTo(200);
        assertThat(viewersPhone.post("/api/rules", ruleBody("CONTAINS", "aldi", null)).status())
                .as("neither transport may skip a check the other applies (ADR-0018)")
                .isEqualTo(403);
        assertThat(
                        viewersPhone
                                .post("/api/rules/" + created.stringField("id") + "/apply", null)
                                .status())
                .isEqualTo(403);
        assertThat(count("payee_rules")).isEqualTo(1);
    }

    private String transaction(
            ApiClient client, UUID account, String amount, String payee, UUID category) {
        ApiResponse created =
                client.post(
                        "/api/transactions",
                        "{\"accountId\":\""
                                + account
                                + "\",\"date\":\"2026-11-20\",\"amount\":\""
                                + amount
                                + "\",\"payeeName\":\""
                                + payee
                                + "\""
                                + (category == null ? "" : ",\"categoryId\":\"" + category + "\"")
                                + "}");
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.stringField("id");
    }

    private UUID categoryOf(String transaction) {
        return jdbc.queryForObject(
                "SELECT category_id FROM transactions WHERE id = ?::uuid", UUID.class, transaction);
    }

    private String payeeOf(String transaction) {
        return jdbc.queryForObject(
                "SELECT p.name FROM transactions t JOIN payees p ON p.id = t.payee_id"
                        + " WHERE t.id = ?::uuid",
                String.class,
                transaction);
    }
}
