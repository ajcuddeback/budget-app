package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * Undoing a sale races a user deleting the very transaction the sale recorded (#103). The undo
 * takes the asset, then the account, then the transaction; the delete reaches the asset through the
 * {@code ON DELETE SET NULL} foreign key, the other way round. PostgreSQL may break a deadlock
 * ({@code 40P01}) and the API must answer {@code 409 record-busy}, never a {@code 500}, and must
 * never leave an orphan: the transaction is gone, the balance is back, and the entry either went
 * with the undo or stands with no link.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class AssetSaleLedgerRaceIT extends ApiTestBase {

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);
    private static final int ROUNDS = 8;

    private static final String GOLD =
            """
            {"name":"Coins","kind":"PRECIOUS_METAL","valuation":"MANUAL","metal":"GOLD",
             "quantity":"10","unit":"TROY_OUNCE","purity":"0.9999","value":"1000",
             "valueAsOf":"%s","currency":"GBP"}
            """
                    .formatted(TODAY);

    private static final String HOME =
            """
            {"name":"Home","kind":"PROPERTY","valuation":"MANUAL","value":"410000.00",
             "valueAsOf":"%s","currency":"GBP"}
            """
                    .formatted(TODAY.minusDays(30));

    @Test
    void undoing_a_metal_sale_races_deleting_its_transaction_with_no_error_and_no_orphan()
            throws Exception {
        Household household = seedHousehold();
        UUID gold = create(household.owner(), GOLD);
        UUID sofi = createAccount(household.owner(), "SoFi", null);

        for (int round = 0; round < ROUNDS; round++) {
            ApiResponse sold =
                    household
                            .owner()
                            .post(
                                    "/api/assets/" + gold + "/sale",
                                    "{\"date\":\"%s\",\"quantity\":\"4\",\"amount\":\"500.00\",\"intoAccountId\":\"%s\"}"
                                            .formatted(TODAY, sofi));
            assertThat(sold.status()).as(sold.body()).isEqualTo(200);
            String entry = sold.stringField("entryId");
            String transaction = sold.stringField("transactionId");

            List<Integer> statuses =
                    race(
                            () ->
                                    household
                                            .owner()
                                            .delete(
                                                    "/api/assets/"
                                                            + gold
                                                            + "/metal-entries/"
                                                            + entry),
                            () -> household.member().delete("/api/transactions/" + transaction));

            assertThat(statuses)
                    .as("round %d", round)
                    .allSatisfy(s -> assertThat(s).isLessThan(500));
            assertThat(statuses).allMatch(s -> s == 204 || s == 404 || s == 409);
            assertThat(count("transactions")).as("no orphan transaction").isZero();
            assertThat(balanceOf(household.owner(), sofi)).isEqualTo("100.0000");
            long entries = count("metal_entries WHERE id = '" + entry + "'");
            BigDecimal quantity =
                    jdbc.queryForObject(
                            "SELECT quantity FROM assets WHERE id = ?", BigDecimal.class, gold);
            if (entries == 0) {
                assertThat(quantity).as("the undo restored the holding").isEqualByComparingTo("10");
            } else {
                assertThat(quantity).as("the sale stands, unlinked").isEqualByComparingTo("6");
                assertThat(
                                jdbc.queryForObject(
                                        "SELECT transaction_id FROM metal_entries WHERE id = ?::uuid",
                                        UUID.class,
                                        entry))
                        .isNull();
                // Put the holding back for the next round.
                assertThat(
                                household
                                        .owner()
                                        .delete("/api/assets/" + gold + "/metal-entries/" + entry)
                                        .status())
                        .isEqualTo(204);
            }
        }
    }

    @Test
    void undoing_a_whole_sale_races_deleting_its_transaction_with_no_error_and_no_orphan()
            throws Exception {
        Household household = seedHousehold();
        UUID home = create(household.owner(), HOME);
        UUID sofi = createAccount(household.owner(), "SoFi", null);

        for (int round = 0; round < ROUNDS; round++) {
            ApiResponse sold =
                    household
                            .owner()
                            .post(
                                    "/api/assets/" + home + "/sale",
                                    "{\"date\":\"%s\",\"amount\":\"400000.00\",\"intoAccountId\":\"%s\"}"
                                            .formatted(TODAY, sofi));
            assertThat(sold.status()).as(sold.body()).isEqualTo(200);
            String transaction = sold.stringField("transactionId");

            List<Integer> statuses =
                    race(
                            () -> household.owner().delete("/api/assets/" + home + "/sale"),
                            () -> household.member().delete("/api/transactions/" + transaction));

            assertThat(statuses)
                    .as("round %d", round)
                    .allMatch(s -> s == 204 || s == 404 || s == 409);
            assertThat(count("transactions")).as("no orphan transaction").isZero();
            assertThat(balanceOf(household.owner(), sofi)).isEqualTo("100.0000");
            Boolean stillSold =
                    jdbc.queryForObject(
                            "SELECT sold_on IS NOT NULL FROM assets WHERE id = ?",
                            Boolean.class,
                            home);
            if (Boolean.TRUE.equals(stillSold)) {
                // The delete won: the sale stands, unlinked, and can still be undone.
                assertThat(
                                jdbc.queryForObject(
                                        "SELECT sold_transaction_id FROM assets WHERE id = ?",
                                        UUID.class,
                                        home))
                        .isNull();
                assertThat(household.owner().delete("/api/assets/" + home + "/sale").status())
                        .isEqualTo(204);
            }
        }
    }

    private interface Call {
        ApiResponse run();
    }

    private static List<Integer> race(Call first, Call second) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Future<ApiResponse>> results = new ArrayList<>();
        for (Call call : List.of(first, second)) {
            results.add(
                    pool.submit(
                            () -> {
                                start.await();
                                return call.run();
                            }));
        }
        start.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (Future<ApiResponse> result : results) {
            ApiResponse response = result.get(60, TimeUnit.SECONDS);
            if (response.status() == 409) {
                assertThat(response.stringField("code")).isIn("record-busy", "stale-version");
            }
            statuses.add(response.status());
        }
        pool.shutdown();
        return statuses;
    }

    private long count(String tableAndWhere) {
        return jdbc.queryForObject("SELECT count(*) FROM " + tableAndWhere, Long.class);
    }

    private static String balanceOf(ApiClient client, UUID account) {
        return client.get("/api/accounts/" + account).stringField("balance");
    }

    private UUID create(ApiClient client, String body) {
        ApiResponse response = client.post("/api/assets", body);
        if (response.status() != 201) {
            throw new AssertionError("could not create an asset: " + response.body());
        }
        return UUID.fromString(response.stringField("id"));
    }
}
