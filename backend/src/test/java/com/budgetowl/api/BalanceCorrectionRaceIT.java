package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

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
 * Two corrections to the same figure at once record one row: the write locks the account row, so
 * the second reads the balance the first left and finds it already matching (#133).
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BalanceCorrectionRaceIT extends ApiTestBase {

    private static final int ROUNDS = 6;

    @Test
    void two_corrections_to_the_same_figure_record_one_row_and_one_422() throws Exception {
        Household household = seedHousehold();
        UUID account = createAccount(household.owner(), "Current", null);
        String path = "/api/accounts/" + account + "/balance-corrections";

        for (int round = 0; round < ROUNDS; round++) {
            String stated = "%d.00".formatted(200 + round * 10);
            String body = "{\"statedBalance\":\"" + stated + "\"}";
            CountDownLatch start = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            List<Future<ApiResponse>> results = new ArrayList<>();
            for (ApiClient who : List.of(household.owner(), household.member())) {
                results.add(
                        pool.submit(
                                () -> {
                                    start.await();
                                    return who.post(path, body);
                                }));
            }
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<ApiResponse> result : results) {
                ApiResponse response = result.get(60, TimeUnit.SECONDS);
                if (response.status() == 422) {
                    assertThat(response.stringField("code")).isEqualTo("balance-already-matches");
                }
                statuses.add(response.status());
            }
            pool.shutdown();

            assertThat(statuses).as("round %d", round).containsExactlyInAnyOrder(201, 422);
            assertThat(household.owner().get("/api/accounts/" + account).stringField("balance"))
                    .isEqualTo(stated.replace(".00", ".0000"));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM transactions", Long.class))
                    .as("round %d: one row, not two", round)
                    .isEqualTo(round + 1L);
        }
    }
}
