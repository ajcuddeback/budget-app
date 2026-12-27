package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManagerFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The ledger's 0.9.0 additions over real HTTP: the {@code source} and {@code payeeId} filters and
 * the {@code dayTotals} in the page envelope (the redesign's API gaps 4, 5 and 6).
 *
 * <p>Each filter is exercised on its own and with another, because the ledger once passed while
 * every filtered read failed ({@code docs/memory/gotchas.md}). And a request without the new
 * parameters is checked to answer exactly as before.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class TransactionLedgerIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired private EntityManagerFactory entityManagerFactory;

    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void stopCountingStatements() {
        statistics().setStatisticsEnabled(false);
    }

    // ------------------------------------------------------------------------------ source

    @Test
    void source_bank_is_only_the_rows_a_bank_sync_wrote_and_hand_is_every_other_row() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID typed = createTransaction(household.owner(), account, "2026-11-03", "-4.0000", null);
        UUID synced = bankRow(account, "2026-11-04", "-12.3400");
        UUID imported = importedRow(account, "2026-11-05", "-7.0000");

        assertThat(ids(household.owner(), "/api/transactions?source=BANK")).containsExactly(synced);
        assertThat(ids(household.owner(), "/api/transactions?source=HAND"))
                .as("a file import is not the bank's: the same line `synced` draws")
                .containsExactly(imported, typed);
        assertThat(ids(household.owner(), "/api/transactions"))
                .containsExactly(imported, synced, typed);
    }

    @Test
    void every_row_source_bank_returns_says_synced_and_no_row_source_hand_returns_does() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        createTransaction(household.owner(), account, "2026-11-03", "-4.0000", null);
        bankRow(account, "2026-11-04", "-12.3400");
        importedRow(account, "2026-11-05", "-7.0000");

        for (JsonNode row : content(household.owner(), "/api/transactions?source=BANK")) {
            assertThat(isSynced(row)).isTrue();
        }
        // `synced` is left out when false (NON_DEFAULT), so a row without it is not synced.
        for (JsonNode row : content(household.owner(), "/api/transactions?source=HAND")) {
            assertThat(isSynced(row)).isFalse();
        }
    }

    @Test
    void source_narrows_with_the_other_filters_rather_than_replacing_them() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID savings = createAccount(household.owner(), "Savings", null);
        UUID wanted = bankRow(current, "2026-11-04", "-12.3400");
        bankRow(savings, "2026-11-04", "-1.0000");
        createTransaction(household.owner(), current, "2026-11-04", "-3.0000", null);

        assertThat(
                        ids(
                                household.owner(),
                                "/api/transactions?source=BANK&accountId="
                                        + current
                                        + "&uncategorised=true&from=2026-11-01&to=2026-11-30"))
                .containsExactly(wanted);
    }

    @Test
    void an_unknown_source_is_a_400_naming_the_parameter() {
        Household household = seedHousehold();

        ApiResponse refused = household.owner().get("/api/transactions?source=CARD");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("\"field\":\"source\"");
    }

    // ------------------------------------------------------------------------------ payee

    @Test
    void payee_id_returns_only_that_payees_rows() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        UUID first = paidTo(household.owner(), account, "2026-11-01", "-3.0000", "Corner Shop");
        UUID second = paidTo(household.owner(), account, "2026-11-08", "-4.5000", "corner shop");
        paidTo(household.owner(), account, "2026-11-09", "-9.0000", "Bakery");
        UUID payee = payeeOf(household.owner(), first);

        assertThat(ids(household.viewer(), "/api/transactions?payeeId=" + payee))
                .as("one payee, matched case-insensitively when it was recorded")
                .containsExactly(second, first);
    }

    @Test
    void payee_id_narrows_with_the_account_filter() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID savings = createAccount(household.owner(), "Savings", null);
        UUID wanted = paidTo(household.owner(), current, "2026-11-01", "-3.0000", "Corner Shop");
        paidTo(household.owner(), savings, "2026-11-02", "-4.0000", "Corner Shop");
        UUID payee = payeeOf(household.owner(), wanted);

        assertThat(
                        ids(
                                household.owner(),
                                "/api/transactions?payeeId=" + payee + "&accountId=" + current))
                .containsExactly(wanted);
    }

    @Test
    void a_payee_that_is_not_the_households_is_a_404() {
        Household household = seedHousehold();

        ApiResponse refused =
                household.owner().get("/api/transactions?payeeId=" + UUID.randomUUID());

        assertThat(refused.status()).isEqualTo(404);
    }

    @Test
    void another_households_payee_is_a_404_and_its_rows_are_never_returned() {
        Household household = seedHousehold();
        createAccount(household.owner(), "Current", null);
        UUID theirPayee = seedASecondHouseholdWithAPayee();

        ApiResponse refused = household.owner().get("/api/transactions?payeeId=" + theirPayee);

        assertThat(refused.status())
                .as("indistinguishable from a payee that never existed")
                .isEqualTo(404);
        assertThat(household.owner().get("/api/transactions").numberField("totalElements"))
                .isZero();
    }

    @Test
    void a_malformed_payee_id_is_a_400_naming_the_parameter() {
        Household household = seedHousehold();

        ApiResponse refused = household.owner().get("/api/transactions?payeeId=not-an-id");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("\"field\":\"payeeId\"");
    }

    // ------------------------------------------------------------------------------ day totals

    @Test
    void each_day_on_the_page_carries_its_total_to_the_cent_newest_first() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        createTransaction(household.owner(), account, "2026-11-03", "-10.1000", null);
        createTransaction(household.owner(), account, "2026-11-03", "-5.0500", null);
        createTransaction(household.owner(), account, "2026-11-03", "2.0000", null);
        createTransaction(household.owner(), account, "2026-11-02", "-0.0100", null);

        JsonNode days = page(household.viewer(), "/api/transactions").get("dayTotals");

        assertThat(days).hasSize(2);
        assertThat(days.get(0).get("date").asString()).isEqualTo("2026-11-03");
        assertThat(days.get(0).get("total").asString()).isEqualTo("-13.1500");
        assertThat(days.get(0).get("currency").asString()).isEqualTo("GBP");
        assertThat(days.get(1).get("date").asString()).isEqualTo("2026-11-02");
        assertThat(days.get(1).get("total").asString()).isEqualTo("-0.0100");
    }

    @Test
    void a_total_is_a_json_string_never_a_number() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        createTransaction(household.owner(), account, "2026-11-03", "-1234.5678", null);

        String body = household.owner().get("/api/transactions").body();

        assertThat(body).contains("\"total\":\"-1234.5678\"");
    }

    @Test
    void a_day_split_across_two_pages_shows_the_whole_days_total_on_both() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        createTransaction(household.owner(), account, "2026-11-03", "-1.0000", null);
        createTransaction(household.owner(), account, "2026-11-03", "-2.0000", null);
        createTransaction(household.owner(), account, "2026-11-03", "-4.0000", null);

        JsonNode first = page(household.owner(), "/api/transactions?size=2&page=0");
        JsonNode second = page(household.owner(), "/api/transactions?size=2&page=1");

        assertThat(first.get("content")).hasSize(2);
        assertThat(first.get("dayTotals").get(0).get("total").asString()).isEqualTo("-7.0000");
        assertThat(first.get("pageTotal").asString())
                .as("the page's own total still sums only the page")
                .isNotEqualTo("-7.0000");
        assertThat(second.get("content")).hasSize(1);
        assertThat(second.get("dayTotals").get(0).get("total").asString()).isEqualTo("-7.0000");
    }

    @Test
    void a_days_total_counts_only_the_rows_the_filters_match() {
        Household household = seedHousehold();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID savings = createAccount(household.owner(), "Savings", null);
        createTransaction(household.owner(), current, "2026-11-03", "-1.2500", null);
        createTransaction(
                household.owner(), current, "2026-11-03", "-3.0000", seededCategoryId("Groceries"));
        createTransaction(household.owner(), savings, "2026-11-03", "-100.0000", null);

        JsonNode days =
                page(
                                household.owner(),
                                "/api/transactions?accountId=" + current + "&uncategorised=true")
                        .get("dayTotals");

        assertThat(days).hasSize(1);
        assertThat(days.get(0).get("total").asString()).isEqualTo("-1.2500");
    }

    @Test
    void a_day_that_mixes_currencies_has_no_total_rather_than_a_converted_one() {
        Household household = seedHousehold();
        UUID pounds = createAccount(household.owner(), "Current", null);
        UUID dollars = account(household.owner(), "Travel", "USD");
        createTransaction(household.owner(), pounds, "2026-11-03", "-1.0000", null);
        createTransaction(household.owner(), dollars, "2026-11-03", "-2.0000", null);
        createTransaction(household.owner(), dollars, "2026-11-02", "-3.0000", null);

        JsonNode days = page(household.owner(), "/api/transactions").get("dayTotals");

        assertThat(days.get(0).get("date").asString()).isEqualTo("2026-11-03");
        assertThat(days.get(0).get("total").isNull()).isTrue();
        assertThat(days.get(0).get("currency").isNull()).isTrue();
        assertThat(days.get(1).get("total").asString()).isEqualTo("-3.0000");
        assertThat(days.get(1).get("currency").asString()).isEqualTo("USD");
    }

    @Test
    void an_empty_page_has_no_day_totals() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        createTransaction(household.owner(), account, "2026-11-03", "-1.0000", null);

        assertThat(page(household.owner(), "/api/transactions?page=5").get("dayTotals")).isEmpty();
        assertThat(page(household.owner(), "/api/transactions?source=BANK").get("dayTotals"))
                .isEmpty();
    }

    @Test
    void another_households_rows_on_the_same_day_are_never_in_a_total() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        createTransaction(household.owner(), account, "2026-08-01", "-1.0000", null);
        seedASecondHouseholdWithAPayee();

        JsonNode days = page(household.owner(), "/api/transactions").get("dayTotals");

        assertThat(days).hasSize(1);
        assertThat(days.get(0).get("total").asString()).isEqualTo("-1.0000");
    }

    // ---------------------------------------------------------------- unchanged, and bounded

    @Test
    void without_the_new_parameters_the_ledger_answers_as_it_did_with_day_totals_added() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        createTransaction(household.owner(), account, "2026-11-03", "-4.0000", null);
        bankRow(account, "2026-11-04", "-12.3400");

        JsonNode page = page(household.owner(), "/api/transactions");

        List<String> fields = new ArrayList<>();
        page.propertyNames().forEach(fields::add);
        assertThat(fields)
                .containsExactly(
                        "content",
                        "pageTotal",
                        "pageTotalCurrency",
                        "page",
                        "size",
                        "totalElements",
                        "totalPages",
                        "tagTotal",
                        "tagTotalCurrency",
                        "dayTotals");
        assertThat(page.get("totalElements").asLong())
                .as("both sources, as before the filter existed")
                .isEqualTo(2);
        assertThat(page.get("pageTotal").asString()).isEqualTo("-16.3400");
        assertThat(page.get("tagTotal").isNull()).isTrue();
    }

    @Test
    void a_page_costs_the_same_statements_however_many_rows_days_and_payees_it_holds() {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        paidTo(household.owner(), account, "2026-10-01", "-1.0000", "Payee 0");
        long one = statementsFor(() -> household.owner().get("/api/transactions"));
        long oneDayTotalQuery = dayTotalQueries;

        for (int i = 1; i < 30; i++) {
            paidTo(
                    household.owner(),
                    account,
                    "2026-10-%02d".formatted(i + 1),
                    "-%d.0000".formatted(i + 1),
                    "Payee " + i);
        }
        long thirty = statementsFor(() -> household.owner().get("/api/transactions"));

        assertThat(thirty)
                .as("no statement per row, per day or per payee: an N+1 would multiply this")
                .isEqualTo(one);
        assertThat(oneDayTotalQuery).isEqualTo(1);
        assertThat(dayTotalQueries).as("every day of the page in one grouped query").isEqualTo(1);
    }

    // ------------------------------------------------------------------------------ helpers

    private long dayTotalQueries;

    private long statementsFor(Runnable read) {
        Statistics statistics = statistics();
        statistics.setStatisticsEnabled(true);
        statistics.clear();
        read.run();
        long count = statistics.getPrepareStatementCount();
        dayTotalQueries = 0;
        for (String query : statistics.getQueries()) {
            if (query.contains("DayCurrencyTotal")) {
                dayTotalQueries += statistics.getQueryStatistics(query).getExecutionCount();
            }
        }
        statistics.setStatisticsEnabled(false);
        return count;
    }

    private static boolean isSynced(JsonNode row) {
        return row.has("synced") && row.get("synced").asBoolean();
    }

    private Statistics statistics() {
        return entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
    }

    private UUID householdId() {
        return jdbc.queryForObject("SELECT id FROM households", UUID.class);
    }

    /** A row as a bank sync writes it: the bank's identity in {@code external_id} (ADR-0066). */
    private UUID bankRow(UUID account, String date, String amount) {
        UUID id = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO transactions (id, household_id, account_id, date, amount, status,"
                        + " external_id) VALUES (?, ?, ?, CAST(? AS date), CAST(? AS numeric),"
                        + " 'CLEARED', ?)",
                id,
                householdId(),
                account,
                date,
                amount,
                "sfin1:" + id.toString().replace("-", "").repeat(2));
        return id;
    }

    /** A row a file import wrote: an {@code external_id}, but not the bank's scheme. */
    private UUID importedRow(UUID account, String date, String amount) {
        UUID id = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO transactions (id, household_id, account_id, date, amount, status,"
                        + " external_id) VALUES (?, ?, ?, CAST(? AS date), CAST(? AS numeric),"
                        + " 'CLEARED', ?)",
                id,
                householdId(),
                account,
                date,
                amount,
                "ofx1:" + id.toString().replace("-", "").repeat(2));
        return id;
    }

    private UUID paidTo(ApiClient client, UUID account, String date, String amount, String payee) {
        ApiResponse created =
                client.post(
                        "/api/transactions",
                        """
                        {"accountId":"%s","date":"%s","amount":"%s","payeeName":"%s"}
                        """
                                .formatted(account, date, amount, payee));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private UUID payeeOf(ApiClient client, UUID transaction) {
        return UUID.fromString(
                client.get("/api/transactions/" + transaction).stringField("payeeId"));
    }

    private UUID account(ApiClient client, String name, String currency) {
        ApiResponse response =
                client.post(
                        "/api/accounts",
                        """
                        {"name":"%s","type":"CHECKING","currency":"%s","openingBalance":"0"}
                        """
                                .formatted(name, currency));
        assertThat(response.status()).as(response.body()).isEqualTo(201);
        return UUID.fromString(response.stringField("id"));
    }

    private JsonNode page(ApiClient client, String path) {
        ApiResponse response = client.get(path);
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private JsonNode content(ApiClient client, String path) {
        return page(client, path).get("content");
    }

    private List<UUID> ids(ApiClient client, String path) {
        List<UUID> ids = new ArrayList<>();
        for (JsonNode row : content(client, path)) {
            ids.add(UUID.fromString(row.get("id").asString()));
        }
        return ids;
    }

    /**
     * A second household with a payee and three of its rows on 2026-08-01, alongside the seeded one
     * (ADR-0026 allows one; the singleton index is dropped for this test, as {@code
     * ImportCrossHouseholdIT} does).
     *
     * @return the payee's id
     */
    private UUID seedASecondHouseholdWithAPayee() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        UUID payee = UUID.randomUUID();
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO users (id, email, display_name) VALUES (?,"
                                            + " 'grace-ledger@example.com', 'Grace')",
                                    owner);
                            jdbc.update(
                                    "INSERT INTO households (id, name, base_currency) VALUES (?,"
                                            + " 'Theirs', 'GBP')",
                                    household);
                            jdbc.update(
                                    "INSERT INTO household_members (id, household_id, user_id,"
                                            + " role) VALUES (?, ?, ?, 'OWNER')",
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                            jdbc.update(
                                    "INSERT INTO accounts (id, household_id, name, type,"
                                            + " currency, opening_balance) VALUES (?, ?,"
                                            + " 'Their current', 'CHECKING', 'GBP', 0)",
                                    account,
                                    household);
                            jdbc.update(
                                    "INSERT INTO payees (id, household_id, name) VALUES (?, ?,"
                                            + " 'Corner Shop')",
                                    payee,
                                    household);
                            for (int i = 0; i < 3; i++) {
                                jdbc.update(
                                        "INSERT INTO transactions (id, household_id, account_id,"
                                                + " date, amount, payee_id) VALUES (?, ?, ?,"
                                                + " DATE '2026-08-01', -50.0000, ?)",
                                        UUID.randomUUID(),
                                        household,
                                        account,
                                        payee);
                            }
                        });
        return payee;
    }
}
