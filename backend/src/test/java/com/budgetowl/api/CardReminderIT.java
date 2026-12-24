package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the phone books card reminders from (docs/features/money-flow.md, "Card reminders"; #23):
 * the household's unpaid card items from the last week, ids and dates only.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CardReminderIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    @Test
    void lists_the_last_weeks_unpaid_card_items_newest_first_with_no_amount_or_payee() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card");
        UUID weekOld = spend(household.owner(), card, 7, "-12.00");
        UUID yesterday = spend(household.owner(), card, 1, "-4.50");
        spend(household.owner(), card, 8, "-30.00");

        JsonNode items = reminders(household.owner());

        assertThat(ids(items)).containsExactly(yesterday.toString(), weekOld.toString());
        JsonNode first = items.get(0);
        assertThat(first.get("accountId").asString()).isEqualTo(card.toString());
        assertThat(first.get("date").asString()).isEqualTo(TODAY.minusDays(1).toString());
        assertThat(first.propertyNames())
                .containsExactlyInAnyOrder("transactionId", "accountId", "date");
    }

    @Test
    void a_paid_item_drops_out_a_part_paid_one_stays_and_undoing_the_payment_brings_it_back() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card");
        UUID checking = createAccount(household.owner(), "Checking", null);
        UUID paid = spend(household.owner(), card, 2, "-40.00");
        UUID partPaid = spend(household.owner(), card, 1, "-25.00");

        ApiResponse payment = pay(household.owner(), card, checking, "50.00", paid);

        assertThat(payment.status()).as(payment.body()).isEqualTo(201);
        assertThat(ids(reminders(household.owner()))).containsExactly(partPaid.toString());

        String transfer = payment.stringField("transferGroupId");
        assertThat(household.owner().delete("/api/transfers/" + transfer).status()).isEqualTo(204);

        assertThat(ids(reminders(household.owner())))
                .containsExactly(partPaid.toString(), paid.toString());
    }

    @Test
    void only_spending_on_open_cards_counts() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card");
        UUID closed = card(household.owner(), "Old Card");
        UUID checking = createAccount(household.owner(), "Checking", null);
        UUID item = spend(household.owner(), card, 1, "-9.00");
        spend(household.owner(), card, 1, "12.00");
        spend(household.owner(), checking, 1, "-3.00");
        spend(household.owner(), closed, 1, "-5.00");
        assertThat(household.owner().post("/api/accounts/" + closed + "/archive", "").status())
                .isEqualTo(200);
        ApiResponse transfer =
                household
                        .owner()
                        .post(
                                "/api/transfers",
                                """
                                {"fromAccountId":"%s","toAccountId":"%s","date":"%s",
                                 "amount":"7.00"}
                                """
                                        .formatted(card, checking, TODAY.minusDays(1)));
        assertThat(transfer.status()).as(transfer.body()).isEqualTo(201);

        assertThat(ids(reminders(household.owner()))).containsExactly(item.toString());
    }

    @Test
    void spending_recorded_before_the_card_counted_items_is_not_listed() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card");
        spend(household.owner(), card, 1, "-9.00");
        jdbc.update(
                "UPDATE accounts SET card_items_since = now() + interval '1 minute' WHERE id = ?",
                card);

        assertThat(reminders(household.owner())).isEmpty();
    }

    @Test
    void a_household_with_no_cards_has_none() {
        Household household = seedHousehold();

        assertThat(reminders(household.owner())).isEmpty();
    }

    @Test
    void every_member_reads_them_on_the_session_and_the_phone_and_a_stranger_is_refused() {
        Household household = seedHousehold();
        UUID card = card(household.owner(), "Travel Card");
        UUID item = spend(household.owner(), card, 1, "-9.00");

        assertThat(ids(reminders(household.member()))).containsExactly(item.toString());
        assertThat(ids(reminders(household.viewer()))).containsExactly(item.toString());
        assertThat(ids(reminders(mobile(VIEWER_EMAIL, VIEWER_SECRET, "Phone"))))
                .containsExactly(item.toString());
        assertThat(anonymous().get("/api/card-reminders").status()).isEqualTo(401);
    }

    // ---------------------------------------------------------------------------- helpers

    private static UUID card(ApiClient client, String name) {
        ApiResponse response =
                client.post(
                        "/api/accounts",
                        """
                        {"name":"%s","type":"CREDIT_CARD","currency":"GBP","openingBalance":"0.00"}
                        """
                                .formatted(name));
        assertThat(response.status()).as(response.body()).isEqualTo(201);
        return UUID.fromString(response.stringField("id"));
    }

    private UUID spend(ApiClient client, UUID account, int daysAgo, String amount) {
        return createTransaction(
                client, account, TODAY.minusDays(daysAgo).toString(), amount, null);
    }

    private static ApiResponse pay(
            ApiClient client, UUID card, UUID from, String amount, UUID item) {
        return client.post(
                "/api/accounts/" + card + "/card-payments",
                """
                {"fromAccountId":"%s","amount":"%s","date":"%s","itemIds":["%s"]}
                """
                        .formatted(from, amount, TODAY, item));
    }

    private static JsonNode reminders(ApiClient client) {
        ApiResponse response = client.get("/api/card-reminders");
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body()).get("items");
    }

    private static List<String> ids(JsonNode items) {
        List<String> ids = new ArrayList<>();
        for (JsonNode item : items) {
            ids.add(item.get("transactionId").asString());
        }
        return ids;
    }
}
