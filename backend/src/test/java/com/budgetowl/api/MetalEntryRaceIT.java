package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;

/**
 * Two writers on one metal holding at once (#80): every path that writes entries takes the
 * holding's row lock, so the never-below-zero rule is checked against a quantity nobody else is
 * changing, and {@code assets.quantity} always agrees with the entries.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class MetalEntryRaceIT extends ApiTestBase {

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    private static final String GOLD =
            """
            {"name":"Coins","kind":"PRECIOUS_METAL","valuation":"MANUAL","metal":"GOLD",
             "quantity":"10","unit":"TROY_OUNCE","purity":"0.9999","value":"1000",
             "valueAsOf":"%s","currency":"USD"}
            """
                    .formatted(TODAY);

    private static String entry(String kind, String quantity) {
        return "{\"kind\":\"%s\",\"date\":\"%s\",\"quantity\":\"%s\"}"
                .formatted(kind, TODAY, quantity);
    }

    private UUID create(ApiClient client) {
        ApiResponse response = client.post("/api/assets", GOLD);
        assertThat(response.status()).isEqualTo(201);
        return UUID.fromString(response.stringField("id"));
    }

    /** Runs both at once, released together, and returns their answers in order. */
    private static List<ApiResponse> together(
            Callable<ApiResponse> first, Callable<ApiResponse> second) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<ApiResponse>> running = new ArrayList<>();
            for (Callable<ApiResponse> call : List.of(first, second)) {
                running.add(
                        pool.submit(
                                () -> {
                                    ready.countDown();
                                    go.await();
                                    return call.call();
                                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            List<ApiResponse> answers = new ArrayList<>();
            for (Future<ApiResponse> future : running) {
                answers.add(future.get(30, TimeUnit.SECONDS));
            }
            return answers;
        } finally {
            pool.shutdownNow();
        }
    }

    private BigDecimal sumOfEntries(UUID asset) {
        return jdbc.queryForObject(
                "SELECT COALESCE(SUM(CASE kind WHEN 'BOUGHT' THEN quantity ELSE -quantity END), 0)"
                        + " FROM metal_entries WHERE asset_id = ?",
                BigDecimal.class,
                asset);
    }

    private BigDecimal quantity(UUID asset) {
        return jdbc.queryForObject(
                "SELECT quantity FROM assets WHERE id = ?", BigDecimal.class, asset);
    }

    @Test
    void two_sales_that_each_pass_alone_but_not_together_let_exactly_one_through()
            throws Exception {
        Household household = seedHousehold();
        for (int round = 0; round < 5; round++) {
            UUID gold = create(household.owner());
            String path = "/api/assets/" + gold + "/metal-entries";

            List<ApiResponse> answers =
                    together(
                            () -> household.owner().post(path, entry("SOLD", "6")),
                            () -> household.member().post(path, entry("SOLD", "6")));

            List<Integer> statuses = answers.stream().map(ApiResponse::status).sorted().toList();
            assertThat(statuses).as("round %d", round).containsExactly(201, 400);
            ApiResponse refused =
                    answers.stream()
                            .filter(answer -> answer.status() == 400)
                            .findFirst()
                            .orElseThrow();
            assertThat(refused.stringField("code")).isEqualTo("metal-quantity-negative");
            assertThat(quantity(gold)).isEqualByComparingTo("4");
            assertThat(sumOfEntries(gold)).isEqualByComparingTo("4");
        }
    }

    @Test
    void an_edit_racing_an_entry_leaves_the_entries_and_the_quantity_in_agreement()
            throws Exception {
        Household household = seedHousehold();
        for (int round = 0; round < 5; round++) {
            UUID gold = create(household.owner());
            long version = household.owner().get("/api/assets/" + gold).numberField("version");

            List<ApiResponse> answers =
                    together(
                            () ->
                                    household
                                            .owner()
                                            .patch(
                                                    "/api/assets/" + gold,
                                                    "{\"quantity\":\"12\",\"version\":"
                                                            + version
                                                            + "}"),
                            () ->
                                    household
                                            .member()
                                            .post(
                                                    "/api/assets/" + gold + "/metal-entries",
                                                    entry("BOUGHT", "5")));

            // The edit answers 200, or 409 if the entry got in first and moved the version.
            assertThat(answers.get(0).status()).as("round %d", round).isIn(200, 409);
            assertThat(answers.get(1).status()).isEqualTo(201);
            assertThat(quantity(gold)).isEqualByComparingTo(sumOfEntries(gold));
            assertThat(quantity(gold))
                    .isIn(new BigDecimal("15.000000"), new BigDecimal("17.000000"));
        }
    }
}
