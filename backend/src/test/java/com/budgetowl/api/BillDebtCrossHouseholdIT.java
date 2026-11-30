package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * <b>A bill cannot be linked to another household's debt.</b>
 *
 * <p>{@code PATCH /api/bills/{id}} with {@code paysOffDebt.debtId} naming a debt that belongs to
 * somebody else is a {@code 404}, never a {@code 403} that would confirm the row exists (ADR-0008
 * as amended by ADR-0017), and the refused PATCH changes nothing on either side: not the bill's
 * other fields sent alongside, and not the other household's debt.
 *
 * <p>The second household is seeded as {@code AccountCrossHouseholdIT} does it, and for the same
 * reasons: plain SQL, with {@code uq_households_singleton} dropped for the test and restored after.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BillDebtCrossHouseholdIT extends ApiTestBase {

    private static final String THEIR_HOUSEHOLD = "Hopper";

    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void restoreTheSingletonIndex() {
        jdbc.update("DELETE FROM households WHERE name = ?", THEIR_HOUSEHOLD);
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");
        jdbc.execute("CREATE UNIQUE INDEX uq_households_singleton ON households ((true))");
    }

    @Test
    void linking_another_households_debt_on_an_edit_is_a_404_and_changes_nothing() {
        Household household = seedHousehold();
        UUID bill = carPayment(household.owner());
        UUID theirs = seedASecondHouseholdWithOneDebt();

        ApiResponse refused = linkAndRename(household.owner(), bill, theirs);

        assertThat(refused.status()).as(refused.body()).isEqualTo(404);
        assertUntouched(bill, theirs);
    }

    @Test
    void the_same_on_the_bearer_transport() {
        seedHousehold();
        ApiClient phone = mobile(OWNER_EMAIL, OWNER_SECRET, "Ada's phone");
        UUID bill = carPayment(phone);
        UUID theirs = seedASecondHouseholdWithOneDebt();

        ApiResponse refused = linkAndRename(phone, bill, theirs);

        assertThat(refused.status()).as(refused.body()).isEqualTo(404);
        assertUntouched(bill, theirs);
    }

    // ------------------------------------------------------------------------------- internals

    private static UUID carPayment(ApiClient client) {
        ApiResponse created =
                client.post(
                        "/api/bills",
                        """
                        {"name":"Car payment","expectedAmount":"342.00",
                         "schedule":{"kind":"MONTHLY","dayOfMonth":5}}
                        """);
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.stringField("id"));
    }

    /** A rename rides along, so a half-applied PATCH would show. */
    private static ApiResponse linkAndRename(ApiClient client, UUID bill, UUID theirs) {
        return client.patch(
                "/api/bills/" + bill,
                "{\"version\":0,\"name\":\"Renamed\",\"paysOffDebt\":{\"debtId\":\"%s\"}}"
                        .formatted(theirs));
    }

    private void assertUntouched(UUID bill, UUID theirs) {
        Map<String, Object> row =
                jdbc.queryForMap("SELECT name, version FROM bills WHERE id = ?", bill);
        assertThat(row.get("name")).isEqualTo("Car payment");
        assertThat(((Number) row.get("version")).longValue()).isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debts WHERE bill_id = ?", Long.class, bill))
                .isZero();
        Map<String, Object> debt =
                jdbc.queryForMap("SELECT bill_id, version FROM debts WHERE id = ?", theirs);
        assertThat(debt.get("bill_id")).isNull();
        assertThat(((Number) debt.get("version")).longValue()).isZero();
    }

    /**
     * @return the id of the debt that belongs to the other household
     */
    private UUID seedASecondHouseholdWithOneDebt() {
        jdbc.execute("DROP INDEX IF EXISTS uq_households_singleton");

        UUID household = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID debt = UUID.randomUUID();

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
                                    INSERT INTO debts (id, household_id, name, kind, type,
                                                       currency, apr, minimum_payment,
                                                       anchor_balance, anchor_date, balance_source)
                                    VALUES (?, ?, 'Grace''s car loan', 'INSTALLMENT', 'CAR_LOAN',
                                            'GBP', 5.900, 342.0000, 9000.0000, ?, 'CONFIRMED')
                                    """,
                                    debt,
                                    household,
                                    LocalDate.now(ZoneOffset.UTC));
                        });
        return debt;
    }
}
