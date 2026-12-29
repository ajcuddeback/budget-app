package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Correct balance (#133, docs/features/accounts.md): one marked ledger row for the difference
 * between what Nightjar Budget holds and what the bank says. Every test asserts the ACCOUNT BALANCE
 * through {@code GET /api/accounts/{id}} (CLAUDE.md rule 13), not only the row.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BalanceCorrectionIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    static String body(String stated, LocalDate asOf, String note) {
        return "{\"statedBalance\":%s%s%s}"
                .formatted(
                        "\"" + stated + "\"",
                        asOf == null ? "" : ",\"asOf\":\"" + asOf + "\"",
                        note == null ? "" : ",\"note\":\"" + note + "\"");
    }

    private static String path(UUID account) {
        return "/api/accounts/" + account + "/balance-corrections";
    }

    private long rows() {
        return jdbc.queryForObject("SELECT count(*) FROM transactions", Long.class);
    }

    private static JsonNode json(ApiResponse response) throws Exception {
        return JSON.readTree(response.body());
    }

    @Test
    void records_one_row_for_the_difference_and_the_balance_matches_the_bank() throws Exception {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);

        ApiResponse response = household.owner().post(path(account), body("250.5", null, "bank"));

        assertThat(response.status()).as(response.body()).isEqualTo(201);
        JsonNode node = json(response);
        assertThat(node.get("currency").asString()).isEqualTo("GBP");
        assertThat(node.get("asOf").asString()).isEqualTo(today().toString());
        assertThat(node.get("balanceAsOf").asString()).isEqualTo("100.0000");
        assertThat(node.get("statedBalance").asString()).isEqualTo("250.5000");
        assertThat(node.get("difference").asString()).isEqualTo("150.5000");
        assertThat(node.get("balance").asString()).isEqualTo("250.5000");
        assertThat(node.get("laterEntries").asBoolean()).isFalse();
        JsonNode row = node.get("transaction");
        assertThat(row.get("balanceCorrection").asBoolean()).isTrue();
        assertThat(row.get("status").asString()).isEqualTo("CLEARED");
        assertThat(row.get("payeeId").isNull()).isTrue();
        assertThat(row.get("categoryId").isNull()).isTrue();
        assertThat(row.get("note").asString()).isEqualTo("bank");
        assertThat(response.header("Location"))
                .contains("/api/transactions/" + row.get("id").asString());
        assertThat(accountBalance(household.owner(), account)).isEqualByComparingTo("250.5000");
        assertThat(rows()).isEqualTo(1);
    }

    @Test
    void works_the_same_over_a_bearer_token() throws Exception {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Pixel");

        ApiResponse response = phone.post(path(account), body("40", null, null));

        assertThat(response.status()).as(response.body()).isEqualTo(201);
        assertThat(json(response).get("difference").asString()).isEqualTo("-60.0000");
        assertThat(accountBalance(phone, account)).isEqualByComparingTo("40.0000");
        ApiResponse preview = phone.post(path(account) + "/preview", body("40", null, null));
        assertThat(preview.status()).isEqualTo(200);
        assertThat(json(preview).get("difference").asString()).isEqualTo("0.0000");
    }

    @Test
    void refuses_a_caller_who_is_not_signed_in() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);

        assertThat(browser().post(path(account), body("1", null, null)).status()).isEqualTo(401);
        assertThat(browser().post(path(account) + "/preview", body("1", null, null)).status())
                .isEqualTo(401);
        assertThat(rows()).isZero();
    }

    @Test
    void refuses_a_session_request_with_no_csrf_token() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);

        ApiResponse response =
                household.owner().withoutCsrfToken().post(path(account), body("1", null, null));

        assertThat(response.status()).isEqualTo(403);
        assertThat(rows()).isZero();
        assertThat(accountBalance(household.owner(), account)).isEqualByComparingTo("100.0000");
    }

    @Test
    void a_viewer_may_preview_but_not_record() throws Exception {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);

        ApiResponse preview =
                household.viewer().post(path(account) + "/preview", body("150", null, null));
        ApiResponse write = household.viewer().post(path(account), body("150", null, null));

        assertThat(preview.status()).isEqualTo(200);
        assertThat(json(preview).get("difference").asString()).isEqualTo("50.0000");
        assertThat(json(preview).get("transaction").isNull()).isTrue();
        assertThat(write.status()).isEqualTo(403);
        assertThat(rows()).isZero();
        assertThat(accountBalance(household.owner(), account)).isEqualByComparingTo("100.0000");
    }

    @Test
    void a_member_may_record() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);

        assertThat(household.member().post(path(account), body("1", null, null)).status())
                .isEqualTo(201);
    }

    @Test
    void an_account_that_is_not_the_households_is_404_and_nothing_is_written() {
        Household household = seedHousehold();
        UUID nobody = UUID.randomUUID();

        assertThat(household.owner().post(path(nobody), body("1", null, null)).status())
                .isEqualTo(404);
        assertThat(
                        household
                                .owner()
                                .post(path(nobody) + "/preview", body("1", null, null))
                                .status())
                .isEqualTo(404);
        assertThat(rows()).isZero();
    }

    @Test
    void an_archived_account_is_409() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Old", null);
        household.owner().post("/api/accounts/" + account + "/archive", null);

        ApiResponse response = household.owner().post(path(account), body("1", null, null));

        assertThat(response.status()).isEqualTo(409);
        assertThat(response.stringField("code")).isEqualTo("account-archived");
        assertThat(rows()).isZero();
    }

    @Test
    void bad_input_is_400_naming_the_field() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        String tomorrowPlus = today().plusDays(2).toString();

        String[] bodies = {
            "{\"statedBalance\":\"abc\"}",
            "{\"statedBalance\":12.5}",
            "{}",
            "{\"statedBalance\":\"1234567890123456\"}",
            "{\"statedBalance\":\"1.12345\"}",
            "{\"statedBalance\":\"1\",\"asOf\":\"" + tomorrowPlus + "\"}",
            "{\"statedBalance\":\"1\",\"asOf\":\"1800-01-01\"}",
            "{\"statedBalance\":\"1\",\"note\":\"" + "x".repeat(501) + "\"}",
            "{\"statedBalance\":\"1\",\"surprise\":true}",
        };
        for (String bad : bodies) {
            for (String suffix : new String[] {"", "/preview"}) {
                ApiResponse response = household.owner().post(path(account) + suffix, bad);
                assertThat(response.status())
                        .as(bad + suffix + " " + response.body())
                        .isEqualTo(400);
            }
        }
        assertThat(
                        household
                                .owner()
                                .post(
                                        path(account),
                                        "{\"statedBalance\":\"1\",\"asOf\":\""
                                                + tomorrowPlus
                                                + "\"}")
                                .body())
                .contains("asOf");
        assertThat(rows()).isZero();
    }

    @Test
    void tomorrow_is_allowed_for_a_household_east_of_the_server() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);

        assertThat(
                        household
                                .owner()
                                .post(path(account), body("5", today().plusDays(1), null))
                                .status())
                .isEqualTo(201);
    }

    @Test
    void a_balance_that_already_matches_is_422_and_writes_nothing() throws Exception {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);

        ApiResponse response = household.owner().post(path(account), body("100.00", null, null));

        assertThat(response.status()).isEqualTo(422);
        assertThat(response.stringField("code")).isEqualTo("balance-already-matches");
        assertThat(rows()).isZero();
        ApiResponse preview =
                household.owner().post(path(account) + "/preview", body("100", null, null));
        assertThat(preview.status()).isEqualTo(200);
        assertThat(json(preview).get("difference").asString()).isEqualTo("0.0000");
    }

    @Test
    void a_correction_too_large_to_store_is_422_never_500() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);

        ApiResponse response =
                household.owner().post(path(account), body("-999999999999999.9999", null, null));

        assertThat(response.status()).as(response.body()).isEqualTo(422);
        assertThat(response.stringField("code")).isEqualTo("balance-out-of-range");
        assertThat(rows()).isZero();
        assertThat(
                        household
                                .owner()
                                .post(
                                        path(account) + "/preview",
                                        body("-999999999999999.9999", null, null))
                                .status())
                .isEqualTo(422);
    }

    @Test
    void a_negative_stated_balance_on_a_card_is_valid() throws Exception {
        Household household = seedHousehold();
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/accounts",
                                "{\"name\":\"Visa\",\"type\":\"CREDIT_CARD\",\"currency\":\"GBP\","
                                        + "\"openingBalance\":\"0\"}");
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        UUID card = UUID.fromString(created.stringField("id"));

        ApiResponse response = household.owner().post(path(card), body("-312.40", null, null));

        assertThat(response.status()).as(response.body()).isEqualTo(201);
        assertThat(accountBalance(household.owner(), card)).isEqualByComparingTo("-312.4000");
    }

    @Test
    void rows_after_the_date_still_count_and_a_row_on_the_date_and_a_pending_row_are_included()
            throws Exception {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        LocalDate asOf = today().minusDays(10);
        createTransaction(household.owner(), account, asOf.toString(), "-30", null); // on the day
        household
                .owner()
                .post(
                        "/api/transactions",
                        "{\"accountId\":\"%s\",\"date\":\"%s\",\"amount\":\"-20\",\"status\":\"PENDING\"}"
                                .formatted(account, asOf.minusDays(1)));
        createTransaction(household.owner(), account, today().minusDays(2).toString(), "-5", null);
        // At the end of asOf: 100 - 30 - 20 = 50. The later -5 is not in that figure.

        ApiResponse preview =
                household.owner().post(path(account) + "/preview", body("80", asOf, null));
        ApiResponse response = household.owner().post(path(account), body("80", asOf, null));

        JsonNode node = json(response);
        assertThat(json(preview).get("balance").asString()).isEqualTo("75.0000");
        assertThat(node.get("balanceAsOf").asString()).isEqualTo("50.0000");
        assertThat(node.get("difference").asString()).isEqualTo("30.0000");
        assertThat(node.get("balance").asString()).isEqualTo("75.0000");
        assertThat(node.get("laterEntries").asBoolean()).isTrue();
        assertThat(accountBalance(household.owner(), account)).isEqualByComparingTo("75.0000");
    }

    @Test
    void deleting_the_correction_puts_the_balance_back() throws Exception {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        String id =
                json(household.owner().post(path(account), body("500", null, null)))
                        .get("transaction")
                        .get("id")
                        .asString();

        ApiResponse deleted = household.owner().delete("/api/transactions/" + id);

        assertThat(deleted.status()).isEqualTo(204);
        assertThat(accountBalance(household.owner(), account)).isEqualByComparingTo("100.0000");
        assertThat(rows()).isZero();
    }

    @Test
    void only_the_note_of_a_correction_can_be_edited() throws Exception {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        JsonNode row =
                json(household.owner().post(path(account), body("500", null, null)))
                        .get("transaction");
        String url = "/api/transactions/" + row.get("id").asString();

        ApiResponse noted =
                household
                        .owner()
                        .patch(
                                url,
                                "{\"version\":%d,\"note\":\"typo fixed\"}"
                                        .formatted(row.get("version").asLong()));
        assertThat(noted.status()).as(noted.body()).isEqualTo(200);
        long version = json(noted).get("version").asLong();

        for (String change :
                new String[] {
                    "\"amount\":\"1\"",
                    "\"date\":\"" + today().minusDays(1) + "\"",
                    "\"payeeName\":\"Shop\"",
                    "\"categoryId\":\"" + seededCategoryId("Groceries") + "\"",
                    "\"status\":\"PENDING\"",
                }) {
            ApiResponse refused =
                    household.owner().patch(url, "{\"version\":%d,%s}".formatted(version, change));
            assertThat(refused.status()).as(change + refused.body()).isEqualTo(409);
            assertThat(refused.stringField("code")).isEqualTo("balance-correction-fixed");
        }
        assertThat(accountBalance(household.owner(), account)).isEqualByComparingTo("500.0000");
    }

    @Test
    void a_retry_with_the_same_key_records_one_row() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);

        Retry.twice(household.owner(), "POST", path(account), body("300", null, null));

        assertThat(rows()).isEqualTo(1);
        assertThat(accountBalance(household.owner(), account)).isEqualByComparingTo("300.0000");
    }

    @Test
    void the_difference_is_recorded_in_the_database_as_a_marked_plain_row() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        household.owner().post(path(account), body("7", null, null));

        assertThat(
                        jdbc.queryForObject(
                                "SELECT balance_correction AND payee_id IS NULL AND category_id IS NULL"
                                        + " AND transfer_group_id IS NULL FROM transactions",
                                Boolean.class))
                .isTrue();
    }
}
