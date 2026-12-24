package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.income.service.IncomeService;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An existing install upgrading across {@code V83} (#116): every receipt it had keeps what it
 * meant. The new column is null on all of them, so unlinking a deposit from an existing receipt
 * still deletes the receipt, as it did. Only a fill made after the upgrade is put back on unlink.
 *
 * <p>The database is migrated to {@code V76} and given the demo household's paychecks as the
 * previous release stored them: Northwind Systems paid monthly into Everyday Checking, August's
 * paycheck received and linked to the deposit an import brought in, and September's received with
 * no deposit (an older app's tick). The application then starts and Flyway applies {@code V83}.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class IncomeFillUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID NORTHWIND = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID IMPORTED = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    private static final UUID LATER = UUID.fromString("00000000-0000-0000-0000-0000000000e2");
    private static final LocalDate AUGUST_PAY = LocalDate.of(2026, 8, 20);
    private static final LocalDate SEPTEMBER_PAY = LocalDate.of(2026, 9, 20);

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "76");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, type, currency,"
                            + " opening_balance) VALUES (?, ?, 'Everyday Checking', 'CHECKING',"
                            + " 'USD', 1641.75)",
                    CHECKING,
                    DEMO);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount)"
                            + " VALUES (?, ?, ?, DATE '2026-08-20', 2620.0000),"
                            + " (?, ?, ?, DATE '2026-09-21', 2615.0000)",
                    IMPORTED,
                    DEMO,
                    CHECKING,
                    LATER,
                    DEMO,
                    CHECKING);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO income_sources (id, household_id, name, amount, schedule,"
                            + " day_of_month, account_id) VALUES (?, ?, 'Northwind Systems',"
                            + " 2620.0000, 'MONTHLY', 20, ?)",
                    NORTHWIND,
                    DEMO,
                    CHECKING);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO income_terms (id, household_id, income_source_id, pay_kind,"
                            + " amount) VALUES (gen_random_uuid(), ?, ?, 'FIXED', 2620.0000)",
                    DEMO,
                    NORTHWIND);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO income_receipts (id, household_id, income_source_id, pay_date,"
                            + " received_amount, transaction_id) VALUES (gen_random_uuid(), ?, ?,"
                            + " DATE '2026-08-20', 2620.0000, ?), (gen_random_uuid(), ?, ?,"
                            + " DATE '2026-09-20', 2600.0000, NULL)",
                    DEMO,
                    NORTHWIND,
                    IMPORTED,
                    DEMO,
                    NORTHWIND);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V76 database", e);
        }
    }

    @Autowired private DataSource dataSource;
    @Autowired private IncomeService income;

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }

    @Test
    @Order(1)
    void every_existing_receipt_is_exactly_as_it_was_and_is_not_a_fill() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM income_receipts"
                                        + " WHERE received_before_fill IS NOT NULL",
                                Long.class))
                .isZero();
        assertThat(amountOn(jdbc, AUGUST_PAY)).isEqualByComparingTo("2620.00");
        assertThat(amountOn(jdbc, SEPTEMBER_PAY)).isEqualByComparingTo("2600.00");
        assertThat(balance(jdbc)).isEqualByComparingTo("6876.75");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM flyway_schema_history WHERE version = '83'"
                                        + " AND success",
                                Long.class))
                .isEqualTo(1);
    }

    @Test
    @Order(2)
    void unlinking_a_receipt_from_before_the_upgrade_still_deletes_it() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(income.releaseDeposit(OWNER, IMPORTED)).isPresent();

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM income_receipts WHERE pay_date = ?",
                                Long.class,
                                AUGUST_PAY))
                .isZero();
        assertThat(balance(jdbc)).as("the deposit stays").isEqualByComparingTo("6876.75");
    }

    @Test
    @Order(3)
    void a_fill_after_the_upgrade_is_put_back_when_its_deposit_is_deleted() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        income.attachDeposit(OWNER, NORTHWIND, SEPTEMBER_PAY, LATER);
        assertThat(amountOn(jdbc, SEPTEMBER_PAY)).isEqualByComparingTo("2615.00");

        // Deleting the deposit from the ledger nulls the link; the trigger puts the amount back.
        jdbc.update("DELETE FROM transactions WHERE id = ?", LATER);

        assertThat(amountOn(jdbc, SEPTEMBER_PAY)).isEqualByComparingTo("2600.00");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT received_before_fill IS NULL AND transaction_id IS NULL"
                                        + " FROM income_receipts WHERE pay_date = ?",
                                Boolean.class,
                                SEPTEMBER_PAY))
                .isTrue();
    }

    @Test
    @Order(4)
    void the_column_is_only_ever_a_links_and_never_negative() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE income_receipts SET received_before_fill = 1"
                                                + " WHERE pay_date = ?",
                                        SEPTEMBER_PAY))
                .as("not without a deposit")
                .isInstanceOf(DataIntegrityViolationException.class);

        UUID deposit = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO transactions (id, household_id, account_id, date, amount)"
                        + " VALUES (?, ?, ?, DATE '2026-09-22', 2600.0000)",
                deposit,
                DEMO,
                CHECKING);
        String fill =
                "UPDATE income_receipts SET transaction_id = ?, received_before_fill = ?"
                        + " WHERE pay_date = ?";
        assertThatThrownBy(() -> jdbc.update(fill, deposit, new BigDecimal("-1"), SEPTEMBER_PAY))
                .as("never negative")
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.update(fill, deposit, new BigDecimal("2600"), SEPTEMBER_PAY))
                .as("a linked deposit and an amount not negative is a fill")
                .isEqualTo(1);
    }

    private static BigDecimal amountOn(JdbcTemplate jdbc, LocalDate payDate) {
        return jdbc.queryForObject(
                "SELECT received_amount FROM income_receipts WHERE pay_date = ?",
                BigDecimal.class,
                payDate);
    }

    private static BigDecimal balance(JdbcTemplate jdbc) {
        return jdbc.queryForObject(
                "SELECT a.opening_balance + coalesce(sum(t.amount), 0) FROM accounts a"
                        + " LEFT JOIN transactions t ON t.account_id = a.id WHERE a.id = ?"
                        + " GROUP BY a.opening_balance",
                BigDecimal.class,
                CHECKING);
    }
}
