package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An existing install upgrading across {@code V63} (#115): an overdue bill's MARK_PAID answer can
 * remember how it was paid. The database is migrated to {@code V62}, given a household shaped like
 * the demo one with a check-in draft already holding answers, and then upgraded by the
 * application's own start-up.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CheckInPaidHowUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID SPARE = UUID.fromString("00000000-0000-0000-0000-0000000000c2");
    private static final UUID CHARGE = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID RENT = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    private static final UUID POWER = UUID.fromString("00000000-0000-0000-0000-0000000000e2");
    private static final UUID PHONE = UUID.fromString("00000000-0000-0000-0000-0000000000e3");
    private static final UUID CHECK_IN = UUID.fromString("00000000-0000-0000-0000-0000000000f1");
    private static final UUID OLD_MARK_PAID =
            UUID.fromString("00000000-0000-0000-0000-000000000a01");
    private static final UUID OLD_SKIP = UUID.fromString("00000000-0000-0000-0000-000000000a02");

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "62");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            account(owner, CHECKING, "Checking");
            account(owner, SPARE, "Spare");
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount)"
                            + " VALUES (?, ?, ?, '2026-08-01'::date, -41.2000)",
                    CHARGE,
                    DEMO,
                    CHECKING);
            bill(owner, RENT, "Rent");
            bill(owner, POWER, "Power");
            bill(owner, PHONE, "Phone");
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO check_ins (id, household_id, week_start, status, window_start)"
                            + " VALUES (?, ?, '2026-08-03'::date, 'DRAFT', '2026-07-27'::date)",
                    CHECK_IN,
                    DEMO);
            overdue(owner, OLD_MARK_PAID, RENT, "MARK_PAID");
            overdue(owner, OLD_SKIP, POWER, "SKIP");
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V62 database", e);
        }
    }

    private static void account(Connection owner, UUID id, String name) throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO accounts (id, household_id, name, type, currency, opening_balance)"
                        + " VALUES (?, ?, ?, 'CHECKING', 'USD', 100.00)",
                id,
                DEMO,
                name);
    }

    private static void bill(Connection owner, UUID id, String name) throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO bills (id, household_id, name, expected_amount, schedule,"
                        + " day_of_month) VALUES (?, ?, ?, 50.0000, 'MONTHLY', 1)",
                id,
                DEMO,
                name);
    }

    private static void overdue(Connection owner, UUID id, UUID bill, String choice)
            throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO check_in_answers (id, household_id, check_in_id, item_kind, choice,"
                        + " bill_id, due_date) VALUES (?, ?, ?, 'OVERDUE_BILL', ?, ?,"
                        + " '2026-07-01'::date)",
                id,
                DEMO,
                CHECK_IN,
                choice,
                bill);
    }

    @Autowired private DataSource dataSource;

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }

    private int insertAnswer(String kind, String choice, UUID bill, UUID account, UUID link) {
        return new JdbcTemplate(dataSource)
                .update(
                        "INSERT INTO check_in_answers (id, household_id, check_in_id, item_kind,"
                                + " choice, bill_id, due_date, paid_from_account_id,"
                                + " linked_transaction_id)"
                                + " VALUES (gen_random_uuid(), ?, ?, ?, ?, ?, '2026-07-02'::date,"
                                + " ?, ?)",
                        DEMO,
                        CHECK_IN,
                        kind,
                        choice,
                        bill,
                        account,
                        link);
    }

    @Test
    void existing_answers_survive_and_keep_both_columns_null() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM check_in_answers WHERE id IN (?, ?)",
                                Long.class,
                                OLD_MARK_PAID,
                                OLD_SKIP))
                .isEqualTo(2);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM check_in_answers WHERE id IN (?, ?)"
                                        + " AND paid_from_account_id IS NULL AND"
                                        + " linked_transaction_id IS NULL",
                                Long.class,
                                OLD_MARK_PAID,
                                OLD_SKIP))
                .isEqualTo(2);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT choice FROM check_in_answers WHERE id = ?",
                                String.class,
                                OLD_MARK_PAID))
                .isEqualTo("MARK_PAID");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM flyway_schema_history WHERE version = '63'"
                                        + " AND success",
                                Long.class))
                .isEqualTo(1);
    }

    @Test
    void a_mark_paid_answer_takes_an_account_or_a_link_but_not_both() {
        assertThat(insertAnswer("OVERDUE_BILL", "MARK_PAID", PHONE, SPARE, null)).isEqualTo(1);
        new JdbcTemplate(dataSource)
                .update("DELETE FROM check_in_answers WHERE bill_id = ?", PHONE);
        assertThat(insertAnswer("OVERDUE_BILL", "MARK_PAID", PHONE, null, CHARGE)).isEqualTo(1);
        new JdbcTemplate(dataSource)
                .update("DELETE FROM check_in_answers WHERE bill_id = ?", PHONE);

        assertThatThrownBy(() -> insertAnswer("OVERDUE_BILL", "MARK_PAID", PHONE, SPARE, CHARGE))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_check_in_answers_paid_how");
    }

    @Test
    void neither_is_allowed_on_an_answer_that_is_not_a_mark_paid() {
        assertThatThrownBy(() -> insertAnswer("OVERDUE_BILL", "SKIP", PHONE, SPARE, null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_check_in_answers_paid_how");
        assertThatThrownBy(() -> insertAnswer("OVERDUE_BILL", "LEAVE", PHONE, null, CHARGE))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_check_in_answers_paid_how");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        // And an existing MARK_PAID cannot be edited into the other states either.
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE check_in_answers SET choice = 'SKIP',"
                                                + " paid_from_account_id = ? WHERE id = ?",
                                        SPARE,
                                        OLD_MARK_PAID))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void deleting_the_linked_charge_keeps_the_answer_and_deleting_the_account_removes_it() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        UUID charge = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO transactions (id, household_id, account_id, date, amount)"
                        + " VALUES (?, ?, ?, '2026-08-02'::date, -9.0000)",
                charge,
                DEMO,
                CHECKING);
        jdbc.update(
                "INSERT INTO accounts (id, household_id, name, type, currency, opening_balance)"
                        + " VALUES (?, ?, 'Scratch', 'CHECKING', 'USD', 1.00)",
                account,
                DEMO);
        UUID linked = UUID.randomUUID();
        UUID drafted = UUID.randomUUID();
        String sql =
                "INSERT INTO check_in_answers (id, household_id, check_in_id, item_kind, choice,"
                        + " bill_id, due_date, paid_from_account_id, linked_transaction_id)"
                        + " VALUES (?, ?, ?, 'OVERDUE_BILL', 'MARK_PAID', ?, ?::date, ?, ?)";
        jdbc.update(sql, linked, DEMO, CHECK_IN, POWER, "2026-06-01", null, charge);
        jdbc.update(sql, drafted, DEMO, CHECK_IN, PHONE, "2026-06-01", account, null);

        jdbc.update("DELETE FROM transactions WHERE id = ?", charge);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT linked_transaction_id IS NULL AND household_id = ?"
                                        + " FROM check_in_answers WHERE id = ?",
                                Boolean.class,
                                DEMO,
                                linked))
                .isTrue();

        jdbc.update("DELETE FROM accounts WHERE id = ?", account);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM check_in_answers WHERE id = ?",
                                Long.class,
                                drafted))
                .isZero();
    }
}
