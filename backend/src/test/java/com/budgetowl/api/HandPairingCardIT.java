package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Pairing a card payment by hand settles the card the way every card payment made by pairing does
 * (ADR-0082, money-flow.md "Card items"): the oldest unpaid items, the debt payment and the card's
 * bill. Splitting the pair takes back exactly that.
 */
class HandPairingCardIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    private UUID account(ApiClient client, String name, String type, String opening) {
        ApiResponse made =
                client.post(
                        "/api/accounts",
                        """
                        {"name":"%s","type":"%s","currency":"GBP","openingBalance":"%s"}
                        """
                                .formatted(name, type, opening));
        assertThat(made.status()).as(made.body()).isEqualTo(201);
        return UUID.fromString(made.stringField("id"));
    }

    private UUID manualDebt(ApiClient client, UUID card) {
        ApiResponse made =
                client.post(
                        "/api/debts",
                        """
                        {"name":"Amex","kind":"CREDIT_CARD","balance":"1000.00","balanceDate":"%s",
                         "apr":"20.000","minimumPayment":"25.00","accountId":"%s","billId":null}
                        """
                                .formatted(TODAY.minusDays(20), card));
        assertThat(made.status()).as(made.body()).isEqualTo(201);
        return UUID.fromString(made.stringField("id"));
    }

    private long version(ApiClient client, UUID transaction) {
        return client.get("/api/transactions/" + transaction).numberField("version");
    }

    private JsonNode card(ApiClient client, UUID card) {
        return JSON.readTree(client.get("/api/accounts/" + card + "/card").body());
    }

    private String balance(ApiClient client, UUID account) {
        return client.get("/api/accounts/" + account).stringField("balance");
    }

    @Test
    void pairingACardPaymentByHandPaysItsItemsAndDebtAndSplittingTakesThemBack() {
        Household home = seedHousehold();
        ApiClient owner = home.owner();
        UUID checking = account(owner, "Checking", "CHECKING", "500.00");
        UUID amex = account(owner, "Amex", "CREDIT_CARD", "0.00");
        UUID debt = manualDebt(owner, amex);
        createTransaction(owner, amex, TODAY.minusDays(5).toString(), "-120.00", null);
        createTransaction(owner, amex, TODAY.minusDays(4).toString(), "-80.00", null);
        UUID credit = createTransaction(owner, amex, TODAY.toString(), "200.00", null);
        UUID outflow = createTransaction(owner, checking, TODAY.toString(), "-200.00", null);
        assertThat(card(owner, amex).get("unpaidCount").asLong()).isEqualTo(2);

        ApiResponse paired =
                owner.post(
                        "/api/transactions/" + credit + "/pair",
                        "{\"withTransactionId\":\""
                                + outflow
                                + "\",\"version\":"
                                + version(owner, credit)
                                + ",\"withVersion\":"
                                + version(owner, outflow)
                                + "}");
        assertThat(paired.status()).as(paired.body()).isEqualTo(200);
        String group = paired.stringField("id");

        assertThat(card(owner, amex).get("unpaidCount").asLong()).isZero();
        assertThat(count("card_settlement_allocations")).isEqualTo(2);
        assertThat(count("debt_payments")).isEqualTo(1);
        // 1000 x 20 / 1200 = 16.67 interest in the month's first payment; the rest is principal.
        assertThat(owner.get("/api/debts/" + debt).stringField("balance")).isEqualTo("816.6700");
        assertThat(balance(owner, amex)).isEqualTo("0.0000");
        assertThat(balance(owner, checking)).isEqualTo("300.0000");

        long pairVersion = owner.get("/api/transfers/" + group).numberField("version");
        ApiResponse split =
                owner.post(
                        "/api/transfers/" + group + "/split", "{\"version\":" + pairVersion + "}");
        assertThat(split.status()).as(split.body()).isEqualTo(200);

        assertThat(card(owner, amex).get("unpaidCount").asLong()).isEqualTo(2);
        assertThat(count("card_item_payments")).isZero();
        assertThat(count("card_settlement_allocations")).isZero();
        assertThat(count("debt_payments")).isZero();
        assertThat(owner.get("/api/debts/" + debt).stringField("balance")).isEqualTo("1000.0000");
        assertThat(balance(owner, amex)).isEqualTo("0.0000");
        assertThat(balance(owner, checking)).isEqualTo("300.0000");
    }

    @Test
    void aPairBetweenTwoBankAccountsSettlesNothing() {
        Household home = seedHousehold();
        ApiClient owner = home.owner();
        UUID checking = account(owner, "Checking", "CHECKING", "500.00");
        UUID savings = account(owner, "Savings", "SAVINGS", "0.00");
        UUID in = createTransaction(owner, savings, TODAY.toString(), "50.00", null);
        UUID out = createTransaction(owner, checking, TODAY.toString(), "-50.00", null);

        ApiResponse paired =
                owner.post(
                        "/api/transactions/" + in + "/pair",
                        "{\"withTransactionId\":\"" + out + "\",\"version\":0,\"withVersion\":0}");

        assertThat(paired.status()).as(paired.body()).isEqualTo(200);
        assertThat(count("card_settlement_allocations")).isZero();
        assertThat(count("debt_payments")).isZero();
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }
}
