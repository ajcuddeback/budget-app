package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * A transaction is dated between 1900 and 9999 whichever way it is written, because the rule is in
 * {@code Transaction} itself and not in one service (docs/features/net-worth-history.md): a date in
 * year 1 would otherwise start a history 739,000 days long. Every path answers {@code 400
 * validation-failed} naming the field, and writes nothing.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class TransactionDateRuleIT extends ApiTestBase {

    private static final String YEAR_ONE = "0001-01-01";

    private UUID account(ApiClient owner, String name, String type) {
        ApiResponse created =
                owner.post(
                        "/api/accounts",
                        """
                        {"name":"%s","type":"%s","currency":"GBP","openingBalance":"0.0000"}
                        """
                                .formatted(name, type));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private void refused(ApiResponse response, String field) {
        assertThat(response.status()).as(response.body()).isEqualTo(400);
        assertThat(response.stringField("code")).isEqualTo("validation-failed");
        assertThat(response.body()).contains("\"field\":\"" + field + "\"");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM transactions", Long.class)).isZero();
    }

    @Test
    void a_transfer_dated_in_year_one_is_refused() {
        Household household = seedHousehold();
        UUID from = account(household.owner(), "Current", "CHECKING");
        UUID to = account(household.owner(), "Savings", "SAVINGS");

        refused(
                household
                        .owner()
                        .post(
                                "/api/transfers",
                                """
                                {"fromAccountId":"%s","toAccountId":"%s","date":"%s","amount":"1.00"}
                                """
                                        .formatted(from, to, YEAR_ONE)),
                "date");
    }

    @Test
    void a_card_charge_dated_in_year_one_is_refused() {
        Household household = seedHousehold();
        UUID card = account(household.owner(), "AMEX", "CREDIT_CARD");

        refused(
                household
                        .owner()
                        .post(
                                "/api/accounts/" + card + "/card-charges",
                                "{\"kind\":\"INTEREST\",\"amount\":\"1.00\",\"date\":\"%s\"}"
                                        .formatted(YEAR_ONE)),
                "date");
    }

    @Test
    void a_bill_paid_from_an_account_on_a_year_one_date_is_refused() {
        Household household = seedHousehold();
        UUID current = account(household.owner(), "Current", "CHECKING");
        ApiResponse bill =
                household
                        .owner()
                        .post(
                                "/api/bills",
                                """
                                {"name":"Rent","expectedAmount":"10.00",
                                 "schedule":{"kind":"MONTHLY","dayOfMonth":5}}
                                """);
        assertThat(bill.status()).as(bill.body()).isEqualTo(201);

        ApiResponse paid =
                household
                        .owner()
                        .put(
                                "/api/bills/" + bill.stringField("id") + "/occurrences/2026-08-05",
                                "{\"status\":\"PAID\",\"paidFromAccountId\":\"%s\",\"paidDate\":\"%s\"}"
                                        .formatted(current, YEAR_ONE));

        refused(paid, "paidDate");
    }

    @Test
    void an_envelope_entry_paid_from_an_account_on_a_year_one_date_is_refused() {
        Household household = seedHousehold();
        UUID current = account(household.owner(), "Current", "CHECKING");
        ApiResponse envelope =
                household
                        .owner()
                        .post(
                                "/api/envelopes",
                                """
                                {"name":"Food","period":"2026-12","amount":"400.00",
                                 "categoryId":null,"repeats":false}
                                """);
        assertThat(envelope.status()).as(envelope.body()).isEqualTo(201);

        ApiResponse entry =
                household
                        .owner()
                        .post(
                                "/api/envelopes/" + envelope.stringField("id") + "/entries",
                                """
                                {"amount":"5.00","date":"%s","paidFromAccountId":"%s"}
                                """
                                        .formatted(YEAR_ONE, current));

        refused(entry, "date");
    }
}
