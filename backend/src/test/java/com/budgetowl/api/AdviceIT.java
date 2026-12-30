package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.UUID;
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
 * Over by, named by account, and the rule-based tips (docs/features/money-flow.md, "Over by",
 * "Tips"; #30, #31).
 *
 * <p>The month is the current one and every date in it is today (or, for a card's old items, well
 * before this month), so the cases do not depend on the day they run: a card's due day and every
 * bill and paycheck fall on today's day of the month. Every case that could move money asserts the
 * balances it would have moved: nothing here moves any (CLAUDE.md #13).
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class AdviceIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private static YearMonth month() {
        return YearMonth.from(today());
    }

    private static int day() {
        return today().getDayOfMonth();
    }

    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = 'Hopper'");
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    // ---------------------------------------------------------------------------------- over by

    @Test
    void a_month_within_its_plan_is_not_over_and_offers_no_tips() {
        Household household = seedHousehold();
        UUID checking = account(household.owner(), "Riverbank Checking", "CHECKING", "2000.00", "");
        salaryInto(household.owner(), "1000.00", checking);

        JsonNode advice = advice(household.viewer(), month());

        assertThat(advice.get("period").asString()).isEqualTo(month().toString());
        assertThat(advice.get("currency").asString()).isEqualTo("GBP");
        assertThat(advice.get("today").asString()).isEqualTo(today().toString());
        assertThat(advice.get("overBy").isNull()).isTrue();
        assertThat(advice.get("tips").isEmpty()).isTrue();
    }

    @Test
    void over_by_is_named_by_the_account_each_charge_is_in() {
        Household household = seedHousehold();
        UUID checking = account(household.owner(), "Riverbank Checking", "CHECKING", "2000.00", "");
        UUID savings = account(household.owner(), "Ally Savings", "SAVINGS", "5000.00", "");
        UUID citi = card(household.owner(), "CITI", "0", null);
        salaryInto(household.owner(), "1000.00", checking);
        bill(household.owner(), "Rent", "1000.00");
        createTransaction(household.owner(), checking, today().toString(), "-140.00", null);
        createTransaction(household.owner(), citi, today().toString(), "-90.00", null);

        JsonNode overBy = advice(household.owner(), month()).get("overBy");

        assertThat(overBy.get("amount").asString()).isEqualTo("230.0000");
        assertThat(overBy.get("fromSpending").asString()).isEqualTo("230.0000");
        assertThat(overBy.get("planned").asString()).isEqualTo("0.0000");
        assertThat(overBy.get("notFromAnAccount").asString()).isEqualTo("0.0000");
        JsonNode bank = overBy.get("accounts").get(0);
        assertThat(bank.get("accountId").asString()).isEqualTo(checking.toString());
        assertThat(bank.get("accountName").asString()).isEqualTo("Riverbank Checking");
        assertThat(bank.get("accountType").asString()).isEqualTo("CHECKING");
        assertThat(bank.get("amount").asString()).isEqualTo("140.0000");
        assertThat(bank.get("coverFrom").get("accountId").asString()).isEqualTo(savings.toString());
        assertThat(bank.get("coverFrom").get("accountName").asString()).isEqualTo("Ally Savings");
        assertThat(bank.get("dueDate").isNull()).isTrue();
        JsonNode onCard = overBy.get("accounts").get(1);
        assertThat(onCard.get("accountName").asString()).isEqualTo("CITI");
        assertThat(onCard.get("accountType").asString()).isEqualTo("CREDIT_CARD");
        assertThat(onCard.get("amount").asString()).isEqualTo("90.0000");
        assertThat(onCard.get("coverFrom").isNull()).isTrue();
        assertThat(onCard.get("dueDate").asString()).isEqualTo(today().toString());
        assertThat(onCard.get("owed").asString()).isEqualTo("90.0000");
        // Riverbank Checking holds 1,860: the 1,000 of rent leaves before the 1,000 of pay arrives,
        // and
        // the 90 still fits after both.
        assertThat(onCard.get("incomeCovers").asBoolean()).isTrue();
        // A figure: it moved no money.
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("1860.0000");
        assertThat(accountBalance(household.owner(), savings)).isEqualByComparingTo("5000.0000");
        assertThat(accountBalance(household.owner(), citi)).isEqualByComparingTo("-90.0000");
    }

    @Test
    void a_card_the_pay_before_its_due_date_will_not_cover_is_flagged() {
        Household household = seedHousehold();
        UUID checking = account(household.owner(), "Riverbank Checking", "CHECKING", "500.00", "");
        UUID citi = card(household.owner(), "CITI", "-2000.00", null);
        salaryInto(household.owner(), "1000.00", checking);
        bill(household.owner(), "Rent", "1000.00");
        createTransaction(household.owner(), citi, today().toString(), "-90.00", null);

        JsonNode onCard = advice(household.owner(), month()).get("overBy").get("accounts").get(0);

        assertThat(onCard.get("amount").asString()).isEqualTo("90.0000");
        assertThat(onCard.get("owed").asString()).isEqualTo("2090.0000");
        assertThat(onCard.get("incomeCovers").asBoolean()).isFalse();
    }

    @Test
    void a_plan_bigger_than_income_is_over_with_no_account_named() {
        Household household = seedHousehold();
        UUID checking = account(household.owner(), "Riverbank Checking", "CHECKING", "2000.00", "");
        salaryInto(household.owner(), "1000.00", checking);
        bill(household.owner(), "Rent", "1200.00");

        JsonNode overBy = advice(household.owner(), month()).get("overBy");

        assertThat(overBy.get("amount").asString()).isEqualTo("200.0000");
        assertThat(overBy.get("fromSpending").asString()).isEqualTo("0.0000");
        assertThat(overBy.get("planned").asString()).isEqualTo("200.0000");
        assertThat(overBy.get("accounts").isEmpty()).isTrue();
    }

    @Test
    void an_envelope_spent_past_its_amount_is_named_by_its_latest_entries() {
        Household household = seedHousehold();
        UUID checking = account(household.owner(), "Riverbank Checking", "CHECKING", "2000.00", "");
        salaryInto(household.owner(), "1000.00", checking);
        bill(household.owner(), "Rent", "1000.00");
        UUID groceries = envelope(household.owner(), "Groceries", "100.00");
        logEntry(household.owner(), groceries, "150.00", null);
        logEntry(household.owner(), groceries, "30.00", checking);

        JsonNode overBy = advice(household.owner(), month()).get("overBy");

        // Left is 1,000 − 1,000 − 100 − 80 = −180: 80 of it spending past the envelope, the
        // larger entry first on the day, which has no account; 100 the envelope itself.
        assertThat(overBy.get("amount").asString()).isEqualTo("180.0000");
        assertThat(overBy.get("fromSpending").asString()).isEqualTo("80.0000");
        assertThat(overBy.get("planned").asString()).isEqualTo("100.0000");
        assertThat(overBy.get("notFromAnAccount").asString()).isEqualTo("80.0000");
        assertThat(overBy.get("accounts").isEmpty()).isTrue();
    }

    @Test
    void a_month_already_past_has_no_due_dates_and_no_tips() {
        Household household = seedHousehold();
        UUID checking = account(household.owner(), "Riverbank Checking", "CHECKING", "3000.00", "");
        card(household.owner(), "CITI", "-1240.00", "24.99");
        salaryInto(household.owner(), "1000.00", checking);

        JsonNode advice = advice(household.owner(), month().minusMonths(1));

        assertThat(advice.get("tips").isEmpty()).isTrue();
    }

    @Test
    void a_malformed_month_is_refused_at_the_edge() {
        Household household = seedHousehold();

        assertThat(household.owner().get("/api/periods/2026-13/advice").status()).isEqualTo(400);
        assertThat(anonymous().get("/api/periods/" + month() + "/advice").status()).isEqualTo(401);
    }

    // ------------------------------------------------------------------------------------- tips

    @Test
    void a_card_checking_can_pay_today_is_a_tip_with_its_arithmetic() {
        Household household = seedHousehold();
        UUID checking = account(household.owner(), "Riverbank Checking", "CHECKING", "3000.00", "");
        UUID citi = card(household.owner(), "CITI", "0", "24.99");
        createTransaction(
                household.owner(), citi, today().minusDays(40).toString(), "-1240.00", null);

        JsonNode tip = advice(household.viewer(), month()).get("tips").get(0);

        assertThat(tip.get("kind").asString()).isEqualTo("PAY_CARD_TO_AVOID_INTEREST");
        assertThat(tip.get("key").asString()).isEqualTo("card-interest:" + citi + ":" + today());
        assertThat(tip.get("accountId").asString()).isEqualTo(citi.toString());
        assertThat(tip.get("accountName").asString()).isEqualTo("CITI");
        assertThat(tip.get("fromAccountId").asString()).isEqualTo(checking.toString());
        assertThat(tip.get("fromAccountName").asString()).isEqualTo("Riverbank Checking");
        assertThat(tip.get("amount").asString()).isEqualTo("1240.0000");
        assertThat(tip.get("dueDate").asString()).isEqualTo(today().toString());
        assertThat(tip.get("apr").asString()).isEqualTo("24.990");
        assertThat(tip.get("days").asInt()).isEqualTo(40);
        // 1,240 × 24.99% × 40 / 365 = 33.96: about 34.
        assertThat(tip.get("interest").asString()).isEqualTo("34.0000");
        assertThat(tip.get("fromBalance").asString()).isEqualTo("3000.0000");
        assertThat(tip.get("billsBefore").asString()).isEqualTo("0.0000");
        assertThat(tip.get("lowestBalance").asString()).isEqualTo("1760.0000");
    }

    @Test
    void no_tip_when_paying_would_leave_a_bill_unmet() {
        Household household = seedHousehold();
        UUID checking = account(household.owner(), "Riverbank Checking", "CHECKING", "1500.00", "");
        UUID citi = card(household.owner(), "CITI", "0", "24.99");
        createTransaction(
                household.owner(), citi, today().minusDays(40).toString(), "-1240.00", null);
        salaryInto(household.owner(), "5000.00", checking);
        bill(household.owner(), "Rent", "300.00");

        assertThat(advice(household.owner(), month()).get("tips").isEmpty())
                .as("1,500 − 1,240 leaves 260, short of the 300 of rent before the pay arrives")
                .isTrue();
    }

    @Test
    void no_tip_for_a_card_without_an_apr() {
        Household household = seedHousehold();
        account(household.owner(), "Riverbank Checking", "CHECKING", "3000.00", "");
        UUID citi = card(household.owner(), "CITI", "0", null);
        createTransaction(
                household.owner(), citi, today().minusDays(40).toString(), "-1240.00", null);

        assertThat(advice(household.owner(), month()).get("tips").isEmpty()).isTrue();
    }

    @Test
    void card_spending_outside_the_plan_past_whats_left_is_a_tip() {
        Household household = seedHousehold();
        UUID checking = account(household.owner(), "Riverbank Checking", "CHECKING", "2000.00", "");
        UUID citi = card(household.owner(), "CITI", "0", null);
        salaryInto(household.owner(), "1000.00", checking);
        bill(household.owner(), "Rent", "700.00");
        createTransaction(household.owner(), citi, today().toString(), "-250.00", null);

        JsonNode tip = advice(household.owner(), month()).get("tips").get(0);

        assertThat(tip.get("kind").asString()).isEqualTo("CARD_SPENDING_PAST_LEFT");
        assertThat(tip.get("key").asString()).isEqualTo("card-spending:" + month());
        assertThat(tip.get("amount").asString()).isEqualTo("250.0000");
        assertThat(tip.get("left").asString()).isEqualTo("50.0000");
        assertThat(tip.get("cards").get(0).get("accountName").asString()).isEqualTo("CITI");
        assertThat(tip.get("cards").get(0).get("amount").asString()).isEqualTo("250.0000");
    }

    @Test
    void the_card_spending_tip_is_dismissed_for_the_month() {
        Household household = seedHousehold();
        UUID checking = account(household.owner(), "Riverbank Checking", "CHECKING", "2000.00", "");
        UUID citi = card(household.owner(), "CITI", "0", null);
        salaryInto(household.owner(), "1000.00", checking);
        bill(household.owner(), "Rent", "700.00");
        createTransaction(household.owner(), citi, today().toString(), "-250.00", null);

        ApiResponse dismissed = dismiss(household.member(), "card-spending:" + month());

        assertThat(dismissed.status()).as(dismissed.body()).isEqualTo(204);
        assertThat(advice(household.owner(), month()).get("tips").isEmpty()).isTrue();
        assertThat(accountBalance(household.owner(), citi)).isEqualByComparingTo("-250.0000");
    }

    @Test
    void a_dismissed_tip_is_hidden_for_the_household_and_moves_no_money() {
        Household household = seedHousehold();
        UUID checking = account(household.owner(), "Riverbank Checking", "CHECKING", "3000.00", "");
        UUID citi = card(household.owner(), "CITI", "0", "24.99");
        createTransaction(
                household.owner(), citi, today().minusDays(40).toString(), "-1240.00", null);
        String key = advice(household.owner(), month()).at("/tips/0/key").asString();

        ApiResponse byViewer = dismiss(household.viewer(), key);
        ApiResponse byMember = dismiss(household.member(), key);
        ApiResponse again = dismiss(household.owner(), key);

        assertThat(byViewer.status()).as(byViewer.body()).isEqualTo(403);
        assertThat(byMember.status()).as(byMember.body()).isEqualTo(204);
        assertThat(again.status()).as("dismissing twice is not an error").isEqualTo(204);
        assertThat(advice(household.owner(), month()).get("tips").isEmpty()).isTrue();
        assertThat(advice(household.viewer(), month()).get("tips").isEmpty()).isTrue();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM dismissed_tips WHERE tip_key = ?",
                                Long.class,
                                key))
                .isEqualTo(1);
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("3000.0000");
        assertThat(accountBalance(household.owner(), citi)).isEqualByComparingTo("-1240.0000");
    }

    /** A household with a card tip on offer, and that tip's key. */
    private String tipOnOffer(Household household) {
        account(household.owner(), "Riverbank Checking", "CHECKING", "3000.00", "");
        UUID citi = card(household.owner(), "CITI", "0", "24.99");
        createTransaction(
                household.owner(), citi, today().minusDays(40).toString(), "-1240.00", null);
        return advice(household.owner(), month()).at("/tips/0/key").asString();
    }

    private long dismissals() {
        return jdbc.queryForObject("SELECT count(*) FROM dismissed_tips", Long.class);
    }

    @Test
    void a_viewer_on_the_phone_cannot_dismiss_a_tip() {
        Household household = seedHousehold();
        String key = tipOnOffer(household);
        ApiClient phone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone").withoutCsrfToken();

        ApiResponse refused = dismiss(phone, key);

        assertThat(refused.status()).as(refused.body()).isEqualTo(403);
        assertThat(dismissals()).isZero();
    }

    @Test
    void a_browser_dismissal_without_its_csrf_token_is_refused() {
        Household household = seedHousehold();
        String key = tipOnOffer(household);

        ApiResponse refused = dismiss(household.member().withoutCsrfToken(), key);

        assertThat(refused.status()).as(refused.body()).isEqualTo(403);
        assertThat(dismissals()).isZero();
        assertThat(advice(household.owner(), month()).get("tips")).hasSize(1);
    }

    @Test
    void a_member_on_the_phone_dismisses_without_a_csrf_token() {
        Household household = seedHousehold();
        String key = tipOnOffer(household);
        ApiClient phone = mobile(MEMBER_EMAIL, MEMBER_SECRET, "Grace's phone").withoutCsrfToken();

        ApiResponse dismissed = dismiss(phone, key);

        assertThat(dismissed.status()).as(dismissed.body()).isEqualTo(204);
        assertThat(dismissals()).isEqualTo(1);
        assertThat(advice(household.owner(), month()).get("tips").isEmpty()).isTrue();
    }

    @Test
    void only_a_tip_offered_now_can_be_dismissed() {
        Household household = seedHousehold();
        UUID citi = card(household.owner(), "CITI", "0", "24.99");

        ApiResponse unknown =
                dismiss(household.owner(), "card-interest:" + citi + ":" + today().plusMonths(1));
        ApiResponse malformed = dismiss(household.owner(), "Robert'); DROP TABLE tips;--");
        ApiResponse otherKind = dismiss(household.owner(), "card-something:" + month());
        ApiResponse noSpending = dismiss(household.owner(), "card-spending:" + month());

        assertThat(unknown.status()).as(unknown.body()).isEqualTo(404);
        assertThat(malformed.status()).as(malformed.body()).isEqualTo(400);
        assertThat(otherKind.status()).as(otherKind.body()).isEqualTo(404);
        assertThat(noSpending.status()).as(noSpending.body()).isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM dismissed_tips", Long.class)).isZero();
    }

    @Test
    void another_households_card_is_neither_a_tip_nor_dismissable() {
        Household household = seedHousehold();
        account(household.owner(), "Riverbank Checking", "CHECKING", "3000.00", "");
        UUID theirs = seedTheirCard();

        JsonNode advice = advice(household.owner(), month());
        ApiResponse refused = dismiss(household.owner(), "card-interest:" + theirs + ":" + today());

        assertThat(advice.get("tips").isEmpty()).isTrue();
        assertThat(advice.get("overBy").isNull()).isTrue();
        assertThat(refused.status()).isEqualTo(404);
    }

    // ------------------------------------------------------------------- the rules at their edges

    @Test
    void a_past_month_names_its_accounts_without_due_dates_and_savings_names_no_cover() {
        Household household = seedHousehold();
        YearMonth last = month().minusMonths(1);
        String day = last.atDay(Math.min(day(), last.lengthOfMonth())).toString();
        UUID checking = account(household.owner(), "Riverbank Checking", "CHECKING", "2000.00", "");
        UUID savings = account(household.owner(), "Ally Savings", "SAVINGS", "10.00", "");
        UUID plainCard = account(household.owner(), "Store Card", "CREDIT_CARD", "0", "");
        salaryInto(household.owner(), "1000.00", checking);
        bill(household.owner(), "Rent", "1000.00");
        createTransaction(household.owner(), savings, day, "-50.00", null);
        createTransaction(household.owner(), plainCard, day, "-30.00", null);
        createTransaction(household.owner(), checking, day, "-20.00", null);

        JsonNode overBy = advice(household.owner(), last).get("overBy");

        assertThat(overBy.get("amount").asString()).isEqualTo("100.0000");
        JsonNode lines = overBy.get("accounts");
        assertThat(lines).hasSize(3);
        for (JsonNode line : lines) {
            assertThat(line.get("dueDate").isNull()).isTrue();
            assertThat(line.get("owed").isNull()).isTrue();
            assertThat(line.get("incomeCovers").isNull()).isTrue();
            // The savings holds 10.00 after spending, too little to cover anything; and savings
            // never names cover for itself.
            assertThat(line.get("coverFrom").isNull()).isTrue();
        }
    }

    @Test
    void a_card_without_a_due_day_this_month_says_what_it_owes_and_nothing_more() {
        Household household = seedHousehold();
        UUID checking = account(household.owner(), "Riverbank Checking", "CHECKING", "2000.00", "");
        UUID plainCard = account(household.owner(), "Store Card", "CREDIT_CARD", "0", "");
        salaryInto(household.owner(), "1000.00", checking);
        bill(household.owner(), "Rent", "1000.00");
        createTransaction(household.owner(), plainCard, today().toString(), "-30.00", null);

        JsonNode line = advice(household.owner(), month()).at("/overBy/accounts/0");

        assertThat(line.get("dueDate").isNull()).isTrue();
        assertThat(line.get("owed").asString()).isEqualTo("30.0000");
        assertThat(line.get("incomeCovers").isNull()).isTrue();
    }

    @Test
    void a_card_in_credit_is_covered_whatever_the_pay() {
        Household household = seedHousehold();
        UUID checking = account(household.owner(), "Riverbank Checking", "CHECKING", "0.00", "");
        UUID citi = card(household.owner(), "CITI", "100.00", null);
        salaryInto(household.owner(), "1000.00", checking);
        bill(household.owner(), "Rent", "1000.00");
        createTransaction(household.owner(), citi, today().toString(), "-40.00", null);

        JsonNode line = advice(household.owner(), month()).at("/overBy/accounts/0");

        assertThat(line.get("owed").asString()).isEqualTo("-60.0000");
        assertThat(line.get("incomeCovers").asBoolean()).isTrue();
    }

    @Test
    void a_bill_paid_from_one_account_does_not_hold_back_another() {
        Household household = seedHousehold();
        UUID joint = account(household.owner(), "Joint", "CHECKING", "3000.00", "");
        UUID mine = account(household.owner(), "Mine", "CHECKING", "1500.00", "");
        UUID citi = card(household.owner(), "CITI", "0", "24.99");
        createTransaction(
                household.owner(), citi, today().minusDays(40).toString(), "-1240.00", null);
        billFrom(household.owner(), "Mortgage", "2500.00", joint);

        JsonNode tip = advice(household.owner(), month()).at("/tips/0");

        // Joint holds more, but its mortgage is due first: 3,000 − 1,240 − 2,500 is below zero.
        assertThat(tip.get("fromAccountId").asString()).isEqualTo(mine.toString());
        assertThat(tip.get("billsBefore").asString()).isEqualTo("0.0000");
        assertThat(tip.get("lowestBalance").asString()).isEqualTo("260.0000");
    }

    @Test
    void pay_with_no_account_named_counts_when_there_is_one_checking_account() {
        Household household = seedHousehold();
        UUID checking = account(household.owner(), "Riverbank Checking", "CHECKING", "500.00", "");
        UUID citi = card(household.owner(), "CITI", "-2000.00", null);
        salary(household.owner(), "4000.00");
        bill(household.owner(), "Rent", "4000.00");
        createTransaction(household.owner(), citi, today().toString(), "-90.00", null);

        JsonNode line = advice(household.owner(), month()).at("/overBy/accounts/0");

        // 500 − 4,000 of rent goes below zero before the 4,000 arrives, on the same day.
        assertThat(line.get("incomeCovers").asBoolean()).isFalse();
        assertThat(accountBalance(household.owner(), checking)).isEqualByComparingTo("500.0000");
    }

    @Test
    void no_tip_for_interest_under_one_unit_an_archived_card_or_another_currency() {
        Household household = seedHousehold();
        account(household.owner(), "Riverbank Checking", "CHECKING", "3000.00", "");
        UUID small = card(household.owner(), "Small", "0", "24.99");
        createTransaction(
                household.owner(), small, today().minusDays(10).toString(), "-20.00", null);
        UUID old = card(household.owner(), "Old", "-1240.00", "24.99");
        assertThat(household.owner().post("/api/accounts/" + old + "/archive", "").status())
                .isEqualTo(200);
        household
                .owner()
                .post(
                        "/api/accounts",
                        """
                        {"name":"Euro","type":"CREDIT_CARD","currency":"EUR",
                         "openingBalance":"-1240.00","dueDay":%d,"apr":"24.99"}
                        """
                                .formatted(day()));

        assertThat(advice(household.owner(), month()).get("tips").isEmpty()).isTrue();
    }

    // ------------------------------------------------------------------------------- internals

    private JsonNode advice(ApiClient client, YearMonth month) {
        ApiResponse response = client.get("/api/periods/" + month + "/advice");
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private static ApiResponse dismiss(ApiClient client, String key) {
        return client.post(
                "/api/tips/dismissals", "{\"key\":\"%s\"}".formatted(key.replace("\"", "")));
    }

    /**
     * @param terms extra JSON fields, starting with a comma, or empty
     */
    private UUID account(ApiClient client, String name, String type, String opening, String terms) {
        ApiResponse response =
                client.post(
                        "/api/accounts",
                        """
                        {"name":"%s","type":"%s","currency":"GBP","openingBalance":"%s"%s}
                        """
                                .formatted(name, type, opening, terms));
        if (response.status() != 201) {
            throw new AssertionError("could not create an account: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    /** A card due on today's day of the month, with an APR or none. */
    private UUID card(ApiClient client, String name, String opening, String apr) {
        return account(
                client,
                name,
                "CREDIT_CARD",
                opening,
                ",\"dueDay\":%d%s".formatted(day(), apr == null ? "" : ",\"apr\":\"" + apr + "\""));
    }

    private UUID salaryInto(ApiClient client, String amount, UUID account) {
        ApiResponse response =
                client.post(
                        "/api/income",
                        """
                        {"name":"Salary","amount":"%s","accountId":"%s",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":%d}}
                        """
                                .formatted(amount, account, day()));
        if (response.status() != 201) {
            throw new AssertionError("could not create an income source: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private UUID salary(ApiClient client, String amount) {
        ApiResponse response =
                client.post(
                        "/api/income",
                        """
                        {"name":"Salary","amount":"%s",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":%d}}
                        """
                                .formatted(amount, day()));
        if (response.status() != 201) {
            throw new AssertionError("could not create an income source: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private UUID billFrom(ApiClient client, String name, String amount, UUID paidFrom) {
        ApiResponse response =
                client.post(
                        "/api/bills",
                        """
                        {"name":"%s","expectedAmount":"%s","paidFromAccountId":"%s",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":%d}}
                        """
                                .formatted(name, amount, paidFrom, day()));
        if (response.status() != 201) {
            throw new AssertionError("could not create a bill: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private UUID bill(ApiClient client, String name, String amount) {
        ApiResponse response =
                client.post(
                        "/api/bills",
                        """
                        {"name":"%s","expectedAmount":"%s",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":%d}}
                        """
                                .formatted(name, amount, day()));
        if (response.status() != 201) {
            throw new AssertionError("could not create a bill: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private UUID envelope(ApiClient client, String name, String amount) {
        ApiResponse response =
                client.post(
                        "/api/envelopes",
                        "{\"name\":\"%s\",\"period\":\"%s\",\"amount\":\"%s\",\"categoryId\":null}"
                                .formatted(name, month(), amount));
        if (response.status() != 201) {
            throw new AssertionError("could not create an envelope: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private void logEntry(ApiClient client, UUID envelope, String amount, UUID paidWith) {
        ApiResponse response =
                client.post(
                        "/api/envelopes/" + envelope + "/entries",
                        "{\"amount\":\"%s\",\"date\":\"%s\"%s}"
                                .formatted(
                                        amount,
                                        today(),
                                        paidWith == null
                                                ? ""
                                                : ",\"paidFromAccountId\":\"" + paidWith + "\""));
        if (response.status() != 201) {
            throw new AssertionError("could not log an entry: " + response.body());
        }
    }

    /** Another household with a card that would be a tip if it were ours. */
    private UUID seedTheirCard() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID card = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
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
                                            + " VALUES (?, 'Hopper', 'GBP')",
                                    household);
                            jdbc.update(
                                    "INSERT INTO household_members (id, household_id, user_id,"
                                            + " role) VALUES (?, ?, ?, 'OWNER')",
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                            jdbc.update(
                                    "INSERT INTO accounts (id, household_id, name, type, currency,"
                                            + " opening_balance, due_day, apr)"
                                            + " VALUES (?, ?, 'Hers', 'CREDIT_CARD', 'GBP', -1240,"
                                            + " ?, 24.99)",
                                    card,
                                    household,
                                    day());
                            jdbc.update(
                                    "INSERT INTO transactions (id, household_id, account_id, date,"
                                            + " amount) VALUES (?, ?, ?, ?, -500.00)",
                                    UUID.randomUUID(),
                                    household,
                                    card,
                                    today());
                        });
        return card;
    }
}
