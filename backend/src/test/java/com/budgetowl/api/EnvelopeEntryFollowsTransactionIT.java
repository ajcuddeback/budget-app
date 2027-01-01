package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * An envelope entry follows the transaction it is in: its date, its amount, and, when the
 * transaction moves to another month, the envelope (docs/features/money-flow.md, "Linked pairs").
 *
 * <p>Each case reads the entry from the database, because what matters is where the money is
 * counted, and the refusal case reads the transaction too: a refused save writes nothing.
 *
 * <p><b>The household's day is fixed at Monday 21 December 2026, noon UTC</b>: after every date the
 * cases use, with December this month and November last month. A repeat is never copied into a
 * month already lived through, so at real time the repeat case failed once December had passed (1
 * January 2027). Members are invited at real time, then {@link #household} stops the clock.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@Import(ReportTestBase.ReportClock.class)
@CoversMoneyWrites(
        value = {"EnvelopeService#updateEntry"},
        writers = {com.budgetowl.envelope.service.EnvelopeService.class})
class EnvelopeEntryFollowsTransactionIT extends ApiTestBase {

    private static final String THEIR_HOUSEHOLD = "Hopper";

    private static final Instant MONDAY_21_DECEMBER = Instant.parse("2026-12-21T12:00:00Z");

    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private ReportTestBase.MovableClock clock;

    // The clock is shared with every class that imports ReportClock: each test seeds at real time,
    // because an invitation's expiry may not come before the database's own now().
    @BeforeEach
    @AfterEach
    void runAtRealTime() {
        clock.moveTo(Instant.now());
    }

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = ?", THEIR_HOUSEHOLD);
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    /** A household seeded at real time, then the household's day is 21 December 2026. */
    private Household household() {
        Household seeded = seedHousehold();
        clock.moveTo(MONDAY_21_DECEMBER);
        return seeded;
    }

    @Test
    void a_new_date_in_the_same_month_reaches_the_entry() {
        Household household = household();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID december = envelope(household.owner(), "Groceries", "2026-12", null, false);
        UUID walmart = createTransaction(household.owner(), current, "2026-12-01", "-210.14", null);
        file(household.owner(), december, walmart);

        ApiResponse edited = edit(household.owner(), walmart, "{\"date\":\"2026-12-20\"}");

        assertThat(edited.status()).isEqualTo(200);
        Map<String, Object> entry = entryOf(walmart);
        assertThat(entry.get("envelope_id")).isEqualTo(december);
        assertThat(entry.get("date").toString()).isEqualTo("2026-12-20");
        assertThat(entry.get("version")).isEqualTo(1L);
    }

    @Test
    void a_new_amount_reaches_the_entry_in_any_month_and_a_new_payee_follows() {
        Household household = household();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID december = envelope(household.owner(), "Groceries", "2026-12", null, false);
        UUID november = envelope(household.owner(), "Groceries", "2026-11", null, false);
        UUID walmart = createTransaction(household.owner(), current, "2026-12-01", "-210.14", null);
        file(household.owner(), december, walmart);

        edit(household.owner(), walmart, "{\"amount\":\"-180.00\",\"payeeName\":\"Walmart\"}");
        edit(household.owner(), walmart, "{\"date\":\"2026-11-28\",\"amount\":\"-175.50\"}");

        Map<String, Object> entry = entryOf(walmart);
        assertThat(entry.get("envelope_id")).isEqualTo(november);
        assertThat(entry.get("amount").toString()).isEqualTo("175.5000");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT name FROM payees WHERE id = ?",
                                String.class,
                                entry.get("payee_id")))
                .isEqualTo("Walmart");
    }

    @Test
    void a_transaction_moving_to_another_month_takes_the_entry_to_the_same_repeat() {
        Household household = household();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID october = envelope(household.owner(), "Groceries", "2026-10", null, true);
        UUID walmart = createTransaction(household.owner(), current, "2026-10-28", "-60.00", null);
        file(household.owner(), october, walmart);

        ApiResponse edited = edit(household.owner(), walmart, "{\"date\":\"2026-12-02\"}");

        assertThat(edited.status()).isEqualTo(200);
        Map<String, Object> entry = entryOf(walmart);
        assertThat(entry.get("envelope_id"))
                .as("December's copy of the repeat, written for the move")
                .isEqualTo(
                        jdbc.queryForObject(
                                "SELECT id FROM envelopes WHERE period = DATE '2026-12-01'",
                                UUID.class));
        assertThat(
                        jdbc.queryForObject(
                                "SELECT series_id FROM envelopes WHERE id = ?",
                                UUID.class,
                                entry.get("envelope_id")))
                .isEqualTo(
                        jdbc.queryForObject(
                                "SELECT series_id FROM envelopes WHERE id = ?",
                                UUID.class,
                                october));
        assertThat(entry.get("date").toString()).isEqualTo("2026-12-02");
    }

    @Test
    void a_transaction_moving_to_another_month_takes_the_entry_to_the_envelope_of_that_name() {
        Household household = household();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID groceries = seededCategoryId("Groceries");
        UUID december = envelope(household.owner(), "Groceries", "2026-12", groceries, false);
        envelope(household.owner(), "Dining", "2026-11", groceries, false);
        UUID november = envelope(household.owner(), "GROCERIES ", "2026-11", groceries, false);
        UUID walmart = createTransaction(household.owner(), current, "2026-12-01", "-210.14", null);
        file(household.owner(), december, walmart);

        edit(household.owner(), walmart, "{\"date\":\"2026-11-28\"}");

        Map<String, Object> entry = entryOf(walmart);
        assertThat(entry.get("envelope_id")).isEqualTo(november);
        assertThat(entry.get("date").toString()).isEqualTo("2026-11-28");
        assertThat(entry.get("version")).isEqualTo(1L);
    }

    @Test
    void with_no_such_envelope_in_that_month_the_save_is_refused_and_nothing_is_written() {
        Household household = household();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID groceries = seededCategoryId("Groceries");
        UUID dining = seededCategoryId("Eating Out");
        UUID december = envelope(household.owner(), "Groceries", "2026-12", groceries, false);
        envelope(household.owner(), "Groceries", "2026-11", dining, false);
        UUID walmart = createTransaction(household.owner(), current, "2026-12-01", "-210.14", null);
        file(household.owner(), december, walmart);
        long before = household.owner().get("/api/transactions/" + walmart).numberField("version");

        ApiResponse refused =
                edit(household.owner(), walmart, "{\"date\":\"2026-11-28\",\"amount\":\"-99.00\"}");

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.body())
                .contains("envelope-missing-in-month")
                .contains("\"envelope\":\"Groceries\"")
                .contains("\"period\":\"2026-11\"");
        ApiResponse transaction = household.owner().get("/api/transactions/" + walmart);
        assertThat(transaction.stringField("date")).isEqualTo("2026-12-01");
        assertThat(transaction.stringField("amount")).isEqualTo("-210.1400");
        assertThat(transaction.numberField("version")).isEqualTo(before);
        Map<String, Object> entry = entryOf(walmart);
        assertThat(entry.get("envelope_id")).isEqualTo(december);
        assertThat(entry.get("date").toString()).isEqualTo("2026-12-01");
        assertThat(entry.get("amount").toString()).isEqualTo("210.1400");
        assertThat(entry.get("version")).isEqualTo(0L);
    }

    @Test
    void an_entry_dated_on_purpose_keeps_its_date_when_the_transaction_moves_in_its_month() {
        Household household = household();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID november = envelope(household.owner(), "Rent", "2026-11", null, false);
        UUID rent = createTransaction(household.owner(), current, "2026-12-01", "-900.00", null);
        household
                .owner()
                .post(
                        "/api/envelopes/" + november + "/entries",
                        "{\"transactionId\":\"%s\",\"date\":\"2026-11-30\"}".formatted(rent));

        edit(household.owner(), rent, "{\"date\":\"2026-12-05\"}");

        Map<String, Object> entry = entryOf(rent);
        assertThat(entry.get("envelope_id")).isEqualTo(november);
        assertThat(entry.get("date").toString()).isEqualTo("2026-11-30");
    }

    @Test
    void an_entry_filed_in_a_neighbouring_month_stays_there_when_the_transaction_changes_month() {
        Household household = household();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID november = envelope(household.owner(), "Rent", "2026-11", null, false);
        envelope(household.owner(), "Rent", "2026-10", null, false);
        UUID rent = createTransaction(household.owner(), current, "2026-12-01", "-900.00", null);
        file(household.owner(), november, rent);

        ApiResponse edited = edit(household.owner(), rent, "{\"date\":\"2026-10-05\"}");

        assertThat(edited.status()).isEqualTo(200);
        Map<String, Object> entry = entryOf(rent);
        assertThat(entry.get("envelope_id")).isEqualTo(november);
        assertThat(entry.get("date").toString())
                .as("not stamped with a date its envelope's month does not hold")
                .isEqualTo("2026-12-01");
    }

    @Test
    void a_linked_transaction_cannot_become_money_arriving() {
        Household household = household();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID december = envelope(household.owner(), "Groceries", "2026-12", null, false);
        UUID walmart = createTransaction(household.owner(), current, "2026-12-01", "-210.14", null);
        file(household.owner(), december, walmart);

        ApiResponse refused = edit(household.owner(), walmart, "{\"amount\":\"20.00\"}");

        assertThat(refused.status()).isEqualTo(400);
        assertThat(entryOf(walmart).get("amount").toString()).isEqualTo("210.1400");
    }

    @Test
    void a_viewer_cannot_move_a_transaction_and_so_cannot_move_its_entry() {
        Household household = household();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID december = envelope(household.owner(), "Groceries", "2026-12", null, false);
        envelope(household.owner(), "Groceries", "2026-11", null, false);
        UUID walmart = createTransaction(household.owner(), current, "2026-12-01", "-210.14", null);
        file(household.owner(), december, walmart);
        long version = household.owner().get("/api/transactions/" + walmart).numberField("version");

        ApiResponse refused =
                household
                        .viewer()
                        .patch(
                                "/api/transactions/" + walmart,
                                "{\"date\":\"2026-11-28\",\"version\":%d}".formatted(version));

        assertThat(refused.status()).isEqualTo(403);
        assertThat(entryOf(walmart).get("envelope_id")).isEqualTo(december);
    }

    @Test
    void an_envelope_in_another_household_is_never_chosen() {
        Household household = household();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID december = envelope(household.owner(), "Groceries", "2026-12", null, false);
        UUID theirs = seedAnotherHouseholdsEnvelope("Groceries", "2026-11");
        UUID walmart = createTransaction(household.owner(), current, "2026-12-01", "-210.14", null);
        file(household.owner(), december, walmart);

        ApiResponse refused = edit(household.owner(), walmart, "{\"date\":\"2026-11-28\"}");

        assertThat(refused.status()).isEqualTo(409);
        assertThat(entryOf(walmart).get("envelope_id")).isEqualTo(december);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM envelope_entries WHERE envelope_id = ?",
                                Long.class,
                                theirs))
                .isZero();
    }

    @Test
    void editing_a_paid_with_entrys_date_into_another_month_moves_it_the_same_way() {
        Household household = household();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID december = envelope(household.owner(), "Groceries", "2026-12", null, false);
        UUID november = envelope(household.owner(), "Groceries", "2026-11", null, false);
        ApiResponse logged = paidWith(household.owner(), december, current);
        String entryPath = "/api/envelopes/" + december + "/entries/" + logged.stringField("id");

        ApiResponse edited =
                household
                        .owner()
                        .patch(
                                entryPath,
                                "{\"date\":\"2026-11-28\",\"version\":%d}"
                                        .formatted(logged.numberField("version")));

        assertThat(edited.status()).isEqualTo(200);
        assertThat(edited.stringField("envelopeId")).isEqualTo(november.toString());
        UUID walmart = UUID.fromString(logged.stringField("transactionId"));
        assertThat(entryOf(walmart).get("envelope_id")).isEqualTo(november);
        assertThat(household.owner().get("/api/transactions/" + walmart).stringField("date"))
                .isEqualTo("2026-11-28");
    }

    @Test
    void editing_a_paid_with_entrys_date_into_a_month_with_no_envelope_changes_nothing() {
        Household household = household();
        UUID current = createAccount(household.owner(), "Current", null);
        UUID december = envelope(household.owner(), "Groceries", "2026-12", null, false);
        ApiResponse logged = paidWith(household.owner(), december, current);

        ApiResponse refused =
                household
                        .owner()
                        .patch(
                                "/api/envelopes/"
                                        + december
                                        + "/entries/"
                                        + logged.stringField("id"),
                                "{\"date\":\"2026-11-28\",\"version\":%d}"
                                        .formatted(logged.numberField("version")));

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.body()).contains("envelope-missing-in-month");
        UUID walmart = UUID.fromString(logged.stringField("transactionId"));
        assertThat(entryOf(walmart).get("date").toString()).isEqualTo("2026-12-03");
        assertThat(household.owner().get("/api/transactions/" + walmart).stringField("date"))
                .isEqualTo("2026-12-03");
    }

    // ---------------------------------------------------------------------------------- helpers

    private UUID envelope(
            ApiClient client, String name, String period, UUID categoryId, boolean repeats) {
        ApiResponse created =
                client.post(
                        "/api/envelopes",
                        """
                        {"name":"%s","period":"%s","amount":"400.00","categoryId":%s,"repeats":%s}
                        """
                                .formatted(
                                        name,
                                        period,
                                        categoryId == null ? "null" : "\"" + categoryId + "\"",
                                        repeats));
        if (created.status() != 201) {
            throw new AssertionError("could not create an envelope: " + created.body());
        }
        return UUID.fromString(created.stringField("id"));
    }

    private static void file(ApiClient client, UUID envelopeId, UUID transactionId) {
        ApiResponse filed =
                client.post(
                        "/api/envelopes/" + envelopeId + "/entries",
                        "{\"transactionId\":\"%s\"}".formatted(transactionId));
        if (filed.status() != 201) {
            throw new AssertionError("could not file the transaction: " + filed.body());
        }
    }

    private static ApiResponse paidWith(ApiClient client, UUID envelopeId, UUID accountId) {
        ApiResponse logged =
                client.post(
                        "/api/envelopes/" + envelopeId + "/entries",
                        """
                        {"amount":"86.40","date":"2026-12-03","paidFromAccountId":"%s"}
                        """
                                .formatted(accountId));
        if (logged.status() != 201) {
            throw new AssertionError("could not log the entry: " + logged.body());
        }
        return logged;
    }

    /** Edits a transaction as the version it is at now, so a case names only what it changes. */
    private static ApiResponse edit(ApiClient client, UUID transactionId, String fields) {
        String path = "/api/transactions/" + transactionId;
        long version = client.get(path).numberField("version");
        return client.patch(
                path, fields.substring(0, fields.length() - 1) + ",\"version\":" + version + "}");
    }

    private Map<String, Object> entryOf(UUID transactionId) {
        return jdbc.queryForMap(
                "SELECT envelope_id, date, amount, payee_id, version FROM envelope_entries"
                        + " WHERE transaction_id = ?",
                transactionId);
    }

    /** A second household's envelope, which a bare name-and-month lookup would find. */
    private UUID seedAnotherHouseholdsEnvelope(String name, String period) {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID envelope = UUID.randomUUID();
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status -> {
                            jdbc.update(
                                    "INSERT INTO users (id, email, display_name)"
                                            + " VALUES (?, 'grace-elsewhere@example.com', 'Grace')",
                                    owner);
                            jdbc.update(
                                    "INSERT INTO households (id, name, base_currency)"
                                            + " VALUES (?, ?, 'USD')",
                                    household,
                                    THEIR_HOUSEHOLD);
                            jdbc.update(
                                    "INSERT INTO household_members (id, household_id, user_id, role)"
                                            + " VALUES (?, ?, ?, 'OWNER')",
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                            jdbc.update(
                                    "INSERT INTO envelopes (id, household_id, name, period, amount)"
                                            + " VALUES (?, ?, ?, ?::date, 100)",
                                    envelope,
                                    household,
                                    name,
                                    period + "-01");
                        });
        return envelope;
    }
}
