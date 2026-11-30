package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.envelope.service.EnvelopeService;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.YearMonth;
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
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Envelopes that repeat every month (ADR-0051), over real HTTP against real PostgreSQL, relative to
 * the server's own month.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class EnvelopeRepeatIT extends ApiTestBase {

    private static final ObjectMapper JSON = JsonMapper.builder().build();
    private static final int MAXIMUM = EnvelopeService.MAXIMUM_REPEATING_PER_HOUSEHOLD;
    private static final int LEAD = EnvelopeService.FILL_LEAD_MONTHS;

    @Autowired private EnvelopeService envelopes;

    private final YearMonth now = YearMonth.now(ZoneOffset.UTC);

    @Test
    void a_repeating_envelope_appears_in_every_later_month_with_its_own_remaining() {
        Household household = seedHousehold();
        UUID groceries = id(create(household.owner(), "Groceries", now, "2000.00", true));
        logEntry(household.owner(), groceries, "150.00");

        JsonNode next = list(household.owner(), now.plusMonths(3));

        JsonNode copy = only(next, "Groceries");
        assertThat(copy.get("amount").asString()).isEqualTo("2000.0000");
        assertThat(copy.get("remaining").asString()).isEqualTo("2000.0000");
        assertThat(copy.get("repeats").asBoolean()).isTrue();
        assertThat(copy.get("repeatsUntil").isNull()).isTrue();
        assertThat(copiesOf(groceries))
                .as("every month up to the one looked at, each once")
                .isEqualTo(4);
        assertThat(only(list(household.owner(), now), "Groceries").get("remaining").asString())
                .isEqualTo("1850.0000");
    }

    @Test
    void an_older_client_that_sends_no_repeats_makes_a_single_month_envelope() {
        Household household = seedHousehold();
        ApiResponse created =
                household
                        .owner()
                        .post(
                                "/api/envelopes",
                                """
                                {"name":"Groceries","period":"%s","amount":"2000.00"}
                                """
                                        .formatted(now));

        assertThat(created.body()).contains("\"repeats\":false");
        assertThat(list(household.owner(), now.plusMonths(1)).get("content")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM envelope_series", Long.class))
                .isZero();
    }

    @Test
    void a_months_figure_counts_its_repeats_before_anyone_has_looked_at_it() {
        Household household = seedHousehold();
        create(household.owner(), "Groceries", now, "2000.00", true);
        create(household.owner(), "Fuel", now, "180.00", true);
        UUID owner = userIdOf(OWNER_EMAIL);
        YearMonth ahead = now.plusMonths(5);

        // Read the way the check-in reads it: inside a read-only transaction, which cannot write.
        BigDecimal projected = envelopes.allocatedFor(owner, ahead).amount();
        long rowsBefore = jdbc.queryForObject("SELECT count(*) FROM envelopes", Long.class);
        ApiResponse summary = household.viewer().get("/api/periods/" + ahead + "/summary");

        assertThat(projected).isEqualByComparingTo("2180.00");
        assertThat(new BigDecimal(summary.stringField("envelopesAllocated")))
                .as("the figure read without writing is the figure after the copies are written")
                .isEqualByComparingTo(projected);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM envelopes", Long.class))
                .as("planning a month brings its repeats in, even on a viewer's read")
                .isEqualTo(rowsBefore + 10);
    }

    @Test
    void the_months_listed_include_this_one_once_a_repeat_reaches_it() {
        Household household = seedHousehold();
        create(household.owner(), "Groceries", now.minusMonths(1), "2000.00", true);

        ApiResponse periods = household.owner().get("/api/envelopes/periods");

        assertThat(periods.body()).isEqualTo("[\"%s\",\"%s\"]".formatted(now, now.minusMonths(1)));
    }

    @Test
    void racing_reads_never_make_two_copies_of_one_month() throws Exception {
        Household household = seedHousehold();
        UUID groceries = id(create(household.owner(), "Groceries", now, "2000.00", true));
        List<ApiClient> readers = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            readers.add(signIn(OWNER_EMAIL, OWNER_SECRET));
        }
        YearMonth ahead = now.plusMonths(6);

        ExecutorService pool = Executors.newFixedThreadPool(readers.size());
        try {
            List<Future<ApiResponse>> answers = new ArrayList<>();
            for (ApiClient reader : readers) {
                Callable<ApiResponse> read =
                        () -> reader.get("/api/envelopes?period=" + ahead + "&size=50");
                answers.add(pool.submit(read));
            }
            for (Future<ApiResponse> answer : answers) {
                assertThat(answer.get().status()).isEqualTo(200);
            }
        } finally {
            pool.shutdown();
        }

        assertThat(copiesOf(groceries)).isEqualTo(7);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM envelopes WHERE period = ?::date",
                                Long.class,
                                ahead.atDay(1).toString()))
                .isEqualTo(1);
    }

    @Test
    void this_month_and_later_moves_later_copies_and_leaves_earlier_ones() {
        Household household = seedHousehold();
        UUID first = id(create(household.owner(), "Groceries", now, "2000.00", true));
        list(household.owner(), now.plusMonths(2));
        JsonNode second = only(list(household.owner(), now.plusMonths(1)), "Groceries");

        ApiResponse changed =
                household
                        .owner()
                        .patch(
                                "/api/envelopes/" + second.get("id").asString(),
                                """
                                {"amount":"2500.00","applyTo":"THIS_AND_LATER","version":%d}
                                """
                                        .formatted(second.get("version").asLong()));

        assertThat(changed.status()).isEqualTo(200);
        assertThat(amountIn(household, now)).isEqualTo("2000.0000");
        assertThat(amountIn(household, now.plusMonths(1))).isEqualTo("2500.0000");
        assertThat(amountIn(household, now.plusMonths(2))).isEqualTo("2500.0000");
        assertThat(amountIn(household, now.plusMonths(4)))
                .as("a month nobody had looked at yet copies the new amount")
                .isEqualTo("2500.0000");
        assertThat(household.owner().get("/api/envelopes/" + first).stringField("amount"))
                .isEqualTo("2000.0000");
    }

    @Test
    void this_month_only_is_the_default_and_changes_one_copy() {
        Household household = seedHousehold();
        create(household.owner(), "Groceries", now, "2000.00", true);
        JsonNode next = only(list(household.owner(), now.plusMonths(1)), "Groceries");

        household
                .owner()
                .patch(
                        "/api/envelopes/" + next.get("id").asString(),
                        "{\"amount\":\"900.00\",\"version\":%d}"
                                .formatted(next.get("version").asLong()));

        assertThat(amountIn(household, now.plusMonths(1))).isEqualTo("900.0000");
        assertThat(amountIn(household, now.plusMonths(2))).isEqualTo("2000.0000");
    }

    @Test
    void stopping_deletes_later_empty_copies_keeps_spent_ones_and_never_touches_earlier_months() {
        Household household = seedHousehold();
        UUID first = id(create(household.owner(), "Groceries", now, "2000.00", true));
        list(household.owner(), now.plusMonths(3));
        UUID spent = UUID.fromString(idIn(household, now.plusMonths(2)));
        logEntry(household.owner(), spent, "40.00");

        ApiResponse stopped =
                household
                        .owner()
                        .post(
                                "/api/envelopes/" + first + "/stop-repeating",
                                "{\"from\":\"%s\"}".formatted(now.plusMonths(2)));

        assertThat(stopped.status()).isEqualTo(204);
        assertThat(amountIn(household, now)).isEqualTo("2000.0000");
        assertThat(only(list(household.owner(), now), "Groceries").get("repeatsUntil").asString())
                .isEqualTo(now.plusMonths(1).toString());
        assertThat(amountIn(household, now.plusMonths(1))).isEqualTo("2000.0000");
        JsonNode kept = only(list(household.owner(), now.plusMonths(2)), "Groceries");
        assertThat(kept.get("id").asString()).isEqualTo(spent.toString());
        assertThat(kept.get("repeats").asBoolean()).isFalse();
        assertThat(list(household.owner(), now.plusMonths(3)).get("content")).isEmpty();
        assertThat(list(household.owner(), now.plusMonths(8)).get("content")).isEmpty();
    }

    @Test
    void a_repeat_cannot_be_stopped_in_a_month_already_lived_through() {
        Household household = seedHousehold();
        UUID first = id(create(household.owner(), "Groceries", now, "2000.00", true));

        ApiResponse refused =
                household
                        .owner()
                        .post(
                                "/api/envelopes/" + first + "/stop-repeating",
                                "{\"from\":\"%s\"}".formatted(now.minusMonths(1)));

        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.stringField("code")).isEqualTo("envelope-period-past");
    }

    @Test
    void a_copy_deleted_on_purpose_stays_deleted() {
        Household household = seedHousehold();
        create(household.owner(), "Groceries", now, "2000.00", true);
        String next = idIn(household, now.plusMonths(1));

        assertThat(household.owner().delete("/api/envelopes/" + next).status()).isEqualTo(204);

        assertThat(list(household.owner(), now.plusMonths(1)).get("content")).isEmpty();
        assertThat(list(household.owner(), now.plusMonths(2)).get("content")).hasSize(1);
    }

    @Test
    void a_repeat_started_in_a_past_month_never_writes_into_the_months_since() {
        Household household = seedHousehold();
        create(household.owner(), "Groceries", now.minusMonths(3), "2000.00", true);

        assertThat(list(household.owner(), now.minusMonths(2)).get("content")).isEmpty();
        assertThat(list(household.owner(), now.minusMonths(1)).get("content")).isEmpty();
        assertThat(list(household.owner(), now).get("content")).hasSize(1);
    }

    @Test
    void a_month_that_already_has_an_envelope_of_that_name_gets_no_copy() {
        Household household = seedHousehold();
        create(household.owner(), "Groceries", now.plusMonths(1), "300.00", false);
        create(household.owner(), "Groceries", now, "2000.00", true);

        JsonNode next = list(household.owner(), now.plusMonths(1));

        assertThat(next.get("content")).hasSize(1);
        assertThat(only(next, "Groceries").get("amount").asString()).isEqualTo("300.0000");
        assertThat(next.get("totalAllocated").asString()).isEqualTo("300.0000");
    }

    @Test
    void last_months_single_envelope_is_offered_and_repeats_from_its_own_month() {
        Household household = seedHousehold();
        UUID fuel = id(create(household.owner(), "Fuel", now.minusMonths(1), "180.00", false));

        JsonNode offered = list(household.owner(), now);
        assertThat(offered.get("couldRepeat")).hasSize(1);
        assertThat(offered.get("couldRepeat").get(0).get("id").asString())
                .isEqualTo(fuel.toString());

        ApiResponse repeated = household.owner().post("/api/envelopes/" + fuel + "/repeat", null);

        assertThat(repeated.status()).isEqualTo(200);
        assertThat(repeated.body()).contains("\"repeats\":true");
        JsonNode thisMonth = list(household.owner(), now);
        assertThat(only(thisMonth, "Fuel").get("amount").asString()).isEqualTo("180.0000");
        assertThat(thisMonth.get("couldRepeat")).isEmpty();
        assertThat(household.owner().post("/api/envelopes/" + fuel + "/repeat", null).status())
                .isEqualTo(409);
    }

    @Test
    void an_empty_month_before_a_repeat_starts_says_when_it_does() {
        Household household = seedHousehold();
        create(household.owner(), "Groceries", now.plusMonths(2), "2000.00", true);

        ApiResponse summary =
                household.owner().get("/api/periods/" + now.plusMonths(1) + "/summary");

        assertThat(summary.status()).isEqualTo(200);
        assertThat(summary.stringField("envelopesAllocated")).isEqualTo("0.0000");
        assertThat(summary.body())
                .contains("\"repeatsFrom\":\"" + now.plusMonths(2) + "\"")
                .contains("\"name\":\"Groceries\"");
    }

    @Test
    void nothing_is_written_for_a_month_beyond_the_horizon() {
        Household household = seedHousehold();
        UUID groceries = id(create(household.owner(), "Groceries", now, "2000.00", true));

        JsonNode far =
                list(household.owner(), now.plusMonths(EnvelopeService.FILL_LEAD_MONTHS + 6));

        assertThat(far.get("content")).isEmpty();
        assertThat(copiesOf(groceries)).isEqualTo(1);
    }

    @Test
    void a_viewer_cannot_create_repeat_change_or_stop_a_repeat() {
        Household household = seedHousehold();
        UUID groceries = id(create(household.owner(), "Groceries", now, "2000.00", true));
        UUID fuel = id(create(household.owner(), "Fuel", now, "180.00", false));

        List<ApiResponse> refused =
                List.of(
                        create(household.viewer(), "Rent", now, "900.00", true),
                        household.viewer().post("/api/envelopes/" + fuel + "/repeat", null),
                        household
                                .viewer()
                                .post(
                                        "/api/envelopes/" + groceries + "/stop-repeating",
                                        "{\"from\":\"%s\"}".formatted(now.plusMonths(1))),
                        household
                                .viewer()
                                .patch(
                                        "/api/envelopes/" + groceries,
                                        "{\"amount\":\"1.00\",\"applyTo\":\"THIS_AND_LATER\","
                                                + "\"version\":0}"),
                        household
                                .viewer()
                                .post("/api/envelopes/" + UUID.randomUUID() + "/repeat", null));

        for (ApiResponse response : refused) {
            assertThat(response.status()).isEqualTo(403);
            assertThat(response.stringField("code")).isEqualTo("read-only-role");
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM envelope_series", Long.class))
                .isEqualTo(1);
    }

    @Test
    void at_most_a_hundred_envelopes_repeat_at_once() {
        Household household = seedHousehold();
        repeatsAlready(MAXIMUM, now.plusYears(5));

        ApiResponse refused = create(household.owner(), "One more", now, "10.00", true);

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.stringField("code")).isEqualTo("envelope-limit-reached");
        assertThat(list(household.owner(), now).get("content")).isEmpty();
    }

    @Test
    void a_repeat_stopped_from_a_later_month_counts_toward_the_cap_until_then() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        repeatsAlready(MAXIMUM - 1, now);
        UUID groceries = id(create(owner, "Groceries", now, "2000.00", true));
        assertThat(stop(owner, groceries, now.plusMonths(LEAD)).status()).isEqualTo(204);

        ApiResponse created = create(owner, "Fuel", now, "180.00", true);
        UUID rent = id(create(owner, "Rent", now, "900.00", false));
        ApiResponse repeated = owner.post("/api/envelopes/" + rent + "/repeat", null);

        for (ApiResponse refused : List.of(created, repeated)) {
            assertThat(refused.status()).as(refused.body()).isEqualTo(409);
            assertThat(refused.stringField("code")).isEqualTo("envelope-limit-reached");
        }
        assertThat(stop(owner, groceries, now).status()).isEqualTo(204);
        assertThat(create(owner, "Fuel", now, "180.00", true).status())
                .as("a repeat that copies into no month from this one on has freed its place")
                .isEqualTo(201);
    }

    @Test
    void racing_creates_never_take_a_household_past_the_cap() throws Exception {
        seedHousehold();
        repeatsAlready(MAXIMUM - 1, now);
        List<ApiClient> owners = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            owners.add(signIn(OWNER_EMAIL, OWNER_SECRET));
        }

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(owners.size());
        List<Integer> statuses = new ArrayList<>();
        try {
            List<Future<ApiResponse>> answers = new ArrayList<>();
            for (int i = 0; i < owners.size(); i++) {
                ApiClient owner = owners.get(i);
                String name = "Race " + i;
                answers.add(
                        pool.submit(
                                () -> {
                                    start.await();
                                    return create(owner, name, now, "10.00", true);
                                }));
            }
            start.countDown();
            for (Future<ApiResponse> answer : answers) {
                statuses.add(answer.get(60, TimeUnit.SECONDS).status());
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(statuses).containsOnlyOnce(201).containsOnly(201, 409);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM envelope_series", Long.class))
                .isEqualTo(MAXIMUM);
    }

    @Test
    void one_read_never_writes_more_than_the_cap_times_the_lead() {
        Household household = seedHousehold();
        ApiClient owner = household.owner();
        int stopped = 5;
        repeatsAlready(MAXIMUM - stopped, now);
        for (int i = 0; i < stopped; i++) {
            UUID made = id(create(owner, "Stopped " + i, now, "10.00", true));
            assertThat(stop(owner, made, now.plusMonths(LEAD)).status()).isEqualTo(204);
        }
        for (int i = 0; i < stopped; i++) {
            create(owner, "Extra " + i, now, "10.00", true);
        }
        long before = jdbc.queryForObject("SELECT count(*) FROM envelopes", Long.class);

        list(owner, now.plusMonths(LEAD));

        long written = jdbc.queryForObject("SELECT count(*) FROM envelopes", Long.class) - before;
        assertThat(written)
                .as("ADR-0051 decision 8: a repeat made this month copies into %d more", LEAD)
                .isLessThanOrEqualTo((long) MAXIMUM * LEAD)
                .isEqualTo((long) (MAXIMUM - stopped) * LEAD + (long) stopped * (LEAD - 1));
    }

    /**
     * A "this month and later" change takes the series before it writes any month, the order a stop
     * and a fill take them in. Deterministic, as {@code DebtLockingIT} is: the other transaction
     * holds the series, as a stop does first, waits until the change is blocked, then takes the
     * month the change is writing, as a stop does next. A change that wrote the month before
     * locking the series would hold it, and PostgreSQL would break the deadlock.
     */
    @Test
    void this_and_later_locks_the_series_before_any_month_so_a_stop_cannot_cross_it()
            throws Exception {
        Household household = seedHousehold();
        UUID first = id(create(household.owner(), "Groceries", now, "2000.00", true));
        list(household.owner(), now.plusMonths(2));
        JsonNode next = only(list(household.owner(), now.plusMonths(1)), "Groceries");
        UUID copy = UUID.fromString(next.get("id").asString());
        UUID repeat =
                jdbc.queryForObject(
                        "SELECT series_id FROM envelopes WHERE id = ?", UUID.class, first);
        String body =
                "{\"amount\":\"2500.00\",\"applyTo\":\"THIS_AND_LATER\",\"version\":%d}"
                        .formatted(next.get("version").asLong());

        ExecutorService pool = Executors.newSingleThreadExecutor();
        boolean tookTheMonth;
        ApiResponse changed;
        try (Connection stopping = jdbc.getDataSource().getConnection()) {
            stopping.setAutoCommit(false);
            lockRow(stopping, "envelope_series", repeat);
            Future<ApiResponse> changing =
                    pool.submit(() -> household.owner().patch("/api/envelopes/" + copy, body));
            awaitABackendBlockedBy(stopping);

            tookTheMonth = tryLockRow(stopping, "envelopes", copy);
            stopping.rollback();
            changed = changing.get(60, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(tookTheMonth).as("the month was free while the change waited").isTrue();
        assertThat(changed.status()).as(changed.body()).isEqualTo(200);
        assertThat(amountIn(household, now.plusMonths(2))).isEqualTo("2500.0000");
    }

    // ------------------------------------------------------------------------------- fixtures

    /** Repeats written straight to the table, each starting in and filled through {@code from}. */
    private void repeatsAlready(int count, YearMonth from) {
        UUID householdId = jdbc.queryForObject("SELECT id FROM households LIMIT 1", UUID.class);
        for (int i = 0; i < count; i++) {
            jdbc.update(
                    """
                    INSERT INTO envelope_series (id, household_id, name, amount, first_period,
                                                 filled_through)
                    VALUES (gen_random_uuid(), ?, ?, 1, ?::date, ?::date)
                    """,
                    householdId,
                    "Repeat " + i,
                    from.atDay(1).toString(),
                    from.atDay(1).toString());
        }
    }

    private static ApiResponse stop(ApiClient client, UUID envelopeId, YearMonth from) {
        return client.post(
                "/api/envelopes/" + envelopeId + "/stop-repeating",
                "{\"from\":\"%s\"}".formatted(from));
    }

    private static void lockRow(Connection connection, String table, UUID id) throws SQLException {
        try (PreparedStatement select =
                connection.prepareStatement(
                        "SELECT id FROM " + table + " WHERE id = ? FOR UPDATE")) {
            select.setObject(1, id);
            select.executeQuery().close();
        }
    }

    /** Takes the row lock, or reports that PostgreSQL broke a deadlock by refusing it. */
    private static boolean tryLockRow(Connection connection, String table, UUID id) {
        try {
            lockRow(connection, table, id);
            return true;
        } catch (SQLException refused) {
            return false;
        }
    }

    private ApiResponse create(
            ApiClient client, String name, YearMonth period, String amount, boolean repeats) {
        return client.post(
                "/api/envelopes",
                """
                {"name":"%s","period":"%s","amount":"%s","repeats":%s}
                """
                        .formatted(name, period, amount, repeats));
    }

    private static UUID id(ApiResponse created) {
        if (created.status() != 201) {
            throw new AssertionError("could not create an envelope: " + created.body());
        }
        return UUID.fromString(created.stringField("id"));
    }

    private void logEntry(ApiClient client, UUID envelopeId, String amount) {
        ApiResponse logged =
                client.post(
                        "/api/envelopes/" + envelopeId + "/entries",
                        "{\"amount\":\"%s\"}".formatted(amount));
        assertThat(logged.status()).isEqualTo(201);
    }

    private static JsonNode list(ApiClient client, YearMonth period) {
        ApiResponse listed =
                client.get("/api/envelopes?period=" + period + "&includeArchived=true");
        assertThat(listed.status()).isEqualTo(200);
        return JSON.readTree(listed.body());
    }

    private static JsonNode only(JsonNode page, String name) {
        List<JsonNode> named = new ArrayList<>();
        for (JsonNode envelope : page.get("content")) {
            if (name.equals(envelope.get("name").asString())) {
                named.add(envelope);
            }
        }
        assertThat(named).as("exactly one %s", name).hasSize(1);
        return named.getFirst();
    }

    private String amountIn(Household household, YearMonth period) {
        return only(list(household.owner(), period), "Groceries").get("amount").asString();
    }

    private String idIn(Household household, YearMonth period) {
        return only(list(household.owner(), period), "Groceries").get("id").asString();
    }

    private long copiesOf(UUID envelopeId) {
        return jdbc.queryForObject(
                """
                SELECT count(*) FROM envelopes
                WHERE series_id = (SELECT series_id FROM envelopes WHERE id = ?)
                """,
                Long.class,
                envelopeId);
    }
}
