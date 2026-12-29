package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * <b>Another household's rules never reach the Rules page</b> (#196, docs/features/rules.md).
 *
 * <p>{@code RuleOverviewIT} seeds one household, so a read that dropped its {@code household_id}
 * filter would pass it. This seeds a second household, in plain SQL as {@code
 * AccountCrossHouseholdIT} does (the same singleton index dropped and restored), with a category
 * rule, a bill's statement name, a remembered bank-row answer and recent rows whose payee our own
 * rules would match. None of it may show in the owner's overview or summary, on either transport,
 * and the per-name routes answer {@code 404} for their bill and their name, never {@code 403}.
 */
class RuleCrossHouseholdIT extends ApiTestBase {

    private static final String THEIR_HOUSEHOLD = "Hopper";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = ?", THEIR_HOUSEHOLD);
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    private record Theirs(UUID bill, UUID name) {}

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    /** Our own rule and bill name, both matching their payee's text. */
    private UUID ourRulesMatchingTheirs(ApiClient owner) {
        ApiResponse rule =
                owner.post(
                        "/api/rules",
                        "{\"matchKind\":\"CONTAINS\",\"matchText\":\"hopper\","
                                + "\"renameTo\":\"Ours\"}");
        assertThat(rule.status()).as(rule.body()).isEqualTo(201);
        ApiResponse bill =
                owner.post(
                        "/api/bills",
                        "{\"name\":\"Ours\",\"expectedAmount\":\"9.00\","
                                + "\"schedule\":{\"kind\":\"MONTHLY\",\"dayOfMonth\":5}}");
        assertThat(bill.status()).as(bill.body()).isEqualTo(201);
        UUID ours = UUID.fromString(bill.stringField("id"));
        ApiResponse named =
                owner.put(
                        "/api/bills/" + ours + "/statement-names",
                        "{\"names\":[{\"matchText\":\"HOPPER\"}]}");
        assertThat(named.status()).as(named.body()).isEqualTo(200);
        return ours;
    }

    private void assertNothingOfTheirs(ApiClient client) {
        ApiResponse overview = client.get("/api/rules/overview");
        ApiResponse summary = client.get("/api/rules/summary");
        assertThat(overview.status()).as(overview.body()).isEqualTo(200);
        assertThat(summary.status()).as(summary.body()).isEqualTo(200);
        JsonNode read = JSON.readTree(overview.body());

        assertThat(overview.body())
                .doesNotContain("THEIR SECRET")
                .doesNotContain("Their bill")
                .doesNotContain("HOPPER SECRET SHOP");
        assertThat(read.get("categorise")).hasSize(1);
        assertThat(read.get("categorise").get(0).get("recent").get("count").asInt())
                .as("their rows are not ours to match")
                .isZero();
        assertThat(read.get("bills")).hasSize(1);
        assertThat(read.get("bills").get(0).get("recent").get("count").asInt()).isZero();
        assertThat(read.get("bankRows")).isEmpty();
        assertThat(JSON.readTree(summary.body()).get("count").asInt())
                .as("our rule and our name; none of theirs, and no bank of theirs")
                .isEqualTo(2);
    }

    @Test
    void the_overview_and_summary_hold_nothing_of_another_household_on_the_cookie() {
        Household home = seedHousehold();
        ourRulesMatchingTheirs(home.owner());
        seedASecondHouseholdWithRules();

        assertNothingOfTheirs(home.owner());
    }

    @Test
    void the_overview_and_summary_hold_nothing_of_another_household_on_a_bearer() {
        seedHousehold();
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
        ourRulesMatchingTheirs(phone);
        seedASecondHouseholdWithRules();

        assertNothingOfTheirs(phone);
    }

    @Test
    void a_bank_connection_of_theirs_does_not_list_rules_for_us() {
        Household home = seedHousehold();
        seedASecondHouseholdWithRules();

        JsonNode summary = JSON.readTree(home.owner().get("/api/rules/summary").body());

        assertThat(summary.get("listed").asBoolean()).isFalse();
        assertThat(summary.get("count").asInt()).isZero();
    }

