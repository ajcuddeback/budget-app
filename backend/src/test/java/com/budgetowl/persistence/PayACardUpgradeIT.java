package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.bill.service.BillService;
import com.budgetowl.bill.service.BillView;
import com.budgetowl.bill.service.OccurrenceView;
import com.budgetowl.card.service.CardPaymentService;
import com.budgetowl.card.service.CardService;
import com.budgetowl.card.service.CardView;
import com.budgetowl.card.service.LumpSumView;
import com.budgetowl.card.service.NewLumpSum;
import com.budgetowl.debt.service.DebtPaymentService;
import com.budgetowl.debt.service.DebtPaymentView;
import com.budgetowl.debt.service.DebtService;
import com.budgetowl.debt.service.DebtView;
import com.budgetowl.transfer.service.TransferService;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An instance upgrading across {@code V51} (ADR-0058, docs/features/money-flow.md, "Pay a card",
 * #66): nothing moves until somebody pays a card through the new code.
 *
 * <p>The database is migrated to {@code V46} and given the demo household's Travel Card as an
 * instance from before this release stored it (opening -215.24, Corner Kitchen -41.20 and City
 * Transit -62.00, as {@code tools/ui/fixtures/demo-data.ts}), a payment of 100.00 into it from
 * Checking, a manually tracked debt linked to the card with the payment logged against it by hand,
 * and the bill that pays that debt, marked paid by hand. It is taken through {@code V50} by Flyway
 * and {@code V51} is applied by the application's own start-up.
 *
 * <p>Every figure asserted is arithmetic on that data, written here, not read back from the code
 * under test.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class PayACardUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID TRAVEL_CARD = UUID.fromString("00000000-0000-0000-0000-0000000000c3");
    private static final UUID DEBT = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID BILL = UUID.fromString("00000000-0000-0000-0000-0000000000f1");
    private static final UUID TRANSFER = UUID.fromString("00000000-0000-0000-0000-0000000000aa");

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "46");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, type, currency, opening_balance)"
                            + " VALUES (?, ?, 'Checking', 'CHECKING', 'USD', 1000.00)",
                    CHECKING,
                    DEMO);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, last_four, type, currency,"
                            + " opening_balance) VALUES (?, ?, 'Travel Card', '8820',"
                            + " 'CREDIT_CARD', 'USD', -215.24)",
                    TRAVEL_CARD,
                    DEMO);
            spend(owner, "2026-08-09", "-41.2000");
            spend(owner, "2026-08-05", "-62.0000");
            // A payment of 100.00 on 12 August, two legs of one transfer.
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount,"
                            + " transfer_group_id) VALUES (gen_random_uuid(), ?, ?,"
                            + " DATE '2026-08-12', -100.0000, ?)",
                    DEMO,
                    CHECKING,
                    TRANSFER);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount,"
                            + " transfer_group_id) VALUES (gen_random_uuid(), ?, ?,"
                            + " DATE '2026-08-12', 100.0000, ?)",
                    DEMO,
                    TRAVEL_CARD,
                    TRANSFER);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO bills (id, household_id, name, expected_amount, schedule,"
                            + " day_of_month) VALUES (?, ?, 'Card payment', 100.0000, 'MONTHLY',"
                            + " 15)",
                    BILL,
                    DEMO);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO bill_occurrences (id, household_id, bill_id, period, due_date,"
                            + " expected_amount, status, actual_amount, paid_date)"
                            + " VALUES (gen_random_uuid(), ?, ?, DATE '2026-08-01',"
                            + " DATE '2026-08-15', 100.0000, 'PAID', 100.0000,"
                            + " DATE '2026-08-12')",
                    DEMO,
                    BILL);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO debts (id, household_id, name, kind, type, currency, apr,"
                            + " minimum_payment, anchor_balance, anchor_date, balance_source,"
                            + " account_id, bill_id) VALUES (?, ?, 'Travel Card', 'CREDIT_CARD',"
                            + " 'CREDIT_CARD', 'USD', 22.900, 25.0000, 300.0000,"
                            + " DATE '2026-08-01', 'CONFIRMED', ?, ?)",
                    DEBT,
                    DEMO,
                    TRAVEL_CARD,
                    BILL);
            // 300.00 x 22.9 / 1200 = 5.725, to the cent half-even 5.72.
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO debt_payments (id, household_id, debt_id, paid_date, amount,"
                            + " interest, principal, balance_after, provenance)"
                            + " VALUES (gen_random_uuid(), ?, ?, DATE '2026-08-12', 100.00, 5.72,"
                            + " 94.28, 205.72, 'USER_LOGGED')",
                    DEMO,
                    DEBT);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V46 database", e);
        }
        // The release before Pay a card: V47 to V50 as it shipped them.
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "50");
    }

    private static void spend(Connection owner, String on, String amount) throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO transactions (id, household_id, account_id, date, amount)"
                        + " VALUES (gen_random_uuid(), ?, ?, ?::date, ?::numeric)",
                DEMO,
                TRAVEL_CARD,
                on,
                amount);
    }

    /** The twentieth of August 2026, so the payment's month is the one the data is in. */
    @TestConfiguration
    static class August2026 {

        @Bean
        @Primary
        Clock august2026() {
            return Clock.fixed(Instant.parse("2026-08-20T12:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired private DataSource dataSource;
    @Autowired private CardService cards;
    @Autowired private CardPaymentService cardPayments;
    @Autowired private TransferService transfers;
    @Autowired private DebtService debts;
    @Autowired private DebtPaymentService debtPayments;
    @Autowired private BillService bills;

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }

    @Test
    void the_card_owes_what_it_did_and_its_existing_payment_is_a_payment_of_no_group() {
        CardView card = cards.card(OWNER, TRAVEL_CARD);

        // -215.24 - 41.20 - 62.00 + 100.00 = -218.44
        assertThat(card.owed().amount()).isEqualByComparingTo("218.44");
        assertThat(card.unpaidCount()).isEqualTo(2);
        assertThat(card.unpaidTotal().amount()).isEqualByComparingTo("103.20");
        assertThat(card.payments()).hasSize(1);
        assertThat(card.payments().getFirst().groupId()).isNull();
        assertThat(card.payments().getFirst().amount().amount()).isEqualByComparingTo("100.00");
        assertThat(card.debtId()).as("not added to the plan").isNull();
        // What arrived by transfer in August (the clock's month) and July.
        assertThat(card.paidThisMonth().amount()).isEqualByComparingTo("100.00");
        assertThat(card.paidLastMonth().amount()).isEqualByComparingTo("0");
        assertThat(card.minimumPayment().amount())
                .as("the linked debt's minimum, through its terms")
                .isEqualByComparingTo("25.00");
        assertThat(card.nextDueDate()).as("no due day was ever set").isNull();
    }

    @Test
    void the_debt_keeps_its_balance_and_its_hand_logged_payment_is_not_from_a_card_payment() {
        DebtView debt =
                debts.list(OWNER, false).debts().stream()
                        .filter(candidate -> candidate.id().equals(DEBT))
                        .findFirst()
                        .orElseThrow();
        List<DebtPaymentView> history = debtPayments.list(OWNER, DEBT, 0, 50).content();

        assertThat(debt.balance().amount()).isEqualByComparingTo("205.72");
        assertThat(history).hasSize(1);
        assertThat(history.getFirst().amount().amount()).isEqualByComparingTo("100.00");
        assertThat(history.getFirst().fromCardPayment()).isNull();
    }

    @Test
    void the_bill_keeps_the_status_somebody_gave_it_and_no_card_payment_is_on_it() {
        BillView bill =
                bills.list(OWNER, YearMonth.of(2026, 8), false).bills().stream()
                        .filter(candidate -> candidate.id().equals(BILL))
                        .findFirst()
                        .orElseThrow();
        OccurrenceView occurrence = bill.occurrences().getFirst();

        assertThat(occurrence.status().name()).isEqualTo("PAID");
        assertThat(occurrence.statusSource().name()).isEqualTo("MANUAL");
        assertThat(occurrence.actualAmount().amount()).isEqualByComparingTo("100.00");
        assertThat(occurrence.paidByCardPayment()).isNull();
    }

    @Test
    void the_new_table_is_empty_and_no_existing_row_points_at_a_card_payment() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM card_payment_groups", Long.class))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions"
                                        + " WHERE card_payment_group_id IS NOT NULL",
                                Long.class))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM debt_payments"
                                        + " WHERE card_payment_transfer_group_id IS NOT NULL",
                                Long.class))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bill_occurrences"
                                        + " WHERE card_payment_transfer_group_id IS NOT NULL",
                                Long.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM debt_payments", Long.class))
                .isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM transactions", Long.class))
                .isEqualTo(4L);
    }

    /** Rolled back, so the cases above read the seeded rows. */
    @Test
    @Transactional
    void a_card_paid_after_the_upgrade_logs_its_debt_payment_and_undo_leaves_the_data_as_it_was() {
        LumpSumView paid =
                cardPayments.pay(
                        OWNER,
                        new NewLumpSum(
                                CHECKING,
                                LocalDate.of(2026, 8, 20),
                                null,
                                List.of(new NewLumpSum.Line(TRAVEL_CARD, "50.00"))));

        LumpSumView.Paid one = paid.payments().getFirst();
        assertThat(paid.groupId()).isNull();
        assertThat(one.debtPaymentId()).isNotNull();
        assertThat(one.billPaid())
                .as("the August occurrence was marked by hand and stays that way")
                .isNull();
        // 205.72 x 22.9 / 1200 = 3.9258..., but August's interest is already booked by the 12th.
        assertThat(
                        debts.list(OWNER, false).debts().stream()
                                .filter(candidate -> candidate.id().equals(DEBT))
                                .findFirst()
                                .orElseThrow()
                                .balance()
                                .amount())
                .isEqualByComparingTo("155.72");

        transfers.delete(OWNER, one.transferGroupId());

        assertThat(debtPayments.list(OWNER, DEBT, 0, 50).content()).hasSize(1);
        assertThat(cards.card(OWNER, TRAVEL_CARD).owed().amount()).isEqualByComparingTo("218.44");
    }
}
