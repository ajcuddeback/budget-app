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
 * {@code lastActivityOn} on an account (redesign API gap 3, docs/features/accounts.md): the date of
 * the newest row, a balance correction included, for the Accounts tab's *"By hand · Aug 9"*.
 * Additive: null while the account has no rows, so an older client reads the same account.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class AccountLastActivityIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static JsonNode row(ApiClient client, UUID account) throws Exception {
        for (JsonNode node : JSON.readTree(client.get("/api/accounts").body()).get("content")) {
            if (node.get("id").asString().equals(account.toString())) {
                return node;
            }
        }
        throw new AssertionError("account not listed");
    }

    @Test
    void is_null_while_the_account_has_no_rows() throws Exception {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);

        assertThat(row(household.owner(), account).get("lastActivityOn").isNull()).isTrue();
        JsonNode one = JSON.readTree(household.owner().get("/api/accounts/" + account).body());
        assertThat(one.get("lastActivityOn").isNull()).isTrue();
    }

    @Test
    void is_the_newest_rows_date_not_the_last_one_entered() throws Exception {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID other = createAccount(household.owner(), "Savings", null);
        createTransaction(household.owner(), account, "2026-08-09", "-12.5000", null);
        createTransaction(household.owner(), account, "2026-08-02", "-3.0000", null);
        createTransaction(household.owner(), other, "2026-08-20", "-1.0000", null);

        assertThat(row(household.owner(), account).get("lastActivityOn").asString())
                .isEqualTo("2026-08-09");
        assertThat(row(household.viewer(), other).get("lastActivityOn").asString())
                .isEqualTo("2026-08-20");
        JsonNode one = JSON.readTree(household.owner().get("/api/accounts/" + account).body());
        assertThat(one.get("lastActivityOn").asString()).isEqualTo("2026-08-09");
    }

    @Test
    void counts_a_balance_correction() throws Exception {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        createTransaction(household.owner(), account, "2026-01-05", "-12.5000", null);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);

        ApiResponse corrected =
                household
                        .owner()
                        .post(
                                "/api/accounts/" + account + "/balance-corrections",
                                BalanceCorrectionIT.body("50", today, null));

        assertThat(corrected.status()).as(corrected.body()).isEqualTo(201);
        assertThat(row(household.owner(), account).get("lastActivityOn").asString())
                .isEqualTo(today.toString());
        assertThat(accountBalance(household.owner(), account)).isEqualByComparingTo("50.0000");
    }

    @Test
    void leaves_out_a_post_dated_row_until_its_day() throws Exception {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        createTransaction(
                household.owner(), account, today.minusDays(3).toString(), "-4.0000", null);
        createTransaction(
                household.owner(), account, today.plusDays(30).toString(), "-9.0000", null);

        assertThat(row(household.owner(), account).get("lastActivityOn").asString())
                .isEqualTo(today.minusDays(3).toString());
        JsonNode one = JSON.readTree(household.owner().get("/api/accounts/" + account).body());
        assertThat(one.get("lastActivityOn").asString()).isEqualTo(today.minusDays(3).toString());
    }
}
