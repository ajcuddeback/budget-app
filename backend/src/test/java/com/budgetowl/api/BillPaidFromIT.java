package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** A bill says which account it is paid from (bills-and-income.md). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@CoversMoneyWrites(
        value = {
            "PlanLinkService#markBillPaidWithTransaction(UUID, UUID, LocalDate, UUID)",
            "PlanLinkService#recordOccurrence"
        },
        writers = {com.budgetowl.planlink.service.PlanLinkService.class})
class BillPaidFromIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static String today() {
        return LocalDate.now(ZoneOffset.UTC).toString();
    }

    private static String thisMonth() {
        return YearMonth.now(ZoneOffset.UTC).toString();
    }

    @Test
    void a_bill_names_its_card_and_the_page_groups_by_it() {
        Household household = seedHousehold();
        UUID citi = account(household.owner(), "CITI", "CREDIT_CARD", "GBP");
        bill(household.owner(), "Netflix", "15.00", citi);
        bill(household.owner(), "Spotify", "12.00", citi);
        bill(household.owner(), "Rent", "1200.00", null);

        JsonNode page = page(household.owner());
        JsonNode netflix = billNamed(page, "Netflix");
        assertThat(netflix.get("paidFromAccountId").asString()).isEqualTo(citi.toString());
        assertThat(netflix.get("paidFromAccountName").asString()).isEqualTo("CITI");
        assertThat(netflix.get("paidFromCard").asBoolean()).isTrue();
        assertThat(netflix.get("paidFromAccountArchived").asBoolean()).isFalse();
        assertThat(billNamed(page, "Rent").get("paidFromAccountId").isNull()).isTrue();

        assertThat(page.get("byAccount")).hasSize(1);
        JsonNode onAmex = page.get("byAccount").get(0);
        assertThat(onAmex.get("accountName").asString()).isEqualTo("CITI");
        assertThat(onAmex.get("billIds")).hasSize(2);
        assertThat(onAmex.get("total").asString()).isEqualTo("27.0000");
    }

    @Test
    void a_bill_paid_on_its_card_is_an_unpaid_card_item_and_whats_left_does_not_move() {
        Household household = seedHousehold();
        UUID citi = account(household.owner(), "CITI", "CREDIT_CARD", "GBP");
        UUID netflix = bill(household.owner(), "Netflix", "15.00", citi);
        String left = summary(household.owner()).stringField("left");

        String due =
                billNamed(page(household.owner()), "Netflix")
                        .get("occurrences")
                        .get(0)
                        .get("dueDate")
                        .asString();
        ApiResponse paid =
                household
                        .owner()
                        .put(
                                "/api/bills/" + netflix + "/occurrences/" + due,
                                "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\"}"
                                        .formatted(citi));
        assertThat(paid.status()).isEqualTo(200);
        assertThat(paid.stringField("paidFromAccountName")).isEqualTo("CITI");

        ApiResponse card = household.owner().get("/api/accounts/" + citi + "/card");
        assertThat(card.numberField("unpaidCount")).isEqualTo(1);
        assertThat(summary(household.owner()).stringField("left")).isEqualTo(left);
    }

    @Test
    void a_payment_keeps_the_account_it_used_when_the_bill_changes_its_own() {
        Household household = seedHousehold();
        UUID citi = account(household.owner(), "CITI", "CREDIT_CARD", "GBP");
        UUID checking = account(household.owner(), "Checking", "CHECKING", "GBP");
        UUID netflix = bill(household.owner(), "Netflix", "15.00", citi);
        String due =
                billNamed(page(household.owner()), "Netflix")
                        .get("occurrences")
                        .get(0)
                        .get("dueDate")
                        .asString();
        household
                .owner()
                .put(
                        "/api/bills/" + netflix + "/occurrences/" + due,
                        "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\"}".formatted(checking));

        ApiResponse moved =
                household
                        .owner()
                        .patch(
                                "/api/bills/" + netflix,
                                "{\"version\":0,\"paidFromAccountId\":null}");
        assertThat(moved.body()).contains("\"paidFromAccountId\":null");

        JsonNode occurrence =
                billNamed(page(household.owner()), "Netflix").get("occurrences").get(0);
        assertThat(occurrence.get("paidFromAccountName").asString()).isEqualTo("Checking");
    }

    @Test
    void an_archived_account_keeps_showing_marked_and_cannot_be_chosen_again() {
        Household household = seedHousehold();
        UUID citi = account(household.owner(), "CITI", "CREDIT_CARD", "GBP");
        UUID netflix = bill(household.owner(), "Netflix", "15.00", citi);
        assertThat(household.owner().post("/api/accounts/" + citi + "/archive", "{}").status())
                .isEqualTo(200);

        JsonNode shown = billNamed(page(household.owner()), "Netflix");
        assertThat(shown.get("paidFromAccountName").asString()).isEqualTo("CITI");
        assertThat(shown.get("paidFromAccountArchived").asBoolean()).isTrue();

        ApiResponse again =
                household
                        .owner()
                        .post(
                                "/api/bills",
                                """
                                {"name":"Spotify","expectedAmount":"12.00",
                                 "schedule":{"kind":"MONTHLY","dayOfMonth":3},
                                 "paidFromAccountId":"%s"}
                                """
                                        .formatted(citi));
        assertThat(again.status()).isEqualTo(409);
        assertThat(again.stringField("code")).isEqualTo("account-archived");
        assertThat(netflix).isNotNull();
    }

    @Test
    void an_account_in_another_currency_is_refused_naming_the_field() {
        Household household = seedHousehold();
        UUID dollars = account(household.owner(), "Dollars", "CHECKING", "USD");

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/bills",
                                """
                                {"name":"Netflix","expectedAmount":"15.00",
                                 "schedule":{"kind":"MONTHLY","dayOfMonth":3},
                                 "paidFromAccountId":"%s"}
                                """
                                        .formatted(dollars));

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("paidFromAccountId").contains("currency-mismatch");
    }

    @Test
    void a_viewer_sees_it_and_cannot_change_it() {
        Household household = seedHousehold();
        UUID citi = account(household.owner(), "CITI", "CREDIT_CARD", "GBP");
        UUID netflix = bill(household.owner(), "Netflix", "15.00", null);

        assertThat(
                        household
                                .viewer()
                                .patch(
                                        "/api/bills/" + netflix,
                                        "{\"version\":0,\"paidFromAccountId\":\"%s\"}"
                                                .formatted(citi))
                                .status())
                .isEqualTo(403);
    }

    // ------------------------------------------------------------------------------- internals

    private UUID account(ApiClient client, String name, String type, String currency) {
        ApiResponse response =
                client.post(
                        "/api/accounts",
                        """
                        {"name":"%s","type":"%s","currency":"%s","openingBalance":"0.0000"}
                        """
                                .formatted(name, type, currency));
        if (response.status() != 201) {
            throw new AssertionError("could not create an account: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private UUID bill(ApiClient client, String name, String amount, UUID paidFrom) {
        int day = LocalDate.parse(today()).getDayOfMonth();
        ApiResponse response =
                client.post(
                        "/api/bills",
                        """
                        {"name":"%s","expectedAmount":"%s",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":%d}%s}
                        """
                                .formatted(
                                        name,
                                        amount,
                                        day,
                                        paidFrom == null
                                                ? ""
                                                : ",\"paidFromAccountId\":\"" + paidFrom + "\""));
        if (response.status() != 201) {
            throw new AssertionError("could not create a bill: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private JsonNode page(ApiClient client) {
        return JSON.readTree(client.get("/api/bills?period=" + thisMonth()).body());
    }

    private ApiResponse summary(ApiClient client) {
        return client.get("/api/periods/" + thisMonth() + "/summary");
    }

    private static JsonNode billNamed(JsonNode page, String name) {
        for (JsonNode bill : page.get("content")) {
            if (name.equals(bill.get("name").asString())) {
                return bill;
            }
        }
        throw new AssertionError("no bill named " + name);
    }
}
