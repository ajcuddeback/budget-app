package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An instance upgrading across {@code V49} keeps every bill and debt exactly as it was and gains
 * its first dated row (ADR-0056, docs/features/bills-and-income.md, "Storage and upgrade").
 *
 * <p>The database is migrated to {@code V48} and given the demo households' bills and debts as an
 * instance from before {@code V49} stored them: a fixed bill, a varying one, a retired one, the
 * owner's mortgage with its bill, a card, an installment loan whose rate is solved, an archived
 * debt and a paid-off one. {@code V49} is then applied by Flyway, as the application's own start-up
 * would, and nothing that existed changes: one undated row per bill and per debt, equal to the
 * columns it came from.
 *
 * <p>No Spring context: the migration is the subject, and a context is a pool of connections the
 * suite does not need to spend on it. What the application then reads from these rows, every
 * summary and ladder figure included, is {@code BillAndDebtTermsIT}.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BillAndDebtTermsUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID OTHER_OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a2");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-0000000000b2");

    private static String billsBefore;
    private static String debtsBefore;
    private static long bills;
    private static long debts;

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "48");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            // One household per instance is a unique index; a second is seeded around it.
            PayoffPlanExtraUpgradeIT.update(owner, "DROP INDEX IF EXISTS uq_households_singleton");
            PayoffPlanExtraUpgradeIT.household(
                    owner, OTHER_OWNER, "grace@example.com", OTHER, "Other");
            UUID mortgageBill = bill(owner, DEMO, "Mortgage payment", "2100.00", false, null, true);
            bill(owner, DEMO, "Rent", "1450.00", false, null, true);
            bill(owner, DEMO, "Electricity", "120.00", true, "22.00", true);
            bill(owner, DEMO, "Old gym", "12.00", false, null, false);
            bill(owner, OTHER, "Their water", "40.00", false, null, true);

            debt(owner, DEMO, "Visa", "CREDIT_CARD", "22.900", "185.00", null, null, null, null);
            // Installment loan whose rate was never named: a payment and a horizon instead.
            debt(
                    owner,
                    DEMO,
                    "Car loan",
                    "INSTALLMENT",
                    null,
                    "342.00",
                    "342.00",
                    "31",
                    null,
                    null);
            UUID mortgage =
                    debt(
                            owner,
                            DEMO,
                            "Mortgage",
                            "INSTALLMENT",
                            "5.625",
                            "1346.68",
                            null,
                            null,
                            mortgageBill,
                            "600.00");
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "UPDATE debts SET insurance_per_payment = 20.00, fees_per_payment = 5.00,"
                            + " extra_per_month = 100.00, original_term_months = 360,"
                            + " bill_split_confirmed = true WHERE id = ?",
                    mortgage);
            UUID archived =
                    debt(
                            owner,
                            DEMO,
                            "Old card",
                            "CREDIT_CARD",
                            "19.900",
                            "25.00",
                            null,
                            null,
                            null,
                            null);
            PayoffPlanExtraUpgradeIT.update(
                    owner, "UPDATE debts SET archived = true WHERE id = ?", archived);
            UUID settled =
                    debt(
                            owner,
                            DEMO,
                            "Paid card",
                            "CREDIT_CARD",
                            "0.000",
                            "0.00",
                            null,
                            null,
                            null,
                            null);
            PayoffPlanExtraUpgradeIT.update(
                    owner, "UPDATE debts SET paid_off_at = now() WHERE id = ?", settled);
            debt(
                    owner,
                    OTHER,
                    "Their Visa",
                    "CREDIT_CARD",
                    "20.000",
                    "25.00",
                    null,
                    null,
                    null,
                    null);
            // A mark the previous release left, from a day: the migration replaces it with "all".
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO net_worth_dirty (household_id, from_day, marked_at)"
                            + " VALUES (?, DATE '2026-05-01', now())",
                    DEMO);
            owner.commit();

            billsBefore = fingerprint(owner, "bills");
            debtsBefore = fingerprint(owner, "debts");
            bills = count(owner, "bills");
            debts = count(owner, "debts");
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V48 database", e);
        }
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "49");
    }

    @Test
    void every_bill_and_debt_has_exactly_one_undated_row_from_its_own_columns()
            throws SQLException {
        try (Connection connection = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            assertThat(bills).isEqualTo(5);
            assertThat(debts).isEqualTo(6);
            assertThat(count(connection, "bill_terms")).isEqualTo(bills);
            assertThat(count(connection, "debt_terms")).isEqualTo(debts);
            assertThat(
                            scalar(
                                    connection,
                                    "SELECT count(*) FROM bill_terms WHERE effective_from IS NOT NULL"))
                    .isZero();
            assertThat(
                            scalar(
                                    connection,
                                    "SELECT count(*) FROM debt_terms WHERE effective_month IS NOT NULL"))
                    .isZero();
            assertThat(
                            scalar(
                                    connection,
                                    "SELECT count(*) FROM bills b WHERE (SELECT count(*) FROM"
                                            + " bill_terms t WHERE t.bill_id = b.id) <> 1"))
                    .isZero();
            assertThat(
                            scalar(
                                    connection,
                                    "SELECT count(*) FROM debts d WHERE (SELECT count(*) FROM"
                                            + " debt_terms t WHERE t.debt_id = d.id) <> 1"))
                    .isZero();
            assertThat(
                            scalar(
                                    connection,
                                    "SELECT count(*) FROM bill_terms t JOIN bills b ON b.id ="
                                            + " t.bill_id AND b.household_id = t.household_id"
                                            + " WHERE t.expected_amount = b.expected_amount"
                                            + " AND t.amount_varies = b.amount_varies"
                                            + " AND t.tolerance IS NOT DISTINCT FROM b.tolerance"))
                    .isEqualTo(bills);
            assertThat(
                            scalar(
                                    connection,
                                    "SELECT count(*) FROM debt_terms t JOIN debts d ON d.id ="
                                            + " t.debt_id AND d.household_id = t.household_id"
                                            + " WHERE t.apr IS NOT DISTINCT FROM d.apr"
                                            + " AND t.minimum_payment = d.minimum_payment"
                                            + " AND t.payment IS NOT DISTINCT FROM d.payment"
                                            + " AND t.months_left IS NOT DISTINCT FROM d.months_left"
                                            + " AND t.payoff_month IS NOT DISTINCT FROM d.payoff_month"
                                            + " AND t.original_term_months IS NOT DISTINCT FROM"
                                            + " d.original_term_months"
                                            + " AND t.escrow_per_payment IS NOT DISTINCT FROM"
                                            + " d.escrow_per_payment"
                                            + " AND t.insurance_per_payment IS NOT DISTINCT FROM"
                                            + " d.insurance_per_payment"
                                            + " AND t.fees_per_payment IS NOT DISTINCT FROM"
                                            + " d.fees_per_payment"
                                            + " AND t.extra_per_month IS NOT DISTINCT FROM"
                                            + " d.extra_per_month"))
                    .isEqualTo(debts);
        }
    }

    @Test
    void nothing_that_existed_changes_meaning() throws SQLException {
        try (Connection connection = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            assertThat(fingerprint(connection, "bills"))
                    .as("every bill column, byte for byte")
                    .isEqualTo(billsBefore);
            assertThat(fingerprint(connection, "debts"))
                    .as("every debt column, byte for byte")
                    .isEqualTo(debtsBefore);
            assertThat(count(connection, "bills")).isEqualTo(bills);
            assertThat(count(connection, "debts")).isEqualTo(debts);
            assertThat(
                            scalar(
                                    connection,
                                    "SELECT count(*) FROM debt_terms WHERE apr IS NULL"
                                            + " AND payment IS NOT NULL AND months_left IS NOT NULL"))
                    .as("the solved-rate loan keeps the degrees-of-freedom rule in its row")
                    .isEqualTo(1);
        }
    }

    @Test
    void every_household_is_marked_for_a_full_rebuild_and_a_mark_it_had_is_widened()
            throws SQLException {
        try (Connection connection = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            assertThat(scalar(connection, "SELECT count(*) FROM net_worth_dirty")).isEqualTo(2);
            assertThat(
                            scalar(
                                    connection,
                                    "SELECT count(*) FROM net_worth_dirty WHERE from_day IS NULL"))
                    .as("null is everything, and it replaces the day the earlier mark named")
                    .isEqualTo(2);
        }
    }

    // ------------------------------------------------------------------------------ helpers

    private static UUID bill(
            Connection owner,
            UUID household,
            String name,
            String amount,
            boolean varies,
            String tolerance,
            boolean active)
            throws SQLException {
        UUID id = UUID.randomUUID();
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO bills (id, household_id, name, expected_amount, schedule, day_of_month,"
                        + " amount_varies, tolerance, active) VALUES (?, ?, ?, ?::numeric,"
                        + " 'MONTHLY', 1, ?, ?::numeric, ?)",
                id,
                household,
                name,
                amount,
                varies,
                tolerance,
                active);
        return id;
    }

    private static UUID debt(
            Connection owner,
            UUID household,
            String name,
            String kind,
            String apr,
            String minimum,
            String payment,
            String monthsLeft,
            UUID bill,
            String escrow)
            throws SQLException {
        UUID id = UUID.randomUUID();
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO debts (id, household_id, name, kind, type, currency, apr,"
                        + " minimum_payment, payment, months_left, bill_id, escrow_per_payment,"
                        + " anchor_balance, anchor_date, balance_source)"
                        + " VALUES (?, ?, ?, ?, ?, 'USD', ?::numeric, ?::numeric, ?::numeric,"
                        + " ?::integer, ?, ?::numeric, 5000.00, DATE '2026-06-01', 'CONFIRMED')",
                id,
                household,
                name,
                kind,
                "CREDIT_CARD".equals(kind) ? "CREDIT_CARD" : "MORTGAGE",
                apr,
                minimum,
                payment,
                monthsLeft,
                bill,
                escrow);
        return id;
    }

    /** Every column of every row, so a changed value or a row that moved shows as a difference. */
    private static String fingerprint(Connection connection, String table) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet result =
                        statement.executeQuery(
                                "SELECT md5(string_agg(t::text, ',' ORDER BY t.id::text)) FROM "
                                        + table
                                        + " t")) {
            result.next();
            return result.getString(1);
        }
    }

    private static long count(Connection connection, String table) throws SQLException {
        return scalar(connection, "SELECT count(*) FROM " + table);
    }

    private static long scalar(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getLong(1);
        }
    }
}
