package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.debt.service.PayoffPlanService;
import com.budgetowl.debt.service.PlanView;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An instance upgrading across {@code V23} keeps the plan it had, now stored as an extra on top of
 * the minimums.
 *
 * <p>Each database is migrated to {@code V21}, given a household as an instance from before {@code
 * V23} stored it, and then upgraded. The demo household (`tools/ui/fixtures/demo-data.ts`) puts
 * $905 a month against minimums of $185 + $342 + $118 = $645, so its extra is $260 and the
 * application plans exactly what it planned before. The owner's puts $100 against minimums of
 * $160.02: a total below the minimums, which was the extra entered as a total, so it becomes $100
 * on top of them. Its archived, settled and cleared debts, and one in another currency, are not
 * minimums the plan ranks and do not count.
 */
@SpringBootTest
class PayoffPlanExtraUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = container();

    private static final UUID DEMO_OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a2");
    private static final UUID OWNERS = UUID.fromString("00000000-0000-0000-0000-0000000000b2");

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    static {
        POSTGRES.start();
        migrate(POSTGRES, "21");
        try (Connection owner = connect(POSTGRES)) {
            owner.setAutoCommit(false);
            household(owner, DEMO_OWNER, "ada@example.com", DEMO, "Demo");
            debt(owner, DEMO, "Visa", "CREDIT_CARD", "USD", "22.900", "185.00", "6180.00");
            debt(owner, DEMO, "Car loan", "INSTALLMENT", "USD", "6.400", "342.00", "18400.00");
            debt(owner, DEMO, "Student loan", "INSTALLMENT", "USD", "4.500", "118.00", "9650.00");
            plan(owner, DEMO, "905.00");
            snapshot(owner, DEMO, "905.00", "2028-01-01", "2880.41");
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V21 database", e);
        }
    }

    @Autowired private PayoffPlanService plans;

    @Autowired private DataSource dataSource;

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }

    @Test
    void theDemoPlanKeepsItsTotalAndRungOneKeepsItsExtra() {
        PlanView plan = plans.plan(DEMO_OWNER);

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        assertThat(jdbc.queryForObject("SELECT extra_amount::text FROM payoff_plans", String.class))
                .isEqualTo("260.0000");
        assertThat(plan.monthlyAmount().amount()).isEqualByComparingTo("905.00");
        assertThat(plan.extraAmount().amount()).isEqualByComparingTo("260.00");
        PlanView.CurrencyGroup group = plan.groups().get(0);
        assertThat(group.monthlyAmount().amount()).isEqualByComparingTo("905.00");
        assertThat(group.surplus().amount()).isEqualByComparingTo("260.00");
        PlanView.Rung first = group.selected().rungs().get(0);
        assertThat(first.name()).isEqualTo("Visa");
        assertThat(first.minimum().amount()).isEqualByComparingTo("185.00");
        assertThat(first.extra().amount()).isEqualByComparingTo("260.00");
        assertThat(group.selected().debtFreeMonth()).isNotNull();
        assertThat(group.minimumsOnly().debtFreeMonth()).isAfter(group.selected().debtFreeMonth());
    }

    @Test
    void theStoredTotalAndTheSnapshotAreUntouched() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT monthly_amount::text FROM payoff_plans", String.class))
                .isEqualTo("905.0000");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT monthly_amount::text || ' ' || total_interest::text"
                                        + " FROM payoff_plan_snapshots",
                                String.class))
                .isEqualTo("905.0000 2880.4100");
    }

    /**
     * The owner's case, on a database of its own: an instance holds one household. Flyway alone,
     * since the backfill is the migration's and nothing else writes the column.
     */
    @Test
    void aTotalBelowTheMinimumsBecomesTheExtraOnTopOfThem() throws SQLException {
        try (PostgreSQLContainer<?> postgres = container()) {
            postgres.start();
            migrate(postgres, "21");
            try (Connection owner = connect(postgres)) {
                owner.setAutoCommit(false);
                household(owner, OWNER, "owner@example.com", OWNERS, "Owner");
                debt(owner, OWNERS, "Card", "CREDIT_CARD", "USD", "24.990", "35.02", "1200.00");
                debt(owner, OWNERS, "Loan", "INSTALLMENT", "USD", "8.000", "125.00", "3000.00");
                UUID archived = debt(owner, OWNERS, "Old", "CREDIT_CARD", "USD", "20", "40", "900");
                update(owner, "UPDATE debts SET archived = true WHERE id = ?", archived);
                UUID settled =
                        debt(owner, OWNERS, "Store", "CREDIT_CARD", "USD", "29", "25", "300");
                update(owner, "UPDATE debts SET paid_off_at = now() WHERE id = ?", settled);
                UUID cleared = debt(owner, OWNERS, "Phone", "INSTALLMENT", "USD", "0", "30", "60");
                payment(owner, OWNERS, cleared, "60.00");
                debt(owner, OWNERS, "Euro card", "CREDIT_CARD", "EUR", "18", "60", "800");
                plan(owner, OWNERS, "100.00");
                snapshot(owner, OWNERS, "100.00", "2027-06-01", "0.00");
                owner.commit();
            }
            migrate(postgres, "latest");

            JdbcTemplate jdbc =
                    new JdbcTemplate(
                            new DriverManagerDataSource(
                                    postgres.getJdbcUrl(),
                                    postgres.getUsername(),
                                    postgres.getPassword()));
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT extra_amount::text || ' ' || monthly_amount::text"
                                            + " FROM payoff_plans",
                                    String.class))
                    .isEqualTo("100.0000 100.0000");
            assertThat(
                            jdbc.queryForObject(
                                    "SELECT monthly_amount::text FROM payoff_plan_snapshots",
                                    String.class))
                    .isEqualTo("100.0000");
        }
    }

    // ------------------------------------------------------------ plain SQL against V21

    private static PostgreSQLContainer<?> container() {
        return new PostgreSQLContainer<>("postgres:16-alpine")
                .withDatabaseName("budgetowl")
                .withUsername("budgetowl")
                .withPassword("test-only-not-a-secret");
    }

    private static void migrate(PostgreSQLContainer<?> postgres, String target) {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .target(target)
                .load()
                .migrate();
    }

    private static Connection connect(PostgreSQLContainer<?> postgres) throws SQLException {
        return DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    }

    private static void household(
            Connection connection, UUID user, String email, UUID household, String name)
            throws SQLException {
        update(
                connection,
                "INSERT INTO users (id, email, display_name) VALUES (?, ?, 'Ada')",
                user,
                email);
        update(
                connection,
                "INSERT INTO households (id, name, base_currency) VALUES (?, ?, 'USD')",
                household,
                name);
        update(
                connection,
                "INSERT INTO household_members (id, household_id, user_id, role)"
                        + " VALUES (gen_random_uuid(), ?, ?, 'OWNER')",
                household,
                user);
    }

    private static UUID debt(
            Connection connection,
            UUID household,
            String name,
            String kind,
            String currency,
            String apr,
            String minimum,
            String balance)
            throws SQLException {
        UUID id = UUID.randomUUID();
        update(
                connection,
                "INSERT INTO debts (id, household_id, name, kind, currency, apr, minimum_payment,"
                        + " anchor_balance, anchor_date, balance_source)"
                        + " VALUES (?, ?, ?, ?, ?, ?::numeric, ?::numeric, ?::numeric, ?,"
                        + " 'CONFIRMED')",
                id,
                household,
                name,
                kind,
                currency,
                apr,
                minimum,
                balance,
                TODAY);
        return id;
    }

    /** All principal, on the anchor date: the anchored balance it leaves is zero. */
    private static void payment(Connection connection, UUID household, UUID debt, String amount)
            throws SQLException {
        update(
                connection,
                "INSERT INTO debt_payments (id, household_id, debt_id, paid_date, amount, interest,"
                        + " principal, balance_after, provenance)"
                        + " VALUES (gen_random_uuid(), ?, ?, ?, ?::numeric, 0, ?::numeric, 0,"
                        + " 'USER_LOGGED')",
                household,
                debt,
                TODAY,
                amount,
                amount);
    }

    private static void plan(Connection connection, UUID household, String amount)
            throws SQLException {
        update(
                connection,
                "INSERT INTO payoff_plans (id, household_id, strategy, monthly_amount)"
                        + " VALUES (gen_random_uuid(), ?, 'AVALANCHE', ?::numeric)",
                household,
                amount);
    }

    private static void snapshot(
            Connection connection, UUID household, String amount, String month, String interest)
            throws SQLException {
        update(
                connection,
                "INSERT INTO payoff_plan_snapshots (id, household_id, strategy, monthly_amount,"
                        + " currency, debt_free_month, total_interest)"
                        + " VALUES (gen_random_uuid(), ?, 'AVALANCHE', ?::numeric, 'USD', ?::date,"
                        + " ?::numeric)",
                household,
                amount,
                month,
                interest);
    }

    private static void update(Connection connection, String sql, Object... values)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                statement.setObject(i + 1, values[i]);
            }
            statement.executeUpdate();
        }
    }
}
