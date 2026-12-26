package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.bill.domain.OccurrenceStatus;
import com.budgetowl.bill.service.StatusRecord;
import com.budgetowl.debt.service.DebtPaymentService;
import com.budgetowl.planlink.service.PlanLinkService;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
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
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An existing install upgrading across {@code V93} (#176 review, M3): every payment it already
 * holds reads {@code marked_its_bill = false}, which is what each one means, and no payment,
 * balance or "already paid" answer moves on upgrade.
 *
 * <p>The database is migrated to {@code V92} and given the demo household's car loan as {@code
 * tools/ui/fixtures/demo-data.ts} has it (10,650.00 from 1 March 2026, 6.4%, 342.00 a month) and
 * its two payments logged by hand (5 April and 5 June). It also holds the shape 0.8.0 wrote when
 * its bill was marked paid with "Also record this against Car loan" on a charge already in checking
 * (#176 review): the August payment answers the 5 August bill date and names the charge as {@code
 * plan_link_transaction_id}, with no transaction of its own. {@code V93} is applied by the
 * application's own start-up, on 20 August 2026.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class DebtPaymentMarkedItsBillUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = UpgradeDatabase.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CAR = UUID.fromString("00000000-0000-0000-0000-0000000000d2");
    private static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID CAR_BILL = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    private static final UUID CHARGE = UUID.fromString("00000000-0000-0000-0000-0000000000f1");
    private static final UUID AUGUST = UUID.fromString("00000000-0000-0000-0000-0000000000f2");

    static {
        POSTGRES.start();
        UpgradeDatabase.migrate(POSTGRES, "92");
        try (Connection owner = UpgradeDatabase.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            UpgradeDatabase.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO debts (id, household_id, name, kind, type, currency, apr,"
                            + " minimum_payment, anchor_balance, anchor_date, balance_source)"
                            + " VALUES (?, ?, 'Car loan', 'INSTALLMENT', 'CAR_LOAN', 'USD', 6.400,"
                            + " 342.0000, 10650.0000, DATE '2026-03-01', 'CONFIRMED')",
                    CAR,
                    DEMO);
            for (String[] paid :
                    new String[][] {
                        {"2026-04-05", "56.8000", "285.2000", "10364.8000"},
                        {"2026-06-05", "55.2800", "286.7200", "10078.0800"}
                    }) {
                UpgradeDatabase.update(
                        owner,
                        "INSERT INTO debt_payments (id, household_id, debt_id, paid_date, amount,"
                                + " interest, principal, balance_after, provenance) VALUES"
                                + " (gen_random_uuid(), ?, ?, ?::date, 342.0000, ?::numeric,"
                                + " ?::numeric, ?::numeric, 'USER_LOGGED')",
                        DEMO,
                        CAR,
                        paid[0],
                        paid[1],
                        paid[2],
                        paid[3]);
            }
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, type, currency,"
                            + " opening_balance) VALUES (?, ?, 'Everyday Checking', 'CHECKING',"
                            + " 'USD', 1641.75)",
                    CHECKING,
                    DEMO);
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO bills (id, household_id, name, expected_amount, schedule,"
                            + " day_of_month, paid_from_account_id) VALUES"
                            + " (?, ?, 'Car loan', 342.0000, 'MONTHLY', 5, ?)",
                    CAR_BILL,
                    DEMO,
                    CHECKING);
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO bill_terms (id, household_id, bill_id, expected_amount,"
                            + " amount_varies) VALUES (gen_random_uuid(), ?, ?, 342.0000, false)",
                    DEMO,
                    CAR_BILL);
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO debt_terms (id, household_id, debt_id, apr, minimum_payment)"
                            + " VALUES (gen_random_uuid(), ?, ?, 6.400, 342.0000)",
                    DEMO,
                    CAR);
            UpgradeDatabase.update(
                    owner, "UPDATE debts SET bill_id = ? WHERE id = ?", CAR_BILL, CAR);
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount)"
                            + " VALUES (?, ?, ?, DATE '2026-08-05', -342.0000)",
                    CHARGE,
                    DEMO,
                    CHECKING);
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO bill_occurrences (id, household_id, bill_id, period, due_date,"
                            + " expected_amount, status, actual_amount, paid_date, transaction_id,"
                            + " status_source) VALUES (?, ?, ?, DATE '2026-08-01',"
                            + " DATE '2026-08-05', 342.0000, 'PAID', 342.0000, DATE '2026-08-05',"
                            + " ?, 'MANUAL')",
                    AUGUST,
                    DEMO,
                    CAR_BILL,
                    CHARGE);
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO debt_payments (id, household_id, debt_id, paid_date, amount,"
                            + " interest, principal, balance_after, provenance,"
                            + " bill_occurrence_id, plan_link_transaction_id) VALUES"
                            + " (gen_random_uuid(), ?, ?, DATE '2026-08-05', 342.0000, 0, 342.0000,"
                            + " 9736.0800, 'USER_LOGGED', ?, ?)",
                    DEMO,
                    CAR,
                    AUGUST,
                    CHARGE);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V92 database", e);
        }
    }

    /** The twentieth of August 2026. */
    @TestConfiguration
    static class August2026 {

        @Bean
        @Primary
        Clock august2026() {
            return Clock.fixed(Instant.parse("2026-08-20T12:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired private DataSource dataSource;
    @Autowired private DebtPaymentService payments;
    @Autowired private PlanLinkService planLinks;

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
    void every_payment_reads_unmarked_and_nothing_moves() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM flyway_schema_history WHERE version = '93'"
                                        + " AND success",
                                Long.class))
                .isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_payments WHERE marked_its_bill",
                                Long.class))
                .isZero();
        assertThat(payments.list(OWNER, CAR, 0, 10).totalElements()).isEqualTo(3);
        assertThat(payments.paidByItsBill(OWNER, CAR, LocalDate.of(2026, 6, 5)))
                .as("a payment logged by hand is not one its bill recorded: nothing is asked")
                .isEmpty();
    }

    @Test
    @Order(2)
    void a_payment_0_8_0_logged_with_its_bill_still_goes_when_the_bill_is_un_paid() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT marked_its_bill FROM debt_payments"
                                        + " WHERE bill_occurrence_id = ?",
                                Boolean.class,
                                AUGUST))
                .as("logged by the bill, not a payment the person logged that marked it")
                .isFalse();
        assertThat(payments.paidByItsBill(OWNER, CAR, LocalDate.of(2026, 8, 6)))
                .as("its bill paid the 5 August date: a hand payment for that date is asked about")
                .isPresent();

        planLinks.recordOccurrence(
                OWNER,
                CAR_BILL,
                LocalDate.of(2026, 8, 5),
                new StatusRecord(OccurrenceStatus.DUE, null, null, null, null, false),
                false);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_payments WHERE debt_id = ?",
                                Long.class,
                                CAR))
                .as("un-paying took back the payment the bill logged, and only that one")
                .isEqualTo(2);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE id = ?",
                                Long.class,
                                CHARGE))
                .as("the charge was only linked: it stays in checking")
                .isEqualTo(1);
    }
}