    @Test
    void their_bill_and_their_name_answer_404_and_are_left_alone() {
        Household home = seedHousehold();
        UUID ours = ourRulesMatchingTheirs(home.owner());
        Theirs theirs = seedASecondHouseholdWithRules();
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
        String theirPath = "/api/bills/" + theirs.bill() + "/statement-names/" + theirs.name();
        String mixedPath = "/api/bills/" + ours + "/statement-names/" + theirs.name();

        for (ApiClient client : new ApiClient[] {home.owner(), phone}) {
            for (String path : new String[] {theirPath, mixedPath}) {
                ApiResponse edited = client.patch(path, "{\"matchText\":\"MINE NOW\"}");
                ApiResponse removed = client.delete(path);
                assertThat(edited.status()).as(path).isEqualTo(404);
                assertThat(edited.stringField("code")).isEqualTo("not-found");
                assertThat(removed.status()).as(path).isEqualTo(404);
            }
        }
        assertThat(
                        jdbc.queryForObject(
                                "SELECT match_text FROM bill_statement_names WHERE id = ?",
                                String.class,
                                theirs.name()))
                .isEqualTo("HOPPER SECRET SHOP");
    }

    @Test
    void really_has_two_households_in_the_database() {
        seedHousehold();
        seedASecondHouseholdWithRules();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM households", Long.class))
                .isEqualTo(2L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bank_row_answers", Long.class))
                .isEqualTo(1L);
    }

    /**
     * A household with a bank connection, a category rule, a bill with a statement name, a recent
     * row whose payee our rules match, and a remembered answer about it. Plain SQL, as {@code
     * AccountCrossHouseholdIT} explains: the API and repositories are what is under test.
     */
    private Theirs seedASecondHouseholdWithRules() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        UUID payee = UUID.randomUUID();
        UUID row = UUID.randomUUID();
        UUID bill = UUID.randomUUID();
        UUID name = UUID.randomUUID();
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
                                            + " VALUES (?, ?, 'USD')",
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
                                    INSERT INTO accounts (id, household_id, name, last_four, type,
                                                          currency, opening_balance)
                                    VALUES (?, ?, 'Grace''s checking', '9999', 'CHECKING', 'USD',
                                            100.0000)
                                    """,
                                    account,
                                    household);
                            jdbc.update(
                                    "INSERT INTO payees (id, household_id, name)"
                                            + " VALUES (?, ?, 'HOPPER SECRET SHOP')",
                                    payee,
                                    household);
                            jdbc.update(
                                    """
                                    INSERT INTO transactions (id, household_id, account_id, date,
                                                              amount, payee_id)
                                    VALUES (?, ?, ?, ?, -12.0000, ?)
                                    """,
                                    row,
                                    household,
                                    account,
                                    today().minusDays(2),
                                    payee);
                            jdbc.update(
                                    """
                                    INSERT INTO payee_rules (id, household_id, match_kind,
                                                             match_text, rename_to, position)
                                    VALUES (?, ?, 'CONTAINS', 'THEIR SECRET', 'Theirs', 0)
                                    """,
                                    UUID.randomUUID(),
                                    household);
                            jdbc.update(
                                    """
                                    INSERT INTO bills (id, household_id, name, expected_amount,
                                                       schedule, day_of_month)
                                    VALUES (?, ?, 'Their bill', 12.0000, 'MONTHLY', 5)
                                    """,
                                    bill,
                                    household);
                            jdbc.update(
                                    """
                                    INSERT INTO bill_statement_names (id, household_id, bill_id,
                                                                      match_kind, match_text)
                                    VALUES (?, ?, ?, 'CONTAINS', 'HOPPER SECRET SHOP')
                                    """,
                                    name,
                                    household,
                                    bill);
                            jdbc.update(
                                    "INSERT INTO bank_row_answers (id, household_id,"
                                            + " transaction_id, answer)"
                                            + " VALUES (gen_random_uuid(), ?, ?, 'NONE')",
                                    household,
                                    row);
                            jdbc.update(
                                    "INSERT INTO bank_connections (id, household_id, provider,"
                                            + " secret, nonce, key_id, status, suspend_reason,"
                                            + " confirmed_marker, created_by)"
                                            + " VALUES (?, ?, 'SIMPLEFIN', '\\x00'::bytea,"
                                            + " decode(repeat('00', 12), 'hex'), 'k1',"
                                            + " 'SUSPENDED', 'RESTORED', gen_random_uuid(), ?)",
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                        });
        return new Theirs(bill, name);
    }
}
