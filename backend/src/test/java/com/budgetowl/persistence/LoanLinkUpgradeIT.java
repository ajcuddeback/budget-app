package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.debt.service.DebtService;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An existing install upgrading across {@code V87} (bank loan links, #165): every debt keeps its
 * balance, its source and its kept anchors, and no loan link exists until somebody makes one.
 *
 * <p>The database is migrated to {@code V83}, the last version before this on the branch, given a
 * household shaped like the demo one (a confirmed personal loan, a card held at an account), and
 * then upgraded by the application's own start-up.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LoanLinkUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID LOAN = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID CARD = UUID.fromString("00000000-0000-0000-0000-0000000000d2");

    private static final LocalDate STATED = LocalDate.now(ZoneOffset.UTC).minusDays(20);

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "83");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            debt(owner, LOAN, "Personal loan", "INSTALLMENT", "PERSONAL_LOAN", "4800.0000");
            debt(owner, CARD, "Travel card", "CREDIT_CARD", "CREDIT_CARD", "320.0000");
            payment(owner, "USER_LOGGED", "150.0000");
            payment(owner, "STATEMENT_CORRECTION", "-4.1000");
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V83 database", e);
        }
    }

    private static void debt(
            Connection owner, UUID id, String name, String kind, String type, String balance)
            throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO debts (id, household_id, name, kind, type, currency, apr,"
                        + " minimum_payment, anchor_balance, anchor_date, balance_source)"
                        + " VALUES (?, ?, ?, ?, ?, 'USD', 9.900, 150.0000, ?::numeric, ?,"
                        + " 'CONFIRMED')",
                id,
                DEMO,
                name,
                kind,
                type,
                balance,
                STATED);
        // Every debt carries its terms since V49, as the app writes them.
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO debt_terms (id, household_id, debt_id, apr, minimum_payment)"
                        + " VALUES (gen_random_uuid(), ?, ?, 9.900, 150.0000)",
                DEMO,
                id);
    }

    /** A payment and a correction the household made, after the anchor so they count. */
    private static void payment(Connection owner, String provenance, String amount)
            throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO debt_payments (id, household_id, debt_id, paid_date, amount,"
                        + " interest, principal, balance_after, provenance)"
                        + " VALUES (gen_random_uuid(), ?, ?, ?, ?::numeric, 0, ?::numeric, 4650,"
                        + " ?)",
                DEMO,
                LOAN,
                STATED.plusDays(1),
                amount,
                amount,
                provenance);
    }

    @Autowired private JdbcTemplate jdbc;
    @Autowired private DebtService debts;

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }

    @Test
    void every_debt_keeps_its_balance_and_source_and_no_loan_link_exists() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bank_loan_links", Long.class))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT anchor_balance FROM debts WHERE id = ?",
                                java.math.BigDecimal.class,
                                LOAN))
                .isEqualByComparingTo("4800.00");
        assertThat(
                        jdbc.queryForList(
                                "SELECT balance_source FROM debts ORDER BY name", String.class))
                .containsOnly("CONFIRMED");
        assertThat(debts.list(OWNER, false).debts())
                .hasSize(2)
                .allSatisfy(view -> assertThat(view.balanceSource()).isEqualTo("CONFIRMED"));
    }

    @Test
    void every_existing_payment_is_the_households_and_counts_toward_the_cap() {
        assertThat(
                        jdbc.queryForList(
                                "SELECT from_bank FROM debt_payments WHERE debt_id = ?",
                                Boolean.class,
                                LOAN))
                .hasSize(2)
                .containsOnly(false);
        assertThat(
                        jdbc.queryForObject(
                                """
                                SELECT count(*) FROM pg_indexes
                                 WHERE tablename = 'debt_payments'
                                   AND indexname = 'ux_debt_payments_bank_day'
                                """,
                                Integer.class))
                .isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                """
                                SELECT count(*) FROM pg_constraint
                                 WHERE conrelid = 'debt_payments'::regclass
                                   AND conname = 'ck_debt_payments_from_bank_correction'
                                """,
                                Integer.class))
                .isEqualTo(1);
    }

    @Test
    void the_new_table_holds_its_constraints() {
        Integer refused =
                jdbc.queryForObject(
                        """
                        SELECT count(*) FROM pg_constraint
                         WHERE conrelid = 'bank_loan_links'::regclass
                           AND conname IN ('ck_bank_loan_links_not_negative',
                                           'fk_bank_loan_links_debt',
                                           'uq_bank_loan_links_debt',
                                           'uq_bank_loan_links_provider_account')
                        """,
                        Integer.class);
        assertThat(refused).isEqualTo(4);
    }
}
