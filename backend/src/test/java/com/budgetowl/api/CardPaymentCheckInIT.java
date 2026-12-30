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
 * The weekly check-in's Bills step asks <em>Did you pay Citi?</em> for a card that is due and
 * unpaid (docs/features/money-flow.md, "Pay a card"). The rule's date arithmetic is {@code
 * CardsDueTest}; this is the rule wired to the week the caller reads.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CardPaymentCheckInIT extends CheckInTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private UUID card(ApiClient client, String name, String opening, Integer dueDay) {
        ApiResponse response =
                client.post(
                        "/api/accounts",
                        """
                        {"name":"%s","type":"CREDIT_CARD","currency":"GBP","openingBalance":"%s",
                         "dueDay":%s}
                        """
                                .formatted(name, opening, dueDay == null ? "null" : dueDay));
        assertThat(response.status()).as(response.body()).isEqualTo(201);
        return UUID.fromString(response.stringField("id"));
    }

    private static JsonNode billsStep(ApiClient client) {
        ApiResponse response = client.get("/api/check-ins/current");
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        for (JsonNode step : JSON.readTree(response.body()).get("steps")) {
            if (step.get("step").asString().equals("BILLS")) {
                return step;
            }
        }
        return null;
    }

    @Test
    void a_card_due_this_week_that_owes_and_has_not_been_paid_is_asked_about() {
        Household household = seedHousehold();
        UUID citi = card(household.owner(), "Citi", "-250.00", today().plusDays(3).getDayOfMonth());
        household
                .owner()
                .post(
                        "/api/accounts/" + citi + "/debt",
                        "{\"minimumPayment\":\"35.00\",\"apr\":\"22.9\"}");

        JsonNode step = billsStep(household.owner());

        assertThat(step).as("the Bills step is shown for a card to ask about").isNotNull();
        JsonNode due = step.get("cardsDue");
        assertThat(due).hasSize(1);
        assertThat(due.get(0).get("accountId").asString()).isEqualTo(citi.toString());
        assertThat(due.get(0).get("name").asString()).isEqualTo("Citi");
        assertThat(due.get(0).get("owed").get("amount").asString()).isEqualTo("250.0000");
        assertThat(due.get(0).get("minimumPayment").get("amount").asString()).isEqualTo("35.0000");
        assertThat(due.get(0).get("currency").asString()).isEqualTo("GBP");
        assertThat(due.get(0).get("dueDate").asString()).isEqualTo(today().plusDays(3).toString());
        assertThat(step.get("answered").asBoolean())
                .as("a question to pay, not a question the check-in waits on")
                .isTrue();
    }

    @Test
    void a_payment_since_the_last_statement_day_answers_it() {
        Household household = seedHousehold();
        UUID citi = card(household.owner(), "Citi", "-250.00", today().plusDays(3).getDayOfMonth());
        UUID checking = createAccount(household.owner(), "Checking", null);
        assertThat(billsStep(household.owner())).isNotNull();

        ApiResponse paid =
                household
                        .owner()
                        .post(
                                "/api/card-payments",
                                """
                                {"fromAccountId":"%s","date":"%s",
                                 "cards":[{"accountId":"%s","amount":"50.00"}]}
                                """
                                        .formatted(checking, today(), citi));
        assertThat(paid.status()).as(paid.body()).isEqualTo(201);

        assertThat(billsStep(household.owner()))
                .as("nothing left to ask about, so the step is not shown")
                .isNull();
    }

    @Test
    void a_card_with_no_due_day_a_card_owing_nothing_and_a_far_off_due_date_are_never_asked() {
        Household household = seedHousehold();
        card(household.owner(), "No due day", "-250.00", null);
        card(household.owner(), "Owes nothing", "0.00", today().plusDays(3).getDayOfMonth());
        card(household.owner(), "Far off", "-250.00", today().plusDays(15).getDayOfMonth());

        assertThat(billsStep(household.owner())).isNull();
    }

    @Test
    void a_viewer_reads_the_question_too() {
        Household household = seedHousehold();
        card(household.owner(), "Citi", "-250.00", today().plusDays(3).getDayOfMonth());

        JsonNode step = billsStep(household.viewer());

        assertThat(step).isNotNull();
        assertThat(step.get("cardsDue")).hasSize(1);
    }
}
