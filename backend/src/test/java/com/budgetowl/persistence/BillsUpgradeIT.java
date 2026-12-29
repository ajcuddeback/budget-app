package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.bill.service.BillService;
import com.budgetowl.bill.service.BillView;
import com.budgetowl.bill.service.BillsForPeriod;
import com.budgetowl.bill.service.OccurrenceView;
import com.budgetowl.period.service.PeriodSummary;
import com.budgetowl.period.service.PeriodSummaryService;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An instance upgrading from {@code V25} keeps every bill reading as it did.
 *
 * <p>The database is migrated to {@code V25} and given the demo household's bills as that release
 * stored them ({@code tools/ui/fixtures/demo-data.ts}: rent paid, a weekly cleaner with two of four
 * paid, a phone bill paid over its plan, council tax overdue, the car payment, an irregular vet
 * bill, yearly car insurance and a retired gym), so August 2026's bills come to 2,301.10. It also
 * has two fortnightly bills: a dog walker counted from January, due on 3, 17 and 31 August (90.00
 * more), and childcare whose first payment is weeks away, with a payment recorded on a date the old
 * projection put a fortnight before it. The application then starts and Flyway applies the rest.
 */
@SpringBootTest
class BillsUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("budgetowl")
                    .withUsername("budgetowl")
                    .withPassword("test-only-not-a-secret");

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CAR_PAYMENT = UUID.fromString("00000000-0000-0000-0000-0000000000f6");

    private static final UUID CHILDCARE = UUID.fromString("00000000-0000-0000-0000-0000000000f1");
    private static final UUID DOG_WALKER = UUID.fromString("00000000-0000-0000-0000-0000000000f2");

    private static final YearMonth AUGUST = YearMonth.of(2026, 8);

    /** A Thursday three weeks or more ahead: the childcare bill's first payment. */
    private static LocalDate firstPayment() {
        return LocalDate.now().plusDays(21).with(TemporalAdjusters.nextOrSame(DayOfWeek.THURSDAY));
    }

    /** Two weeks before it: a date the old projection put the bill on, paid by the household. */
    private static LocalDate paidEarly() {
        return firstPayment().minusWeeks(2);
    }

    static {
        POSTGRES.start();
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .target("25")
                .load()
                .migrate();
        seedAsVersion25StoredIt();
    }

    @Autowired private BillService bills;

    @Autowired private PeriodSummaryService summaries;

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
    void the_demo_households_august_is_what_it_was() {
        BillsForPeriod august = bills.list(OWNER, AUGUST, false);

        assertThat(august.total().amount()).isEqualByComparingTo("2391.10");
        assertThat(august.outstanding().amount()).isEqualByComparingTo("698.00");
        assertThat(august.bills())
                .filteredOn(bill -> !bill.id().equals(CHILDCARE))
                .allMatch(bill -> bill.startDate() == null);
        assertThat(
                        august.bills().stream()
                                .flatMap(bill -> bill.occurrences().stream())
                                .map(OccurrenceView::dueDate)
                                .map(LocalDate::toString)
                                .sorted())
                .containsExactly(
                        "2026-08-01",
                        "2026-08-03",
                        "2026-08-05",
                        "2026-08-07",
                        "2026-08-10",
                        "2026-08-14",
                        "2026-08-14",
                        "2026-08-17",
                        "2026-08-21",
                        "2026-08-28",
                        "2026-08-31");

        PeriodSummary summary = summaries.summarise(OWNER, AUGUST);
        assertThat(summary.bills().amount()).isEqualByComparingTo("2391.10");
        assertThat(summary.left().amount()).isEqualByComparingTo("-2391.10");
    }

    @Test
    void only_a_fortnightly_bill_counting_from_the_future_takes_a_start_date() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForList(
                                "SELECT name || ' ' || coalesce(start_date::text, '-') FROM bills"
                                        + " WHERE start_date IS NOT NULL",
                                String.class))
                .containsExactly("Childcare " + firstPayment());
        assertThat(
                        jdbc.queryForObject(
                                "SELECT start_date FROM bills WHERE id = ?",
                                LocalDate.class,
                                DOG_WALKER))
                .isNull();
    }

    @Test
    void no_bill_is_paid_from_an_account_until_the_household_says_so() {
        BillsForPeriod august = bills.list(OWNER, AUGUST, true);

        assertThat(august.bills()).allMatch(bill -> bill.paidFrom() == null);
        assertThat(august.byAccount()).isEmpty();
        assertThat(august.bills()).allMatch(bill -> bill.payAtUrl() == null);
    }

    @Test
    void the_payment_recorded_before_it_is_kept_and_marked() {
        BillView childcare =
                bills.list(OWNER, YearMonth.from(paidEarly()), false).bills().stream()
                        .filter(bill -> bill.id().equals(CHILDCARE))
                        .findFirst()
                        .orElseThrow();

        List<OccurrenceView> early =
                childcare.occurrences().stream()
                        .filter(occurrence -> occurrence.dueDate().equals(paidEarly()))
                        .toList();
        assertThat(early).hasSize(1);
        assertThat(early.getFirst().beforeStart()).isTrue();
        assertThat(early.getFirst().actualAmount().amount()).isEqualByComparingTo("90.00");
        assertThat(childcare.occurrences())
                .filteredOn(occurrence -> occurrence.dueDate().isBefore(firstPayment()))
                .as("nothing else before the first payment")
                .hasSize(1);
    }

    /** Plain SQL against the V25 schema: no application code from after it touches these rows. */
    private static void seedAsVersion25StoredIt() {
        try (Connection owner =
                DriverManager.getConnection(
                        POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())) {
            owner.setAutoCommit(false);
            household(owner, OWNER, "ada@example.com", HOUSEHOLD);

            UUID rent = bill(owner, HOUSEHOLD, "Rent", "1450", "'MONTHLY', 1, NULL, NULL, NULL");
            UUID cleaner = bill(owner, HOUSEHOLD, "Cleaner", "40", "'WEEKLY', NULL, NULL, 5, NULL");
            UUID phone =
                    insertBill(
                            owner,
                            UUID.randomUUID(),
                            HOUSEHOLD,
                            "Phone",
                            "120",
                            "'MONTHLY', 14, NULL, NULL, NULL",
                            "true, 22");
            bill(owner, HOUSEHOLD, "Council tax", "186", "'MONTHLY', 10, NULL, NULL, NULL");
            bill(owner, HOUSEHOLD, "Vet", "0", "'IRREGULAR', NULL, NULL, NULL, NULL");
            insertBill(
                    owner,
                    CAR_PAYMENT,
                    HOUSEHOLD,
                    "Car payment",
                    "342",
                    "'MONTHLY', 5, NULL, NULL, NULL",
                    "false, NULL");
            bill(owner, HOUSEHOLD, "Car insurance", "480", "'YEARLY', 30, 4, NULL, NULL");
            UUID gym = bill(owner, HOUSEHOLD, "Old gym", "35", "'MONTHLY', 5, NULL, NULL, NULL");
            sql(owner, "UPDATE bills SET active = false WHERE id = ?", gym);

            paid(owner, HOUSEHOLD, rent, LocalDate.of(2026, 8, 1), "1450", "1450");
            paid(owner, HOUSEHOLD, cleaner, LocalDate.of(2026, 8, 7), "40", "40");
            paid(owner, HOUSEHOLD, cleaner, LocalDate.of(2026, 8, 14), "40", "40");
            paid(owner, HOUSEHOLD, phone, LocalDate.of(2026, 8, 14), "120", "163.10");

            insertBill(
                    owner,
                    CHILDCARE,
                    HOUSEHOLD,
                    "Childcare",
                    "90",
                    "'FORTNIGHTLY', NULL, NULL, 4, DATE '" + firstPayment() + "'",
                    "false, NULL");
            insertBill(
                    owner,
                    DOG_WALKER,
                    HOUSEHOLD,
                    "Dog walker",
                    "30",
                    "'FORTNIGHTLY', NULL, NULL, 1, DATE '2026-01-05'",
                    "false, NULL");
            paid(owner, HOUSEHOLD, CHILDCARE, paidEarly(), "90", "90");
            owner.commit();
        } catch (SQLException failed) {
            throw new IllegalStateException("could not seed the V25 database", failed);
        }
    }

    private static void household(Connection owner, UUID user, String email, UUID household)
            throws SQLException {
        sql(owner, "INSERT INTO users (id, email, display_name) VALUES (?, ?, 'Ada')", user, email);
        sql(
                owner,
                "INSERT INTO households (id, name, base_currency) VALUES (?, 'Demo', 'USD')",
                household);
        sql(
                owner,
                "INSERT INTO household_members (id, household_id, user_id, role)"
                        + " VALUES (gen_random_uuid(), ?, ?, 'OWNER')",
                household,
                user);
    }

    private static UUID bill(
            Connection owner, UUID household, String name, String amount, String schedule)
            throws SQLException {
        return insertBill(
                owner, UUID.randomUUID(), household, name, amount, schedule, "false, NULL");
    }

    /**
     * @param schedule {@code schedule, day_of_month, schedule_month, day_of_week, anchor_date}
     * @param varies {@code amount_varies, tolerance}
     */
    private static UUID insertBill(
            Connection owner,
            UUID id,
            UUID household,
            String name,
            String amount,
            String schedule,
            String varies)
            throws SQLException {
        sql(
                owner,
                "INSERT INTO bills (id, household_id, name, expected_amount, schedule, day_of_month,"
                        + " schedule_month, day_of_week, anchor_date, amount_varies, tolerance)"
                        + " VALUES (?, ?, ?, "
                        + amount
                        + ", "
                        + schedule
                        + ", "
                        + varies
                        + ")",
                id,
                household,
                name);
        return id;
    }

    private static void paid(
            Connection owner,
            UUID household,
            UUID bill,
            LocalDate due,
            String expected,
            String actual)
            throws SQLException {
        sql(
                owner,
                "INSERT INTO bill_occurrences (id, household_id, bill_id, period, due_date,"
                        + " expected_amount, status, actual_amount, paid_date)"
                        + " VALUES (gen_random_uuid(), ?, ?, ?, ?, "
                        + expected
                        + ", 'PAID', "
                        + actual
                        + ", ?)",
                household,
                bill,
                due.withDayOfMonth(1),
                due,
                due);
    }

    private static void sql(Connection connection, String sql, Object... values)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < values.length; index++) {
                statement.setObject(index + 1, values[index]);
            }
            statement.executeUpdate();
        }
    }
}
