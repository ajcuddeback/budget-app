package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** "Where to pay" on a bill and a debt (bills-and-income.md). */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class PayUrlIT extends ApiTestBase {

    @Test
    void a_bill_keeps_its_address_and_shows_its_host() {
        Household household = seedHousehold();

        ApiResponse created = bill(household.owner(), "\"https://www.autofin.com/pay?x=1\"");

        assertThat(created.status()).isEqualTo(201);
        assertThat(created.stringField("payUrl")).isEqualTo("https://www.autofin.com/pay?x=1");
        assertThat(created.stringField("payAtHost")).isEqualTo("autofin.com");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "javascript:alert(1)",
                "data:text/html,hi",
                "file:///etc/passwd",
                "http://example.com",
                "https://user:pass@example.com",
                "example.com"
            })
    void anything_but_https_or_http_at_home_is_refused_naming_the_field(String url) {
        Household household = seedHousehold();

        ApiResponse refused = bill(household.owner(), "\"" + url + "\"");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("payUrl");
    }

    @Test
    void an_address_over_the_cap_is_refused() {
        Household household = seedHousehold();

        ApiResponse refused =
                bill(household.owner(), "\"https://example.com/" + "a".repeat(2048) + "\"");

        assertThat(refused.status()).isEqualTo(400);
    }

    @Test
    void a_linked_bill_and_debt_share_the_address_only_one_has() {
        Household household = seedHousehold();
        UUID bill =
                UUID.fromString(
                        bill(household.owner(), "\"https://autofin.com/pay\"").stringField("id"));
        UUID debt = createDebt(household.owner(), "Car loan", "18400.00", "6.400", "342.00", bill);

        ApiResponse onDebt = household.owner().get("/api/debts/" + debt);
        assertThat(onDebt.body()).contains("\"payUrl\":null");
        assertThat(onDebt.stringField("payAtUrl")).isEqualTo("https://autofin.com/pay");
        assertThat(onDebt.stringField("payAtHost")).isEqualTo("autofin.com");

        ApiResponse own =
                household
                        .owner()
                        .patch(
                                "/api/debts/" + debt,
                                "{\"version\":%d,\"payUrl\":\"https://lender.example/pay\"}"
                                        .formatted(onDebt.numberField("version")));
        assertThat(own.status()).isEqualTo(200);
        assertThat(household.owner().get("/api/debts/" + debt).stringField("payAtHost"))
                .isEqualTo("lender.example");
    }

    @Test
    void a_viewer_sees_it_and_cannot_change_it() {
        Household household = seedHousehold();
        UUID bill =
                UUID.fromString(
                        bill(household.owner(), "\"https://autofin.com/pay\"").stringField("id"));

        assertThat(
                        household
                                .viewer()
                                .patch("/api/bills/" + bill, "{\"version\":0,\"payUrl\":null}")
                                .status())
                .isEqualTo(403);
        assertThat(household.viewer().get("/api/bills?period=2099-01").body())
                .contains("\"payAtHost\":\"autofin.com\"");
    }

    private ApiResponse bill(ApiClient client, String payUrl) {
        return client.post(
                "/api/bills",
                """
                {"name":"Car payment","expectedAmount":"342.00",
                 "schedule":{"kind":"MONTHLY","dayOfMonth":5},"payUrl":%s}
                """
                        .formatted(payUrl));
    }
}
