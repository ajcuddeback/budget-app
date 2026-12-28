package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Credit limits and usage (docs/features/money-flow.md, "Credit limits and usage"; #64, #31 parts
 * 1–2): a card's usage and available credit, the household's per-currency total, a revolving debt's
 * own limit, and the thresholds the notes use.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CardUsageIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static String today() {
        return LocalDate.now(ZoneOffset.UTC).toString();
    }

    // --------------------------------------------------------------------------- a card's page

    @Test
    void a_card_with_a_limit_shows_usage_available_credit_and_a_gentle_note_above_30_percent() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "USD", "-1725.00", "5000.00");

        JsonNode usage = cardPage(household.owner(), card).get("usage");

        assertThat(usage.get("currency").asString()).isEqualTo("USD");
        assertThat(usage.get("owed").asString()).isEqualTo("1725.0000");
        assertThat(usage.get("creditLimit").asString()).isEqualTo("5000.0000");
        assertThat(usage.get("available").asString()).isEqualTo("3275.0000");
        assertThat(usage.get("utilization").asString()).isEqualTo("0.3450");
        assertThat(usage.get("level").asString()).isEqualTo("NOTE");
        assertThat(usage.get("levelPercent").asInt()).isEqualTo(30);
        // The figure the page already had is unchanged.
        assertThat(cardPage(household.owner(), card).get("utilization").asString())
                .isEqualTo("0.3450");
    }

    @Test
    void a_card_with_no_limit_shows_nothing_new() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Store Card", "USD", "-400.00", null);

        JsonNode page = cardPage(household.owner(), card);
        JsonNode all = usage(household.owner());

        assertThat(page.get("usage").isNull()).isTrue();
        assertThat(page.get("utilization").isNull()).isTrue();
        assertThat(all.get("cards")).isEmpty();
        assertThat(all.get("totals")).isEmpty();
    }

    @Test
    void over_the_limit_is_high_and_available_credit_goes_below_zero() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "USD", "-1100.00", "1000.00");

        JsonNode usage = cardPage(household.owner(), card).get("usage");

        assertThat(usage.get("available").asString()).isEqualTo("-100.0000");
        assertThat(usage.get("utilization").asString()).isEqualTo("1.1000");
        assertThat(usage.get("level").asString()).isEqualTo("HIGH");
        assertThat(usage.get("levelPercent").asInt()).isEqualTo(90);
    }

    // ----------------------------------------------------------------------- the household's

    @Test
    void the_household_total_is_per_currency_of_open_cards_and_a_card_in_credit_counts_zero() {
        Household household = seedHousehold();
        card(household.owner(), "Visa", "GBP", "-1500.00", "5000.00");
        card(household.owner(), "Amex", "GBP", "-500.00", "3000.00");
        card(household.owner(), "Refunded", "GBP", "40.00", "2000.00");
        card(household.owner(), "No limit", "GBP", "-900.00", null);
        card(household.owner(), "Euro card", "EUR", "-250.00", "1000.00");
        UUID archived = card(household.owner(), "Old card", "GBP", "-100.00", "800.00");
        assertThat(household.owner().post("/api/accounts/" + archived + "/archive", "").status())
                .isEqualTo(200);

        JsonNode usage = usage(household.owner());

        assertThat(usage.get("cards")).hasSize(5);
        assertThat(usage.get("totals")).hasSize(2);
        JsonNode pounds = usage.get("totals").get(0);
        // The base currency first: 1500 + 500 + 0 owed of 5000 + 3000 + 2000.
        assertThat(pounds.get("usage").get("currency").asString()).isEqualTo("GBP");
        assertThat(pounds.get("usage").get("owed").asString()).isEqualTo("2000.0000");
        assertThat(pounds.get("usage").get("creditLimit").asString()).isEqualTo("10000.0000");
        assertThat(pounds.get("usage").get("available").asString()).isEqualTo("8000.0000");
        assertThat(pounds.get("usage").get("utilization").asString()).isEqualTo("0.2000");
        assertThat(pounds.get("usage").get("level").asString()).isEqualTo("NONE");
        assertThat(pounds.get("cardCount").asInt()).isEqualTo(3);
        JsonNode euros = usage.get("totals").get(1);
        assertThat(euros.get("usage").get("currency").asString()).isEqualTo("EUR");
        assertThat(euros.get("usage").get("utilization").asString()).isEqualTo("0.2500");
        assertThat(euros.get("cardCount").asInt()).isEqualTo(1);
        boolean archivedListed = false;
        for (JsonNode entry : usage.get("cards")) {
            if (entry.get("accountId").asString().equals(archived.toString())) {
                archivedListed = entry.get("archived").asBoolean();
            }
        }
        assertThat(archivedListed).as("listed, marked, and left out of the total").isTrue();
    }

    // ------------------------------------------------------------------------------ thresholds

    @Test
    void the_thresholds_start_at_30_50_90_and_a_member_may_move_them_for_everyone() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "USD", "-1725.00", "5000.00");

        JsonNode before = usage(household.viewer()).get("thresholds");
        ApiResponse moved =
                household
                        .member()
                        .put(
                                "/api/card-usage/thresholds",
                                """
                                {"warningsOn":true,"notePercent":10,"warningPercent":20,
                                 "highPercent":30}
                                """);

        assertThat(before.get("warningsOn").asBoolean()).isTrue();
        assertThat(before.get("notePercent").asInt()).isEqualTo(30);
        assertThat(before.get("warningPercent").asInt()).isEqualTo(50);
        assertThat(before.get("highPercent").asInt()).isEqualTo(90);
        assertThat(moved.status()).as(moved.body()).isEqualTo(200);
        assertThat(moved.numberField("highPercent")).isEqualTo(30);
        JsonNode usage = cardPage(household.owner(), card).get("usage");
        assertThat(usage.get("level").asString()).isEqualTo("HIGH");
        assertThat(usage.get("levelPercent").asInt()).isEqualTo(30);
        assertThat(usage(household.viewer()).get("thresholds").get("notePercent").asInt())
                .isEqualTo(10);
    }

    @Test
    void switched_off_the_card_still_shows_its_usage_with_no_note() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "USD", "-4800.00", "5000.00");

        assertThat(thresholds(household.owner(), false, 30, 50, 90).status()).isEqualTo(200);

        JsonNode usage = cardPage(household.owner(), card).get("usage");
        assertThat(usage.get("utilization").asString()).isEqualTo("0.9600");
        assertThat(usage.get("level").asString()).isEqualTo("NONE");
        assertThat(usage.get("levelPercent").isNull()).isTrue();
    }

    @Test
    void thresholds_out_of_order_are_refused_naming_the_field_and_change_nothing() {
        Household household = seedHousehold();

        ApiResponse warningBelowNote = thresholds(household.owner(), true, 50, 50, 90);
        ApiResponse highBelowWarning = thresholds(household.owner(), true, 30, 80, 70);
        ApiResponse outOfRange = thresholds(household.owner(), true, 30, 50, 101);
        ApiResponse missing =
                household.owner().put("/api/card-usage/thresholds", "{\"warningsOn\":true}");

        assertThat(warningBelowNote.status()).isEqualTo(400);
        assertThat(warningBelowNote.stringField("field")).isEqualTo("warningPercent");
        assertThat(warningBelowNote.stringField("reason")).isEqualTo("thresholds-out-of-order");
        assertThat(highBelowWarning.status()).isEqualTo(400);
        assertThat(highBelowWarning.stringField("field")).isEqualTo("highPercent");
        assertThat(outOfRange.status()).isEqualTo(400);
        assertThat(missing.status()).isEqualTo(400);
        assertThat(usage(household.owner()).get("thresholds").get("warningPercent").asInt())
                .isEqualTo(50);
    }

    @Test
    void a_viewer_reads_usage_and_cannot_move_the_thresholds_on_either_transport() {
        Household household = seedHousehold();
        ApiClient phoneViewer = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Viewer's phone");

        assertThat(household.viewer().get("/api/card-usage").status()).isEqualTo(200);
        assertThat(thresholds(household.viewer(), true, 10, 20, 30).status()).isEqualTo(403);
        assertThat(phoneViewer.get("/api/card-usage").status()).isEqualTo(200);
        assertThat(thresholds(phoneViewer, true, 10, 20, 30).status()).isEqualTo(403);
        // Refused before the body is judged: an out-of-order body is still a 403 for a viewer.
        assertThat(thresholds(household.viewer(), true, 50, 40, 30).status()).isEqualTo(403);
        assertThat(usage(household.owner()).get("thresholds").get("notePercent").asInt())
                .isEqualTo(30);
    }

    @Test
    void usage_needs_a_signed_in_caller_and_moving_thresholds_a_csrf_token_on_the_session() {
        seedHousehold();

        assertThat(anonymous().get("/api/card-usage").status()).isEqualTo(401);
        assertThat(
                        signIn(OWNER_EMAIL, OWNER_SECRET)
                                .withoutCsrfToken()
                                .put(
                                        "/api/card-usage/thresholds",
                                        "{\"warningsOn\":true,\"notePercent\":10,"
                                                + "\"warningPercent\":20,\"highPercent\":30}")
                                .status())
                .isEqualTo(403);

        JsonNode kept = usage(signIn(OWNER_EMAIL, OWNER_SECRET)).get("thresholds");
        assertThat(kept.get("notePercent").asInt()).isEqualTo(30);
        assertThat(kept.get("warningPercent").asInt()).isEqualTo(50);
        assertThat(kept.get("highPercent").asInt()).isEqualTo(90);
    }

    @Test
    void two_members_saving_the_first_thresholds_at_once_both_succeed_with_one_row()
            throws Exception {
        Household household = seedHousehold();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM card_usage_settings", Long.class))
                .isZero();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<ApiResponse> owner =
                    pool.submit(
                            () -> {
                                start.await();
                                return thresholds(household.owner(), true, 10, 20, 30);
                            });
            Future<ApiResponse> member =
                    pool.submit(
                            () -> {
                                start.await();
                                return thresholds(household.member(), true, 15, 25, 35);
                            });
            start.countDown();

            assertThat(owner.get(30, TimeUnit.SECONDS).status()).isEqualTo(200);
            assertThat(member.get(30, TimeUnit.SECONDS).status()).isEqualTo(200);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM card_usage_settings", Long.class))
                .isEqualTo(1);
        int note = usage(household.owner()).get("thresholds").get("notePercent").asInt();
        assertThat(note).as("one of the two, whole").isIn(10, 15);
    }

    // ------------------------------------------------------------------------------ debts

    @Test
    void a_line_of_credit_keeps_its_own_limit_and_its_page_shows_usage() {
        Household household = seedHousehold();

        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"Overdraft","kind":"CREDIT_CARD","type":"LINE_OF_CREDIT",
                                 "balance":"600.00","balanceDate":"%s","apr":"19.9",
                                 "minimumPayment":"25.00","creditLimit":"1000.00"}
                                """
                                        .formatted(today()));

        assertThat(created.status()).as(created.body()).isEqualTo(201);
        JsonNode debt = JSON.readTree(created.body()).get("debt");
        assertThat(debt.get("creditLimit").asString()).isEqualTo("1000.0000");
        assertThat(debt.get("creditLimitFromCard").asBoolean()).isFalse();
        JsonNode usage = debt.get("creditUsage");
        assertThat(usage.get("owed").asString()).isEqualTo("600.0000");
        assertThat(usage.get("available").asString()).isEqualTo("400.0000");
        assertThat(usage.get("utilization").asString()).isEqualTo("0.6000");
        assertThat(usage.get("level").asString()).isEqualTo("WARNING");
        assertThat(usage.get("levelPercent").asInt()).isEqualTo(50);
    }

    @Test
    void the_limit_on_a_debt_is_cleared_with_null_and_goes_when_it_stops_being_revolving() {
        Household household = seedHousehold();
        UUID debt = lineOfCredit(household, "1000.00");

        ApiResponse cleared = patch(household, debt, "\"creditLimit\":null");
        assertThat(cleared.status()).as(cleared.body()).isEqualTo(200);
        assertThat(debt(household, debt).get("creditLimit").isNull()).isTrue();
        assertThat(debt(household, debt).get("creditUsage").isNull()).isTrue();

        assertThat(patch(household, debt, "\"creditLimit\":\"1500\"").status()).isEqualTo(200);
        assertThat(debt(household, debt).get("creditLimit").asString()).isEqualTo("1500.0000");
        ApiResponse loan = patch(household, debt, "\"type\":\"PERSONAL_LOAN\"");
        assertThat(loan.status()).as(loan.body()).isEqualTo(200);
        assertThat(debt(household, debt).get("creditLimit").isNull()).isTrue();
        assertThat(debt(household, debt).get("creditUsage").isNull()).isTrue();
    }

    @Test
    void an_installment_debt_has_no_credit_limit() {
        Household household = seedHousehold();

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"Car","kind":"INSTALLMENT","type":"CAR_LOAN",
                                 "balance":"6000.00","balanceDate":"%s","apr":"6.9",
                                 "minimumPayment":"250.00","creditLimit":"9000.00"}
                                """
                                        .formatted(today()));

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.stringField("field")).isEqualTo("creditLimit");
        assertThat(refused.stringField("reason")).isEqualTo("not-revolving");
    }

    @Test
    void a_debt_held_at_a_card_uses_the_cards_limit_and_refuses_one_of_its_own() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card", "USD", "-1725.00", "5000.00");
        ApiResponse added =
                household
                        .owner()
                        .post(
                                "/api/accounts/" + card + "/debt",
                                "{\"minimumPayment\":\"35.00\",\"apr\":\"22.9\"}");
        assertThat(added.status()).as(added.body()).isEqualTo(201);
        UUID debt = UUID.fromString(JSON.readTree(added.body()).get("debt").get("id").asString());

        JsonNode view = debt(household, debt);
        ApiResponse own = patch(household, debt, "\"creditLimit\":\"9000\"");

        assertThat(view.get("creditLimitFromCard").asBoolean()).isTrue();
        assertThat(view.get("creditLimit").isNull()).isTrue();
        assertThat(view.get("creditUsage").get("creditLimit").asString()).isEqualTo("5000.0000");
        assertThat(view.get("creditUsage").get("utilization").asString()).isEqualTo("0.3450");
        assertThat(own.status()).isEqualTo(400);
        assertThat(own.stringField("reason")).isEqualTo("limit-on-card");
    }

    @Test
    void a_viewer_cannot_set_a_debts_limit() {
        Household household = seedHousehold();
        UUID debt = lineOfCredit(household, "1000.00");
        long version = household.owner().get("/api/debts/" + debt).numberField("version");

        ApiResponse refused =
                household
                        .viewer()
                        .patch(
                                "/api/debts/" + debt,
                                "{\"creditLimit\":\"5\",\"version\":%d}".formatted(version));

        assertThat(refused.status()).isEqualTo(403);
        assertThat(debt(household, debt).get("creditLimit").asString()).isEqualTo("1000.0000");
    }

    @Test
    void a_viewer_cannot_set_a_debts_limit_from_the_phone_or_add_a_debt_with_one() {
        Household household = seedHousehold();
        UUID debt = lineOfCredit(household, "1000.00");
        long version = household.owner().get("/api/debts/" + debt).numberField("version");
        long debtsBefore = jdbc.queryForObject("SELECT count(*) FROM debts", Long.class);
        ApiClient phoneViewer = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Viewer's phone");

        ApiResponse patched =
                phoneViewer.patch(
                        "/api/debts/" + debt,
                        "{\"creditLimit\":\"5\",\"version\":%d}".formatted(version));
        ApiResponse created =
                household
                        .viewer()
                        .post(
                                "/api/debts",
                                """
                                {"name":"Overdraft","kind":"CREDIT_CARD","type":"LINE_OF_CREDIT",
                                 "balance":"600.00","balanceDate":"%s","apr":"19.9",
                                 "minimumPayment":"25.00","creditLimit":"1000.00"}
                                """
                                        .formatted(today()));

        assertThat(patched.status()).isEqualTo(403);
        assertThat(created.status()).isEqualTo(403);
        assertThat(debt(household, debt).get("creditLimit").asString()).isEqualTo("1000.0000");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM debts", Long.class))
                .isEqualTo(debtsBefore);
    }

    // ---------------------------------------------------------------------------- helpers

    private UUID card(
            ApiClient client, String name, String currency, String opening, String limit) {
        ApiResponse response =
                client.post(
                        "/api/accounts",
                        """
                        {"name":"%s","type":"CREDIT_CARD","currency":"%s","openingBalance":"%s"%s}
                        """
                                .formatted(
                                        name,
                                        currency,
                                        opening,
                                        limit == null ? "" : ",\"creditLimit\":\"" + limit + "\""));
        if (response.status() != 201) {
            throw new AssertionError("could not create a card: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private static UUID lineOfCredit(Household household, String limit) {
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/debts",
                                """
                                {"name":"Overdraft","kind":"CREDIT_CARD","type":"LINE_OF_CREDIT",
                                 "balance":"600.00","balanceDate":"%s","apr":"19.9",
                                 "minimumPayment":"25.00","creditLimit":"%s"}
                                """
                                        .formatted(today(), limit));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(JSON.readTree(created.body()).get("debt").get("id").asString());
    }

    private static ApiResponse patch(Household household, UUID debt, String field) {
        long version = household.owner().get("/api/debts/" + debt).numberField("version");
        return household
                .owner()
                .patch("/api/debts/" + debt, "{%s,\"version\":%d}".formatted(field, version));
    }

    private static JsonNode debt(Household household, UUID debt) {
        ApiResponse response = household.owner().get("/api/debts/" + debt);
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body()).get("debt");
    }

    private static ApiResponse thresholds(
            ApiClient client, boolean on, int note, int warning, int high) {
        return client.put(
                "/api/card-usage/thresholds",
                "{\"warningsOn\":%s,\"notePercent\":%d,\"warningPercent\":%d,\"highPercent\":%d}"
                        .formatted(on, note, warning, high));
    }

    private static JsonNode cardPage(ApiClient client, UUID card) {
        ApiResponse response = client.get("/api/accounts/" + card + "/card");
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private static JsonNode usage(ApiClient client) {
        ApiResponse response = client.get("/api/card-usage");
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }
}
