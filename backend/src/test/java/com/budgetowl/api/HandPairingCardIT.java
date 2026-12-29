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

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private UUID account(ApiClient client, String name, String type, String opening) {
        return account(client, name, type, "GBP", opening);
    }

    private UUID account(
            ApiClient client, String name, String type, String currency, String opening) {
        ApiResponse made =
                client.post(
                        "/api/accounts",
                        """
                        {"name":"%s","type":"%s","currency":"%s","openingBalance":"%s"}
                        """
                                .formatted(name, type, currency, opening));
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
                                .formatted(today().minusDays(20), card));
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
        createTransaction(owner, amex, today().minusDays(5).toString(), "-120.00", null);
        createTransaction(owner, amex, today().minusDays(4).toString(), "-80.00", null);
        UUID credit = createTransaction(owner, amex, today().toString(), "200.00", null);
        UUID outflow = createTransaction(owner, checking, today().toString(), "-200.00", null);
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
        UUID in = createTransaction(owner, savings, today().toString(), "50.00", null);
        UUID out = createTransaction(owner, checking, today().toString(), "-50.00", null);

        ApiResponse paired =
                owner.post(
                        "/api/transactions/" + in + "/pair",
                        "{\"withTransactionId\":\"" + out + "\",\"version\":0,\"withVersion\":0}");

        assertThat(paired.status()).as(paired.body()).isEqualTo(200);
        assertThat(count("card_settlement_allocations")).isZero();
        assertThat(count("debt_payments")).isZero();
    }

    private ApiResponse pair(ApiClient client, UUID one, UUID other) {
        return client.post(
                "/api/transactions/" + one + "/pair",
                "{\"withTransactionId\":\""
                        + other
                        + "\",\"version\":"
                        + version(client, one)
                        + ",\"withVersion\":"
                        + version(client, other)
                        + "}");
    }

    private ApiResponse split(ApiClient client, String group) {
        long pairVersion = client.get("/api/transfers/" + group).numberField("version");
        return client.post(
                "/api/transfers/" + group + "/split", "{\"version\":" + pairVersion + "}");
    }

    @Test
    void aCardPairMadeBeforeThisReleaseSplitsExactlyAsBefore() {
        Household home = seedHousehold();
        ApiClient owner = home.owner();
        UUID checking = account(owner, "Checking", "CHECKING", "500.00");
        UUID amex = account(owner, "Amex", "CREDIT_CARD", "0.00");
        createTransaction(owner, amex, today().minusDays(5).toString(), "-120.00", null);
        UUID credit = createTransaction(owner, amex, today().toString(), "120.00", null);
        UUID outflow = createTransaction(owner, checking, today().toString(), "-120.00", null);
        // Paired the way 0.7 did: the two rows joined, nothing settled, nothing recorded.
        UUID group = UUID.randomUUID();
        jdbc.update(
                "UPDATE transactions SET transfer_group_id = ? WHERE id IN (?, ?)",
                group,
                credit,
                outflow);
        assertThat(count("card_settlement_allocations")).isZero();
        assertThat(card(owner, amex).get("unpaidCount").asLong()).isEqualTo(1);

        ApiResponse split = split(owner, group.toString());

        assertThat(split.status()).as(split.body()).isEqualTo(200);
        assertThat(card(owner, amex).get("unpaidCount").asLong()).isEqualTo(1);
        assertThat(balance(owner, amex)).isEqualTo("0.0000");
        assertThat(balance(owner, checking)).isEqualTo("380.0000");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE transfer_group_id IS NOT NULL",
                                Long.class))
                .isZero();
    }

    @Test
    void anotherPaymentPayingOtherItemsOnTheCardDoesNotBlockTheSplit() {
        Household home = seedHousehold();
        ApiClient owner = home.owner();
        UUID checking = account(owner, "Checking", "CHECKING", "500.00");
        UUID amex = account(owner, "Amex", "CREDIT_CARD", "0.00");
        createTransaction(owner, amex, today().minusDays(5).toString(), "-120.00", null);
        UUID credit = createTransaction(owner, amex, today().toString(), "120.00", null);
        UUID outflow = createTransaction(owner, checking, today().toString(), "-120.00", null);
        String group = pair(owner, credit, outflow).stringField("id");
        // A later purchase, paid by a payment of its own.
        createTransaction(owner, amex, today().toString(), "-30.00", null);
        ApiResponse paid =
                owner.post(
                        "/api/accounts/" + amex + "/card-payments",
                        "{\"fromAccountId\":\""
                                + checking
                                + "\",\"amount\":\"30.00\",\"date\":\""
                                + today()
                                + "\",\"itemIds\":[]}");
        assertThat(paid.status()).as(paid.body()).isEqualTo(201);
        assertThat(card(owner, amex).get("unpaidCount").asLong()).isZero();

        ApiResponse split = split(owner, group);

        assertThat(split.status()).as(split.body()).isEqualTo(200);
        // Only this pair's own item is unpaid again; the other payment's item stays paid.
        assertThat(card(owner, amex).get("unpaidCount").asLong()).isEqualTo(1);
        assertThat(count("card_item_payments")).isEqualTo(1);
    }

    @Test
    void aPairThatPaidMoreItemsSinceIsRefusedWithWhatToDo() {
        Household home = seedHousehold();
        ApiClient owner = home.owner();
        UUID checking = account(owner, "Checking", "CHECKING", "500.00");
        UUID amex = account(owner, "Amex", "CREDIT_CARD", "0.00");
        createTransaction(owner, amex, today().minusDays(5).toString(), "-120.00", null);
        UUID credit = createTransaction(owner, amex, today().toString(), "200.00", null);
        UUID outflow = createTransaction(owner, checking, today().toString(), "-200.00", null);
        String group = pair(owner, credit, outflow).stringField("id");
        // The same payment later pays a new purchase as well: an allocation the pairing did not
        // make.
        UUID later = createTransaction(owner, amex, today().toString(), "-30.00", null);
        jdbc.update(
                "INSERT INTO card_item_payments (id, household_id, item_id, payment_id, amount)"
                        + " SELECT gen_random_uuid(), household_id, ?, ?, 30 FROM accounts WHERE id = ?",
                later,
                credit,
                amex);

        ApiResponse split = split(owner, group);

        assertThat(split.status()).isEqualTo(409);
        assertThat(split.stringField("code")).isEqualTo("card-payment-allocated");
        assertThat(split.body()).contains("paid-since");
        assertThat(count("card_item_payments")).isEqualTo(2);
    }

    @Test
    void aCardPairAcrossTwoCurrenciesStandsButSettlesNothing() {
        Household home = seedHousehold();
        ApiClient owner = home.owner();
        UUID checking = account(owner, "Checking", "CHECKING", "500.00");
        UUID euros = account(owner, "Euro card", "CREDIT_CARD", "EUR", "0.00");
        createTransaction(owner, euros, today().minusDays(5).toString(), "-200.00", null);
        UUID credit = createTransaction(owner, euros, today().toString(), "200.00", null);
        UUID outflow = createTransaction(owner, checking, today().toString(), "-180.00", null);

        ApiResponse paired = pair(owner, credit, outflow);

        assertThat(paired.status()).as(paired.body()).isEqualTo(200);
        assertThat(card(owner, euros).get("unpaidCount").asLong()).isEqualTo(1);
        assertThat(count("card_item_payments")).isZero();
        assertThat(count("card_settlement_allocations")).isZero();
        assertThat(count("debt_payments")).isZero();
        assertThat(balance(owner, euros)).isEqualTo("0.0000");
        assertThat(balance(owner, checking)).isEqualTo("320.0000");
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }
}
