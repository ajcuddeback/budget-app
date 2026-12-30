package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Selling an asset into an account, and saying what was paid (#103, ADR-0045, CLAUDE.md rule 13):
 * every test that moves money asserts <b>the account's balance</b>, not only the asset.
 *
 * <p>The accounts these tests create are in GBP with an opening balance of 100.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@CoversMoneyWrites(
        value = {"AssetSaleService#sell", "AssetSaleService#undoSale"},
        writers = {com.budgetowl.asset.service.AssetSaleService.class})
class AssetSaleIT extends ApiTestBase {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    /** 10 troy ounces, with no price: it was owned before. */
    private static String gold() {
        return """
            {"name":"Coins","kind":"PRECIOUS_METAL","valuation":"MANUAL","metal":"GOLD",
             "quantity":"10","unit":"TROY_OUNCE","purity":"0.9999","value":"1000",
             "valueAsOf":"%s","currency":"GBP"}
            """
                .formatted(today());
    }

    /** The same, bought for 1,000 from an account. */
    private static String goldPaid(UUID from) {
        return """
               {"name":"Coins","kind":"PRECIOUS_METAL","valuation":"MANUAL","metal":"GOLD",
                "quantity":"10","unit":"TROY_OUNCE","purity":"0.9999","value":"1000",
                "valueAsOf":"%s","currency":"GBP","paid":"1000.00"%s}
               """
                .formatted(today(), from == null ? "" : ",\"paidFromAccountId\":\"" + from + "\"");
    }

    private static String home() {
        return """
            {"name":"Home","kind":"PROPERTY","valuation":"MANUAL","value":"410000.00",
             "valueAsOf":"%s","currency":"GBP"}
            """
                .formatted(today().minusDays(30));
    }

    private static final String THEIR_HOUSEHOLD = "Hopper";

    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = ?", THEIR_HOUSEHOLD);
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    // ------------------------------------------------------------------------- selling a metal

    @Test
    void selling_part_of_a_holding_into_an_account_moves_the_balance_and_keeps_the_rest() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), gold());
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);

        ApiResponse sold =
                household
                        .owner()
                        .post("/api/assets/" + gold + "/sale", sale("4", "500.00", riverbank));

        assertThat(sold.status()).as(sold.body()).isEqualTo(200);
        JsonNode body = json(sold);
        assertThat(body.path("soldOut").asBoolean()).isFalse();
        assertThat(body.path("quantity").asString()).isEqualTo("4.000000");
        assertThat(body.path("holdingQuantity").asString()).isEqualTo("6.000000");
        assertThat(body.path("received").asString()).isEqualTo("500.0000");
        assertThat(body.path("accountId").asString()).isEqualTo(riverbank.toString());
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("600.0000");
        UUID transaction = UUID.fromString(body.path("transactionId").asString());
        Map<String, Object> row =
                jdbc.queryForMap(
                        """
                        SELECT t.account_id, t.date, t.amount, t.status, p.name AS payee,
                               t.category_id
                          FROM transactions t LEFT JOIN payees p ON p.id = t.payee_id
                         WHERE t.id = ?
                        """,
                        transaction);
        assertThat(row.get("account_id")).isEqualTo(riverbank);
        assertThat(row.get("date").toString()).isEqualTo(today().toString());
        assertThat((BigDecimal) row.get("amount")).isEqualByComparingTo("500.00");
        assertThat(row.get("payee")).isEqualTo("Coins");
        assertThat(row.get("category_id")).as("no category: it is not income").isNull();
        // The holding is what is left, and still counts.
        JsonNode asset = json(household.owner().get("/api/assets/" + gold));
        assertThat(asset.path("quantity").asString()).isEqualTo("6.000000");
        assertThat(asset.path("sold").asBoolean()).isFalse();
        assertThat(asset.path("soldOn").isNull()).isTrue();
        // The entry says what it recorded.
        JsonNode entry = entries(household.owner(), gold).path("content").get(0);
        assertThat(entry.path("kind").asString()).isEqualTo("SOLD");
        assertThat(entry.path("amount").asString()).isEqualTo("500.0000");
        assertThat(entry.path("transactionId").asString()).isEqualTo(transaction.toString());
        assertThat(entry.path("accountId").asString()).isEqualTo(riverbank.toString());
    }

    @Test
    void selling_all_defaults_to_everything_and_moves_the_holding_to_sold() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), gold());
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        String assetsBefore = household.owner().get("/api/net-worth").stringField("assets");

        ApiResponse sold =
                household
                        .owner()
                        .post("/api/assets/" + gold + "/sale", sale(null, "980.00", riverbank));

        assertThat(sold.status()).as(sold.body()).isEqualTo(200);
        assertThat(json(sold).path("soldOut").asBoolean()).isTrue();
        assertThat(json(sold).path("quantity").asString()).isEqualTo("10.000000");
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("1080.0000");
        JsonNode asset = json(household.owner().get("/api/assets/" + gold));
        assertThat(asset.path("quantity").asString()).isEqualTo("0.000000");
        assertThat(asset.path("sold").asBoolean()).isTrue();
        assertThat(asset.path("soldOn").asString()).isEqualTo(today().toString());
        // It counts for nothing from the day it was sold, whatever its typed value was.
        assertThat(new BigDecimal(asset.path("value").asString())).isEqualByComparingTo("0");
        assertThat(new BigDecimal(household.owner().get("/api/net-worth").stringField("assets")))
                .isLessThan(new BigDecimal(assetsBefore));
        // It moves from the active list to the sold list, and is still in the list of everything.
        assertThat(names(household.owner(), "ACTIVE")).doesNotContain("Coins");
        assertThat(names(household.owner(), "SOLD")).containsExactly("Coins");
        assertThat(names(household.owner(), "ALL")).contains("Coins");
        assertThat(names(household.owner(), null)).contains("Coins");
        // Its history is kept.
        assertThat(entries(household.owner(), gold).path("content")).hasSize(2);
        // Nothing left to sell.
        ApiResponse again =
                household.owner().post("/api/assets/" + gold + "/sale", sale(null, "1", null));
        assertThat(again.status()).isEqualTo(400);
        assertThat(count("transactions")).isEqualTo(1);
    }

    @Test
    void a_sale_with_no_account_writes_no_transaction_and_leaves_the_balance() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), gold());
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);

        ApiResponse sold =
                household.owner().post("/api/assets/" + gold + "/sale", sale("3", "400.00", null));

        assertThat(sold.status()).as(sold.body()).isEqualTo(200);
        assertThat(json(sold).path("transactionId").isNull()).isTrue();
        assertThat(json(sold).path("accountId").isNull()).isTrue();
        assertThat(count("transactions")).isZero();
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("100.0000");
        JsonNode entry = entries(household.owner(), gold).path("content").get(0);
        assertThat(entry.path("amount").asString()).isEqualTo("400.0000");
        assertThat(entry.path("transactionId").isNull()).isTrue();
        // Undoing it removes the entry and nothing else.
        assertThat(
                        household
                                .owner()
                                .delete(
                                        "/api/assets/"
                                                + gold
                                                + "/metal-entries/"
                                                + entry.path("id").asString())
                                .status())
                .isEqualTo(204);
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("100.0000");
    }

    @Test
    void undoing_a_sale_removes_what_it_recorded_and_restores_the_holding() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), gold());
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        ApiResponse sold =
                household
                        .owner()
                        .post("/api/assets/" + gold + "/sale", sale(null, "980.00", riverbank));
        UUID entry = UUID.fromString(sold.stringField("entryId"));
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("1080.0000");

        ApiResponse undone =
                household.owner().delete("/api/assets/" + gold + "/metal-entries/" + entry);

        assertThat(undone.status()).as(undone.body()).isEqualTo(204);
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("100.0000");
        assertThat(count("transactions")).isZero();
        JsonNode asset = json(household.owner().get("/api/assets/" + gold));
        assertThat(asset.path("quantity").asString()).isEqualTo("10.000000");
        assertThat(asset.path("sold").asBoolean()).isFalse();
        assertThat(asset.path("soldOn").isNull()).isTrue();
        assertThat(names(household.owner(), "ACTIVE")).contains("Coins");
        assertThat(new BigDecimal(asset.path("value").asString())).isEqualByComparingTo("1000");
    }

    @ParameterizedTest
    @ValueSource(strings = {"RECONCILED", "EXTERNAL"})
    void undoing_a_sale_the_bank_has_settled_is_refused_and_changes_nothing(String how) {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), gold());
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        ApiResponse sold =
                household
                        .owner()
                        .post("/api/assets/" + gold + "/sale", sale("4", "500.00", riverbank));
        UUID entry = UUID.fromString(sold.stringField("entryId"));
        settle(UUID.fromString(sold.stringField("transactionId")), how);

        ApiResponse refused =
                household.owner().delete("/api/assets/" + gold + "/metal-entries/" + entry);

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("asset-sale-settled");
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("600.0000");
        assertThat(count("transactions")).isEqualTo(1);
        assertThat(json(household.owner().get("/api/assets/" + gold)).path("quantity").asString())
                .isEqualTo("6.000000");
        assertThat(entries(household.owner(), gold).path("content")).hasSize(2);
    }

    @Test
    void deleting_the_sales_transaction_from_the_ledger_leaves_the_sale_on_record() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), gold());
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        ApiResponse sold =
                household
                        .owner()
                        .post("/api/assets/" + gold + "/sale", sale("4", "500.00", riverbank));

        assertThat(
                        household
                                .owner()
                                .delete("/api/transactions/" + sold.stringField("transactionId"))
                                .status())
                .isEqualTo(204);

        JsonNode entry = entries(household.owner(), gold).path("content").get(0);
        assertThat(entry.path("kind").asString()).isEqualTo("SOLD");
        assertThat(entry.path("transactionId").isNull()).isTrue();
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("100.0000");
        // And undoing it now deletes nothing from the ledger.
        assertThat(
                        household
                                .owner()
                                .delete(
                                        "/api/assets/"
                                                + gold
                                                + "/metal-entries/"
                                                + entry.path("id").asString())
                                .status())
                .isEqualTo(204);
    }

    @Test
    void a_sale_paired_into_a_transfer_is_not_the_sales_to_delete() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), gold());
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID savings = createAccount(household.owner(), "Savings", null);
        ApiResponse sold =
                household
                        .owner()
                        .post("/api/assets/" + gold + "/sale", sale("4", "500.00", riverbank));
        UUID deposit = UUID.fromString(sold.stringField("transactionId"));
        UUID out =
                createTransaction(household.owner(), savings, today().toString(), "-500.00", null);
        ApiResponse paired =
                household
                        .owner()
                        .post(
                                "/api/transactions/" + deposit + "/pair",
                                "{\"withTransactionId\":\"%s\",\"version\":%d,\"withVersion\":%d}"
                                        .formatted(
                                                out,
                                                household
                                                        .owner()
                                                        .get("/api/transactions/" + deposit)
                                                        .numberField("version"),
                                                household
                                                        .owner()
                                                        .get("/api/transactions/" + out)
                                                        .numberField("version")));
        assertThat(paired.status()).as(paired.body()).isEqualTo(200);

        ApiResponse undone =
                household
                        .owner()
                        .delete(
                                "/api/assets/"
                                        + gold
                                        + "/metal-entries/"
                                        + sold.stringField("entryId"));

        assertThat(undone.status()).isEqualTo(204);
        assertThat(count("transactions")).as("both legs of the transfer survive").isEqualTo(2);
    }

    // --------------------------------------------------------------------------- gain and loss

    @Test
    void a_sale_reads_its_gain_or_loss_by_average_cost_when_the_cost_is_known() {
        Household household = seedHousehold();
        UUID bought = createAccount(household.owner(), "Bought from", null);
        UUID into = createAccount(household.owner(), "Into", null);
        UUID gold = create(household.owner(), goldPaid(bought));
        assertThat(accountBalance(household.owner(), bought)).isEqualByComparingTo("-900.0000");

        ApiResponse part =
                household.owner().post("/api/assets/" + gold + "/sale", sale("4", "500.00", into));
        ApiResponse rest =
                household.owner().post("/api/assets/" + gold + "/sale", sale(null, "500.00", into));

        assertThat(json(part).path("costBasis").asString()).isEqualTo("400.0000");
        assertThat(json(part).path("gain").asString()).isEqualTo("100.0000");
        assertThat(json(rest).path("costBasis").asString()).isEqualTo("600.0000");
        assertThat(json(rest).path("gain").asString()).isEqualTo("-100.0000");
        // The list carries the same, as information only.
        JsonNode listed = entries(household.owner(), gold).path("content");
        List<String> gains = new ArrayList<>();
        for (JsonNode entry : listed) {
            if ("SOLD".equals(entry.path("kind").asString())) {
                gains.add(entry.path("gain").asString());
            }
        }
        assertThat(gains).containsExactlyInAnyOrder("100.0000", "-100.0000");
        assertThat(accountBalance(household.owner(), into)).isEqualByComparingTo("1100.0000");
    }

    @Test
    void a_holding_owned_before_has_no_known_cost_so_no_gain() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), gold());

        ApiResponse sold =
                household.owner().post("/api/assets/" + gold + "/sale", sale("4", "500.00", null));

        assertThat(json(sold).path("costBasis").isNull()).isTrue();
        assertThat(json(sold).path("gain").isNull()).isTrue();
    }

    // ------------------------------------------------------------------------ buying, add more

    @Test
    void a_holding_added_with_what_was_paid_records_the_money_leaving_the_account() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);

        UUID gold = create(household.owner(), goldPaid(riverbank));

        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("-900.0000");
        JsonNode entry = entries(household.owner(), gold).path("content").get(0);
        assertThat(entry.path("kind").asString()).isEqualTo("BOUGHT");
        assertThat(entry.path("amount").asString()).isEqualTo("1000.0000");
        assertThat(entry.path("opening").asBoolean()).as("a purchase, not owned before").isFalse();
        assertThat(entry.path("accountId").asString()).isEqualTo(riverbank.toString());
        assertThat(
                        (BigDecimal)
                                jdbc.queryForObject(
                                        "SELECT amount FROM transactions", BigDecimal.class))
                .isEqualByComparingTo("-1000.00");
    }

    @Test
    void a_holding_added_with_no_price_is_owned_before_and_moves_no_money() {
        Household household = seedHousehold();
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);

        UUID gold = create(household.owner(), gold());

        JsonNode entry = entries(household.owner(), gold).path("content").get(0);
        assertThat(entry.path("opening").asBoolean()).isTrue();
        assertThat(entry.path("amount").isNull()).isTrue();
        assertThat(entry.path("transactionId").isNull()).isTrue();
        assertThat(count("transactions")).isZero();
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("100.0000");
    }

    @Test
    void add_more_with_from_records_the_payment_and_undoing_it_puts_the_balance_back() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), gold());
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);

        ApiResponse added =
                household
                        .owner()
                        .post(
                                "/api/assets/" + gold + "/metal-entries",
                                bought("2", "250.00", riverbank));

        assertThat(added.status()).as(added.body()).isEqualTo(201);
        assertThat(added.stringField("holdingQuantity")).isEqualTo("12.000000");
        assertThat(added.stringField("amount")).isEqualTo("250.0000");
        assertThat(added.stringField("accountId")).isEqualTo(riverbank.toString());
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("-150.0000");

        ApiResponse undone =
                household
                        .owner()
                        .delete(
                                "/api/assets/"
                                        + gold
                                        + "/metal-entries/"
                                        + added.stringField("id"));

        assertThat(undone.status()).isEqualTo(204);
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("100.0000");
        assertThat(count("transactions")).isZero();
        assertThat(json(household.owner().get("/api/assets/" + gold)).path("quantity").asString())
                .isEqualTo("10.000000");
    }

    @Test
    void add_more_with_a_price_and_no_account_moves_no_money() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), gold());
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);

        ApiResponse added =
                household
                        .owner()
                        .post(
                                "/api/assets/" + gold + "/metal-entries",
                                bought("2", "250.00", null));

        assertThat(added.status()).isEqualTo(201);
        assertThat(added.stringField("amount")).isEqualTo("250.0000");
        assertThat(count("transactions")).isZero();
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("100.0000");
    }

    @ParameterizedTest
    @ValueSource(strings = {"RECONCILED", "EXTERNAL"})
    void undoing_a_purchase_the_bank_has_settled_is_refused_and_changes_nothing(String how) {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), gold());
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        ApiResponse added =
                household
                        .owner()
                        .post(
                                "/api/assets/" + gold + "/metal-entries",
                                bought("2", "250.00", riverbank));
        settle(UUID.fromString(added.stringField("transactionId")), how);

        ApiResponse refused =
                household
                        .owner()
                        .delete(
                                "/api/assets/"
                                        + gold
                                        + "/metal-entries/"
                                        + added.stringField("id"));

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("asset-purchase-settled");
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("-150.0000");
        assertThat(json(household.owner().get("/api/assets/" + gold)).path("quantity").asString())
                .isEqualTo("12.000000");
    }

    @Test
    void a_purchase_with_an_account_but_no_amount_or_a_zero_one_is_refused_and_writes_nothing() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), gold());
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);

        ApiResponse noAmount =
                household
                        .owner()
                        .post(
                                "/api/assets/" + gold + "/metal-entries",
                                "{\"kind\":\"BOUGHT\",\"date\":\"%s\",\"quantity\":\"1\",\"fromAccountId\":\"%s\"}"
                                        .formatted(today(), riverbank));
        ApiResponse zero =
                household
                        .owner()
                        .post(
                                "/api/assets/" + gold + "/metal-entries",
                                bought("1", "0", riverbank));
        ApiResponse sale =
                household
                        .owner()
                        .post(
                                "/api/assets/" + gold + "/metal-entries",
                                "{\"kind\":\"SOLD\",\"date\":\"%s\",\"quantity\":\"1\",\"amount\":\"5.00\"}"
                                        .formatted(today()));

        assertThat(noAmount.status()).isEqualTo(400);
        assertThat(zero.status()).isEqualTo(400);
        assertThat(zero.body()).contains("not-positive");
        assertThat(sale.status()).as("a sale says what you got through Sell").isEqualTo(400);
        assertThat(count("transactions")).isZero();
        assertThat(entries(household.owner(), gold).path("content")).hasSize(1);
    }

    @Test
    void an_older_clients_entry_shape_still_works_and_reads_back_with_the_new_fields_empty() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), gold());

        ApiResponse added =
                household
                        .owner()
                        .post(
                                "/api/assets/" + gold + "/metal-entries",
                                "{\"kind\":\"BOUGHT\",\"date\":\"%s\",\"quantity\":\"1\"}"
                                        .formatted(today()));

        assertThat(added.status()).as(added.body()).isEqualTo(201);
        assertThat(added.stringField("holdingQuantity")).isEqualTo("11.000000");
        JsonNode entry = entries(household.owner(), gold).path("content").get(0);
        assertThat(entry.path("amount").isNull()).isTrue();
        assertThat(entry.path("transactionId").isNull()).isTrue();
        assertThat(entry.path("opening").asBoolean()).isFalse();
        // An older phone's quantity edit keeps working, and records its difference as before.
        long version = household.owner().get("/api/assets/" + gold).numberField("version");
        ApiResponse edited =
                household
                        .owner()
                        .patch(
                                "/api/assets/" + gold,
                                "{\"quantity\":\"9\",\"version\":" + version + "}");
        assertThat(edited.status()).as(edited.body()).isEqualTo(200);
        assertThat(edited.stringField("quantity")).isEqualTo("9.000000");
        assertThat(count("transactions")).isZero();
    }

    // ------------------------------------------------------------------------ non-metal assets

    @Test
    void a_home_is_sold_whole_into_an_account_and_leaves_the_active_list_with_its_history() {
        Household household = seedHousehold();
        UUID home = create(household.owner(), home());
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        assertThat(
                        household
                                .owner()
                                .post(
                                        "/api/assets/" + home + "/value-entries",
                                        "{\"value\":\"395000.00\",\"date\":\"%s\"}"
                                                .formatted(today().minusDays(200)))
                                .status())
                .isEqualTo(201);

        ApiResponse sold =
                household
                        .owner()
                        .post("/api/assets/" + home + "/sale", sale(null, "400000.00", riverbank));

        assertThat(sold.status()).as(sold.body()).isEqualTo(200);
        assertThat(json(sold).path("soldOut").asBoolean()).isTrue();
        assertThat(json(sold).path("entryId").isNull()).isTrue();
        assertThat(accountBalance(household.owner(), riverbank))
                .isEqualByComparingTo("400100.0000");
        JsonNode asset = json(household.owner().get("/api/assets/" + home));
        assertThat(asset.path("sold").asBoolean()).isTrue();
        assertThat(asset.path("soldOn").asString()).isEqualTo(today().toString());
        assertThat(asset.path("soldAmount").asString()).isEqualTo("400000.0000");
        assertThat(asset.path("soldAccountId").asString()).isEqualTo(riverbank.toString());
        assertThat(new BigDecimal(asset.path("value").asString())).isEqualByComparingTo("0");
        assertThat(names(household.owner(), "ACTIVE")).doesNotContain("Home");
        assertThat(names(household.owner(), "SOLD")).containsExactly("Home");
        // Its value history is kept, and reads nothing from the day it was sold.
        assertThat(
                        household
                                .owner()
                                .get("/api/assets/" + home + "/value-entries")
                                .numberField("totalElements"))
                .isEqualTo(2L);
        JsonNode line =
                json(household.owner().get("/api/assets/" + home + "/value-history?range=all"))
                        .path("points");
        assertThat(line.get(0).path("value").asString()).isEqualTo("395000.0000");
        assertThat(new BigDecimal(line.get(line.size() - 1).path("value").asString()))
                .isEqualByComparingTo("0");
        assertThat(new BigDecimal(household.owner().get("/api/net-worth").stringField("assets")))
                .isEqualByComparingTo("0");
    }

    @Test
    void a_home_cannot_be_sold_in_part_or_twice() {
        Household household = seedHousehold();
        UUID home = create(household.owner(), home());

        ApiResponse part =
                household.owner().post("/api/assets/" + home + "/sale", sale("1", "100.00", null));
        ApiResponse first =
                household.owner().post("/api/assets/" + home + "/sale", sale(null, "100.00", null));
        ApiResponse second =
                household.owner().post("/api/assets/" + home + "/sale", sale(null, "100.00", null));

        assertThat(part.status()).isEqualTo(400);
        assertThat(first.status()).isEqualTo(200);
        assertThat(json(first).path("transactionId").isNull()).isTrue();
        assertThat(second.status()).isEqualTo(409);
        assertThat(second.stringField("code")).isEqualTo("asset-already-sold");
    }

    @Test
    void undoing_the_sale_of_a_home_restores_it_and_the_balance() {
        Household household = seedHousehold();
        UUID home = create(household.owner(), home());
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        household.owner().post("/api/assets/" + home + "/sale", sale(null, "400000.00", riverbank));
        assertThat(accountBalance(household.owner(), riverbank))
                .isEqualByComparingTo("400100.0000");

        ApiResponse undone = household.owner().delete("/api/assets/" + home + "/sale");

        assertThat(undone.status()).as(undone.body()).isEqualTo(204);
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("100.0000");
        assertThat(count("transactions")).isZero();
        JsonNode asset = json(household.owner().get("/api/assets/" + home));
        assertThat(asset.path("sold").asBoolean()).isFalse();
        assertThat(asset.path("soldAmount").isNull()).isTrue();
        assertThat(new BigDecimal(asset.path("value").asString())).isEqualByComparingTo("410000");
        assertThat(names(household.owner(), "ACTIVE")).contains("Home");
        // Nothing is left to undo.
        ApiResponse again = household.owner().delete("/api/assets/" + home + "/sale");
        assertThat(again.status()).isEqualTo(409);
        assertThat(again.stringField("code")).isEqualTo("asset-not-sold");
    }

    @ParameterizedTest
    @ValueSource(strings = {"RECONCILED", "EXTERNAL"})
    void undoing_the_sale_of_a_home_the_bank_has_settled_is_refused_and_changes_nothing(
            String how) {
        Household household = seedHousehold();
        UUID home = create(household.owner(), home());
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        ApiResponse sold =
                household
                        .owner()
                        .post("/api/assets/" + home + "/sale", sale(null, "400000.00", riverbank));
        settle(UUID.fromString(sold.stringField("transactionId")), how);

        ApiResponse refused = household.owner().delete("/api/assets/" + home + "/sale");

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("asset-sale-settled");
        assertThat(accountBalance(household.owner(), riverbank))
                .isEqualByComparingTo("400100.0000");
        assertThat(json(household.owner().get("/api/assets/" + home)).path("sold").asBoolean())
                .isTrue();
    }

    @Test
    void a_metal_sale_is_not_undone_through_the_whole_sale_route() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), gold());
        household.owner().post("/api/assets/" + gold + "/sale", sale("1", "100.00", null));

        ApiResponse refused = household.owner().delete("/api/assets/" + gold + "/sale");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(entries(household.owner(), gold).path("content")).hasSize(2);
    }

    // ------------------------------------------------------------ pricing the opening entry

    @Test
    void the_opening_entry_can_be_priced_afterwards_and_then_sales_read_a_gain() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), gold());
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        JsonNode opening = entries(household.owner(), gold).path("content").get(0);
        String path = "/api/assets/" + gold + "/metal-entries/" + opening.path("id").asString();

        ApiResponse priced = household.owner().patch(path, "{\"amount\":\"1000.00\"}");

        assertThat(priced.status()).as(priced.body()).isEqualTo(200);
        assertThat(priced.stringField("amount")).isEqualTo("1000.0000");
        assertThat(json(priced).path("transactionId").isNull()).isTrue();
        assertThat(json(priced).path("opening").asBoolean()).isTrue();
        assertThat(count("transactions")).isZero();
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("100.0000");
        ApiResponse sold =
                household.owner().post("/api/assets/" + gold + "/sale", sale("4", "500.00", null));
        assertThat(json(sold).path("costBasis").asString()).isEqualTo("400.0000");
        assertThat(json(sold).path("gain").asString()).isEqualTo("100.0000");
        // It can be said again.
        assertThat(household.owner().patch(path, "{\"amount\":\"900.00\"}").status())
                .isEqualTo(200);
        // A viewer may not, on either transport.
        assertThat(
                        mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone")
                                .patch(path, "{\"amount\":\"1.00\"}")
                                .status())
                .isEqualTo(403);
        assertThat(household.viewer().patch(path, "{\"amount\":\"1.00\"}").status()).isEqualTo(403);
    }

    @Test
    void only_the_opening_entry_takes_a_price_this_way() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), gold());
        ApiResponse added =
                household
                        .owner()
                        .post(
                                "/api/assets/" + gold + "/metal-entries",
                                "{\"kind\":\"BOUGHT\",\"date\":\"%s\",\"quantity\":\"1\"}"
                                        .formatted(today()));
        String path = "/api/assets/" + gold + "/metal-entries/" + added.stringField("id");

        ApiResponse refused = household.owner().patch(path, "{\"amount\":\"5.00\"}");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(refused.body()).contains("not-opening");
        assertThat(
                        household
                                .owner()
                                .patch(
                                        "/api/assets/"
                                                + gold
                                                + "/metal-entries/"
                                                + UUID.randomUUID(),
                                        "{\"amount\":\"5.00\"}")
                                .status())
                .isEqualTo(404);
        String openingId =
                jdbc.queryForObject(
                        "SELECT id FROM metal_entries WHERE asset_id = ? AND opening",
                        String.class,
                        gold);
        String openingPath = "/api/assets/" + gold + "/metal-entries/" + openingId;
        for (String body :
                List.of(
                        "{}",
                        "{\"amount\":\"-1\"}",
                        "{\"amount\":5}",
                        "{\"amount\":\"5.00001\"}",
                        "{\"amount\":\"5.00\",\"fromAccountId\":\"%s\"}"
                                .formatted(UUID.randomUUID()),
                        "{\"amount\":\"5.00\",\"transactionId\":\"%s\"}"
                                .formatted(UUID.randomUUID()))) {
            assertThat(household.owner().patch(openingPath, body).status()).as(body).isEqualTo(400);
        }
        assertThat(count("metal_entries WHERE amount IS NOT NULL")).isZero();
    }

    @Test
    void another_households_opening_entry_is_not_found() {
        Household household = seedHousehold();
        UUID theirs = seedTheirs()[0];
        UUID theirEntry =
                jdbc.queryForObject(
                        "SELECT id FROM metal_entries WHERE asset_id = ?", UUID.class, theirs);

        assertThat(
                        household
                                .owner()
                                .patch(
                                        "/api/assets/" + theirs + "/metal-entries/" + theirEntry,
                                        "{\"amount\":\"5.00\"}")
                                .status())
                .isEqualTo(404);
    }

    @Test
    void a_purchase_with_an_account_cannot_be_dated_after_today_but_an_unpriced_one_still_may() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), gold());
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        String path = "/api/assets/" + gold + "/metal-entries";

        ApiResponse paid =
                household
                        .owner()
                        .post(
                                path,
                                "{\"kind\":\"BOUGHT\",\"date\":\"%s\",\"quantity\":\"1\",\"amount\":\"5.00\",\"fromAccountId\":\"%s\"}"
                                        .formatted(today().plusDays(2), riverbank));
        // Tomorrow on the server: the old unpriced rule allowed it, and still does.
        ApiResponse unpriced =
                household
                        .owner()
                        .post(
                                path,
                                "{\"kind\":\"BOUGHT\",\"date\":\"%s\",\"quantity\":\"1\"}"
                                        .formatted(today().plusDays(1)));

        assertThat(paid.status()).isEqualTo(400);
        assertThat(unpriced.status()).isEqualTo(201);
        assertThat(count("transactions")).isZero();
    }

    // -------------------------------------------------------------------- roles and households

    @Test
    void a_viewer_cannot_sell_undo_or_record_a_purchase_whatever_the_id() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), gold());
        UUID home = create(household.owner(), home());
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        ApiResponse sold =
                household
                        .owner()
                        .post("/api/assets/" + gold + "/sale", sale("1", "100.00", riverbank));
        UUID unknown = UUID.randomUUID();
        ApiClient phone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone");

        for (ApiClient viewer : List.of(household.viewer(), phone)) {
            for (UUID id : List.of(gold, home, unknown)) {
                assertThat(
                                viewer.post(
                                                "/api/assets/" + id + "/sale",
                                                sale("1", "1.00", riverbank))
                                        .status())
                        .as("sell %s", id)
                        .isEqualTo(403);
                assertThat(viewer.delete("/api/assets/" + id + "/sale").status())
                        .as("undo %s", id)
                        .isEqualTo(403);
                assertThat(
                                viewer.post(
                                                "/api/assets/" + id + "/metal-entries",
                                                bought("1", "5.00", riverbank))
                                        .status())
                        .as("buy %s", id)
                        .isEqualTo(403);
            }
            assertThat(
                            viewer.delete(
                                            "/api/assets/"
                                                    + gold
                                                    + "/metal-entries/"
                                                    + sold.stringField("entryId"))
                                    .status())
                    .isEqualTo(403);
            assertThat(viewer.post("/api/assets", goldPaid(riverbank)).status()).isEqualTo(403);
        }

        assertThat(count("transactions")).isEqualTo(1);
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("200.0000");
        // A viewer reads the history, with what it recorded.
        assertThat(household.viewer().get("/api/assets/" + gold + "/metal-entries").status())
                .isEqualTo(200);
        assertThat(household.viewer().get("/api/assets?status=SOLD").status()).isEqualTo(200);
    }

    @Test
    void a_phone_sells_and_undoes_with_the_same_authorization_as_the_browser() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), gold());
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");

        ApiResponse sold =
                phone.post("/api/assets/" + gold + "/sale", sale("2", "300.00", riverbank));

        assertThat(sold.status()).as(sold.body()).isEqualTo(200);
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("400.0000");
        assertThat(
                        phone.delete(
                                        "/api/assets/"
                                                + gold
                                                + "/metal-entries/"
                                                + sold.stringField("entryId"))
                                .status())
                .isEqualTo(204);
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("100.0000");
    }

    @Test
    void another_households_asset_or_account_is_not_found_and_nothing_is_written() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), gold());
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        UUID[] theirs = seedTheirs();
        UUID theirGold = theirs[0];
        UUID theirAccount = theirs[1];

        for (String sale : List.of(sale("1", "5.00", riverbank), sale("1", "5.00", null))) {
            assertThat(household.owner().post("/api/assets/" + theirGold + "/sale", sale).status())
                    .isEqualTo(404);
        }
        assertThat(household.owner().delete("/api/assets/" + theirGold + "/sale").status())
                .isEqualTo(404);
        assertThat(
                        household
                                .owner()
                                .post(
                                        "/api/assets/" + theirGold + "/metal-entries",
                                        bought("1", "5.00", riverbank))
                                .status())
                .isEqualTo(404);
        // Our asset, their account: the account is looked up through our household.
        ApiResponse sale =
                household
                        .owner()
                        .post("/api/assets/" + gold + "/sale", sale("1", "5.00", theirAccount));
        ApiResponse purchase =
                household
                        .owner()
                        .post(
                                "/api/assets/" + gold + "/metal-entries",
                                bought("1", "5.00", theirAccount));
        ApiResponse created = household.owner().post("/api/assets", goldPaid(theirAccount));

        assertThat(sale.status()).isEqualTo(404);
        assertThat(purchase.status()).isEqualTo(404);
        assertThat(created.status()).isEqualTo(404);
        assertThat(count("transactions")).isZero();
        assertThat(count("assets WHERE name = 'Coins'")).as("only the first, ours").isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT quantity FROM assets WHERE id = ?",
                                BigDecimal.class,
                                theirGold))
                .isEqualByComparingTo("3");
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("100.0000");
    }

    // ----------------------------------------------------------------------------- refusals

    @Test
    void a_sale_that_is_not_valid_is_refused_with_nothing_written() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), gold());
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);
        String tomorrowEverywhere = LocalDate.now(ZoneOffset.UTC).plusDays(2).toString();

        Map<String, String> bad =
                Map.ofEntries(
                        Map.entry(
                                "a date in the future",
                                "{\"date\":\"%s\",\"amount\":\"5.00\"}"
                                        .formatted(tomorrowEverywhere)),
                        Map.entry("no date", "{\"amount\":\"5.00\"}"),
                        Map.entry("no amount", "{\"date\":\"%s\"}".formatted(today())),
                        Map.entry(
                                "a negative amount",
                                "{\"date\":\"%s\",\"amount\":\"-5.00\"}".formatted(today())),
                        Map.entry(
                                "a number for an amount",
                                "{\"date\":\"%s\",\"amount\":5.00}".formatted(today())),
                        Map.entry(
                                "too many decimals",
                                "{\"date\":\"%s\",\"amount\":\"5.00001\"}".formatted(today())),
                        Map.entry(
                                "more than is held",
                                "{\"date\":\"%s\",\"quantity\":\"10.000001\",\"amount\":\"5\"}"
                                        .formatted(today())),
                        Map.entry(
                                "a quantity of nothing",
                                "{\"date\":\"%s\",\"quantity\":\"0\",\"amount\":\"5\"}"
                                        .formatted(today())),
                        Map.entry(
                                "an account with nothing received",
                                "{\"date\":\"%s\",\"amount\":\"0\",\"intoAccountId\":\"%s\"}"
                                        .formatted(today(), riverbank)),
                        Map.entry(
                                "a field it does not know",
                                "{\"date\":\"%s\",\"amount\":\"5\",\"householdId\":\"%s\"}"
                                        .formatted(today(), UUID.randomUUID())));
        for (Map.Entry<String, String> attempt : bad.entrySet()) {
            ApiResponse refused =
                    household.owner().post("/api/assets/" + gold + "/sale", attempt.getValue());
            assertThat(refused.status()).as(attempt.getKey()).isEqualTo(400);
        }

        assertThat(count("transactions")).isZero();
        assertThat(entries(household.owner(), gold).path("content")).hasSize(1);
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("100.0000");
    }

    @Test
    void an_account_in_another_currency_or_archived_is_refused() {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), gold());
        UUID dollars = createAccount(household.owner(), "Dollars", null);
        UUID archived = createAccount(household.owner(), "Old", null);
        jdbc.update("UPDATE accounts SET currency = 'USD' WHERE id = ?", dollars);
        assertThat(household.owner().post("/api/accounts/" + archived + "/archive", null).status())
                .isEqualTo(200);

        ApiResponse mismatch =
                household.owner().post("/api/assets/" + gold + "/sale", sale("1", "5.00", dollars));
        ApiResponse closed =
                household
                        .owner()
                        .post("/api/assets/" + gold + "/sale", sale("1", "5.00", archived));

        assertThat(mismatch.status()).isEqualTo(400);
        assertThat(mismatch.body()).contains("currency-mismatch");
        assertThat(closed.status()).isEqualTo(409);
        assertThat(closed.stringField("code")).isEqualTo("account-archived");
        assertThat(count("transactions")).isZero();
        assertThat(entries(household.owner(), gold).path("content")).hasSize(1);
        assertThat(json(household.owner().get("/api/assets/" + gold)).path("quantity").asString())
                .isEqualTo("10.000000");
    }

    // ------------------------------------------------------------------------------- races

    @Test
    void two_sales_that_would_oversell_let_one_win_and_the_quantity_never_goes_below_zero()
            throws Exception {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), gold());
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Future<ApiResponse>> results = new ArrayList<>();
        for (ApiClient client : List.of(household.owner(), household.member())) {
            results.add(
                    pool.submit(
                            () -> {
                                start.await();
                                return client.post(
                                        "/api/assets/" + gold + "/sale",
                                        sale("7", "500.00", riverbank));
                            }));
        }
        start.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (Future<ApiResponse> result : results) {
            statuses.add(result.get(60, TimeUnit.SECONDS).status());
        }
        pool.shutdown();

        assertThat(statuses).containsExactlyInAnyOrder(200, 400);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT quantity FROM assets WHERE id = ?", BigDecimal.class, gold))
                .isEqualByComparingTo("3");
        assertThat(count("transactions")).isEqualTo(1);
        assertThat(accountBalance(household.owner(), riverbank)).isEqualByComparingTo("600.0000");
    }

    @Test
    void two_whole_sales_of_a_home_record_one_sale_and_one_transaction() throws Exception {
        Household household = seedHousehold();
        UUID home = create(household.owner(), home());
        UUID riverbank = createAccount(household.owner(), "Riverbank", null);

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Future<ApiResponse>> results = new ArrayList<>();
        for (ApiClient client : List.of(household.owner(), household.member())) {
            results.add(
                    pool.submit(
                            () -> {
                                start.await();
                                return client.post(
                                        "/api/assets/" + home + "/sale",
                                        sale(null, "400000.00", riverbank));
                            }));
        }
        start.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (Future<ApiResponse> result : results) {
            statuses.add(result.get(60, TimeUnit.SECONDS).status());
        }
        pool.shutdown();

        assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        assertThat(count("transactions")).isEqualTo(1);
        assertThat(accountBalance(household.owner(), riverbank))
                .isEqualByComparingTo("400100.0000");
    }

    // ---------------------------------------------------------------------------------- helpers

    private static String sale(String quantity, String amount, UUID into) {
        return "{\"date\":\"%s\"%s,\"amount\":\"%s\"%s}"
                .formatted(
                        today(),
                        quantity == null ? "" : ",\"quantity\":\"" + quantity + "\"",
                        amount,
                        into == null ? "" : ",\"intoAccountId\":\"" + into + "\"");
    }

    private static String bought(String quantity, String amount, UUID from) {
        return "{\"kind\":\"BOUGHT\",\"date\":\"%s\",\"quantity\":\"%s\",\"amount\":\"%s\"%s}"
                .formatted(
                        today(),
                        quantity,
                        amount,
                        from == null ? "" : ",\"fromAccountId\":\"" + from + "\"");
    }

    private void settle(UUID transaction, String how) {
        jdbc.update(
                "RECONCILED".equals(how)
                        ? "UPDATE transactions SET status = 'RECONCILED' WHERE id = ?"
                        : "UPDATE transactions SET external_id = 'bank-line-1' WHERE id = ?",
                transaction);
    }

    private long count(String tableAndWhere) {
        return jdbc.queryForObject("SELECT count(*) FROM " + tableAndWhere, Long.class);
    }

    private UUID create(ApiClient client, String body) {
        ApiResponse response = client.post("/api/assets", body);
        if (response.status() != 201) {
            throw new AssertionError("could not create an asset: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }

    private JsonNode entries(ApiClient client, UUID asset) {
        return json(client.get("/api/assets/" + asset + "/metal-entries?size=200"));
    }

    private List<String> names(ApiClient client, String status) {
        ApiResponse response =
                client.get("/api/assets?size=200" + (status == null ? "" : "&status=" + status));
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        List<String> names = new ArrayList<>();
        for (JsonNode asset : json(response).path("content")) {
            names.add(asset.path("name").asString());
        }
        return names;
    }

    private static JsonNode json(ApiResponse response) {
        return JSON.readTree(response.body());
    }

    /** Another household's 3 oz of gold and an account, by plain SQL: the API is under test. */
    private UUID[] seedTheirs() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID asset = UUID.randomUUID();
        UUID account = UUID.randomUUID();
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
                                            + " VALUES (?, ?, 'GBP')",
                                    household,
                                    THEIR_HOUSEHOLD);
                            jdbc.update(
                                    "INSERT INTO household_members (id, household_id, user_id,"
                                            + " role) VALUES (?, ?, ?, 'OWNER')",
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                            jdbc.update(
                                    "INSERT INTO assets (id, household_id, name, kind, currency,"
                                            + " valuation, metal, quantity, unit, purity)"
                                            + " VALUES (?, ?, 'Her gold', 'PRECIOUS_METAL', 'GBP',"
                                            + " 'MANUAL', 'GOLD', 3, 'TROY_OUNCE', 0.9999)",
                                    asset,
                                    household);
                            jdbc.update(
                                    "INSERT INTO metal_entries (id, household_id, asset_id, kind,"
                                            + " entry_date, quantity)"
                                            + " VALUES (?, ?, ?, 'BOUGHT', CURRENT_DATE, 3)",
                                    UUID.randomUUID(),
                                    household,
                                    asset);
                            jdbc.update(
                                    "INSERT INTO accounts (id, household_id, name, type, currency,"
                                            + " opening_balance) VALUES (?, ?, 'Hers', 'CHECKING',"
                                            + " 'GBP', 50)",
                                    account,
                                    household);
                        });
        return new UUID[] {asset, account};
    }
}
