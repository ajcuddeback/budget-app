package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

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
 * Two writers on one asset's value entries at once (#102): every path that writes an entry takes
 * the asset's row lock, so the keep-one rule is checked against what nobody else is changing.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class AssetValueEntryRaceIT extends ApiTestBase {

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    private static final String HOME =
            """
            {"name":"Home","kind":"PROPERTY","valuation":"MANUAL","value":"410000.00",
             "valueAsOf":"%s"}
            """
                    .formatted(TODAY.minusDays(100));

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

    @Test
    void two_deletes_of_the_last_two_entries_at_once_leave_exactly_one() throws Exception {
        Household household = seedHousehold();
        for (int round = 0; round < 5; round++) {
            ApiResponse created = household.owner().post("/api/assets", HOME);
            assertThat(created.status()).isEqualTo(201);
            UUID home = UUID.fromString(created.stringField("id"));
            assertThat(
                            household
                                    .owner()
                                    .post(
                                            "/api/assets/" + home + "/value-entries",
                                            "{\"value\":\"400000\",\"date\":\""
                                                    + TODAY.minusDays(200)
                                                    + "\"}")
                                    .status())
                    .isEqualTo(201);
            List<UUID> ids =
                    jdbc.queryForList(
                            "SELECT id FROM asset_values WHERE asset_id = ?", UUID.class, home);
            assertThat(ids).hasSize(2);

            List<ApiResponse> answers =
                    together(
                            () ->
                                    household
                                            .owner()
                                            .delete(
                                                    "/api/assets/"
                                                            + home
                                                            + "/value-entries/"
                                                            + ids.get(0)),
                            () ->
                                    household
                                            .member()
                                            .delete(
                                                    "/api/assets/"
                                                            + home
                                                            + "/value-entries/"
                                                            + ids.get(1)));

            assertThat(answers.stream().map(ApiResponse::status).sorted().toList())
                    .as("round %d", round)
                    .containsExactly(204, 409);
            ApiResponse refused =
                    answers.stream()
                            .filter(answer -> answer.status() == 409)
                            .findFirst()
                            .orElseThrow();
            assertThat(refused.stringField("code")).isEqualTo("asset-value-last");
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM asset_values WHERE asset_id = ?",
                                    Long.class,
                                    home))
                    .isEqualTo(1);
        }
    }

    @Test
    void an_edit_racing_a_delete_of_the_other_entry_never_leaves_the_asset_without_a_value()
            throws Exception {
        Household household = seedHousehold();
        for (int round = 0; round < 5; round++) {
            UUID home =
                    UUID.fromString(household.owner().post("/api/assets", HOME).stringField("id"));
            UUID first =
                    jdbc.queryForObject(
                            "SELECT id FROM asset_values WHERE asset_id = ?", UUID.class, home);
            long version = household.owner().get("/api/assets/" + home).numberField("version");

            together(
                    () ->
                            household
                                    .owner()
                                    .patch(
                                            "/api/assets/" + home,
                                            "{\"value\":\"450000\",\"valueAsOf\":\""
                                                    + TODAY
                                                    + "\",\"version\":"
                                                    + version
                                                    + "}"),
                    () ->
                            household
                                    .member()
                                    .delete("/api/assets/" + home + "/value-entries/" + first));

            assertThat(
                            jdbc.queryForObject(
                                    "SELECT count(*) FROM asset_values WHERE asset_id = ?",
                                    Long.class,
                                    home))
                    .as("round %d", round)
                    .isGreaterThanOrEqualTo(1);
        }
    }
}
