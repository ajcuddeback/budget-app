package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * <b>A bill's end date and a dated scenario change reach only the caller's own household</b> (#85,
 * ADR-0008 as amended by ADR-0017).
 *
 * <p>Another household's bill is a {@code 404} on {@code PATCH /api/bills/{id}} with {@code
 * endDate}, over the session and the bearer transport, never a {@code 403} that would confirm the
 * row exists, and the refused PATCH leaves that bill exactly as it was. A dated scenario change
 * that names it can be neither written nor applied. A {@code VIEWER}'s phone is a {@code 403}.
 *
 * <p>The second household is seeded as {@code BillDebtCrossHouseholdIT} does it, and for the same
 * reasons: plain SQL, with {@code uq_households_singleton} dropped for the test and restored after.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BillEndDateCrossHouseholdIT extends ApiTestBase {

    private static final String THEIR_HOUSEHOLD = "Hopper";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String DATED =
            "{\"expectedAmount\":\"500.00\",\"effectiveFrom\":\"2099-01-01\","
                    + "\"endDate\":\"2099-06-30\"}";

    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = ?", THEIR_HOUSEHOLD);
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    @Test
    void ending_another_households_bill_is_a_404_and_changes_nothing() {
        seedHousehold();
        ApiClient us = signIn(OWNER_EMAIL, OWNER_SECRET);
        UUID theirs = seedASecondHouseholdWithOneBill();

        ApiResponse refused = endIt(us, theirs);

        assertThat(refused.status()).as(refused.body()).isEqualTo(404);
        assertUntouched(theirs);
    }

    @Test
    void the_same_on_the_bearer_transport() {
        seedHousehold();
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
        UUID theirs = seedASecondHouseholdWithOneBill();

        ApiResponse refused = endIt(phone, theirs);

        assertThat(refused.status()).as(refused.body()).isEqualTo(404);
        assertUntouched(theirs);
    }

    @Test
    void a_viewers_phone_cannot_end_a_bill() {
        Household household = seedHousehold();
        UUID ours = gym(household.owner());
        ApiClient viewerPhone = mobile(VIEWER_EMAIL, VIEWER_SECRET, "Alan's phone");

        ApiResponse refused = endIt(viewerPhone, ours);

        assertThat(refused.status()).as(refused.body()).isEqualTo(403);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT end_date FROM bills WHERE id = ?", Object.class, ours))
                .isNull();
    }

    @Test
    void a_dated_scenario_change_naming_another_households_bill_is_never_written_or_applied() {
        seedHousehold();
        ApiClient us = signIn(OWNER_EMAIL, OWNER_SECRET);
        UUID theirs = seedASecondHouseholdWithOneBill();
        ApiResponse made = us.post("/api/scenarios", "{\"name\":\"Theirs\"}");
        assertThat(made.status()).as(made.body()).isEqualTo(201);
        UUID scenario = UUID.fromString(made.stringField("id"));

        // Through the API: the target is looked up in our household, and is not there.
        ApiResponse written =
                us.post(
                        "/api/scenarios/" + scenario + "/changes",
                        "{\"kind\":\"EDIT\",\"targetType\":\"BILL\",\"targetId\":\"%s\",\"payload\":%s}"
                                .formatted(theirs, DATED));
        assertThat(written.status()).as(written.body()).isEqualTo(404);

        // Planted in our scenario's own row, as a corrupted or crafted row would be: applying it
        // writes nothing to their bill.
        UUID ourHousehold =
                jdbc.queryForObject(
                        "SELECT id FROM households WHERE name <> ?", UUID.class, THEIR_HOUSEHOLD);
        UUID change = UUID.randomUUID();
        jdbc.update(
                """
                INSERT INTO scenario_changes (id, household_id, scenario_id, seq, kind, target_type,
                                              target_id, target_version, target_name, payload)
                VALUES (?, ?, ?, 1, 'EDIT', 'BILL', ?, 0, 'Their rent', ?::jsonb)
                """,
                change,
                ourHousehold,
                scenario,
                theirs,
                DATED);
        JsonNode read = JSON.readTree(us.get("/api/scenarios/" + scenario).body());
        assertThat(read.get("changes").get(0).get("status").asString()).isEqualTo("TARGET_GONE");

        ApiResponse applied =
                us.post(
                        "/api/scenarios/" + scenario + "/changes/" + change + "/apply",
                        "{\"targetVersion\":0}");
        assertThat(applied.status()).as(applied.body()).isIn(404, 422);
        assertUntouched(theirs);
    }

    // ------------------------------------------------------------------------------- internals

    private static ApiResponse endIt(ApiClient client, UUID bill) {
        return client.patch("/api/bills/" + bill, "{\"version\":0,\"endDate\":\"2099-06-30\"}");
    }

    private static UUID gym(ApiClient client) {
        ApiResponse created =
                client.post(
                        "/api/bills",
                        """
                        {"name":"Gym","expectedAmount":"40.00",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":5}}
                        """);
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    private void assertUntouched(UUID theirs) {
        Map<String, Object> row =
                jdbc.queryForMap(
                        "SELECT name, expected_amount, end_date, version FROM bills WHERE id = ?",
                        theirs);
        assertThat(row.get("name")).isEqualTo("Their rent");
        assertThat(row.get("end_date")).isNull();
        assertThat(((Number) row.get("version")).longValue()).isZero();
        assertThat(row.get("expected_amount").toString()).isEqualTo("950.0000");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bill_terms WHERE bill_id = ?",
                                Long.class,
                                theirs))
                .as("no dated row was written")
                .isEqualTo(1L);
    }

    /**
     * @return the id of the bill that belongs to the other household
     */
    private UUID seedASecondHouseholdWithOneBill() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");

        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID bill = UUID.randomUUID();

        // A household and its first OWNER are committed together: ck_households_at_least_one_owner
        // is deferred to COMMIT (V3__households.sql).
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
                                    """
                                    INSERT INTO household_members (id, household_id, user_id, role)
                                    VALUES (?, ?, ?, 'OWNER')
                                    """,
                                    UUID.randomUUID(),
                                    household,
                                    owner);
                            jdbc.update(
                                    """
                                    INSERT INTO bills (id, household_id, name, expected_amount,
                                                       schedule, day_of_month, amount_varies)
                                    VALUES (?, ?, 'Their rent', 950.0000, 'MONTHLY', 1, false)
                                    """,
                                    bill,
                                    household);
                            jdbc.update(
                                    """
                                    INSERT INTO bill_terms (id, household_id, bill_id,
                                                            expected_amount, amount_varies)
                                    VALUES (?, ?, ?, 950.0000, false)
                                    """,
                                    UUID.randomUUID(),
                                    household,
                                    bill);
                        });
        return bill;
    }
}
