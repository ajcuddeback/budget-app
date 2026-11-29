package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.bill.domain.OccurrenceStatus;
import com.budgetowl.bill.service.BillService;
import com.budgetowl.bill.service.OccurrenceView;
import com.budgetowl.bill.service.StatusRecord;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.envelope.service.EnvelopeEntryView;
import com.budgetowl.envelope.service.EnvelopeService;
import com.budgetowl.transaction.service.TransactionService;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An instance upgrading across {@code V22} keeps every envelope and bill figure it had, and every
 * link it had is still a link — never a transaction the plan item would now delete (ADR-0045).
 *
 * <p>The database is migrated to {@code V21} and given the demo household's August as an instance
 * from before {@code V22} stored it (`tools/ui/fixtures/demo-data.ts`): Everyday Checking, a
 * Groceries envelope with one typed entry and one attached transaction, and Metro Power paid with
 * the charge a check-in linked. The application then starts and Flyway applies {@code V22}.
 */
@SpringBootTest
class PlanLinksUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("budgetowl")
                    .withUsername("budgetowl")
                    .withPassword("test-only-not-a-secret");

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID GROCERIES = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID SHOP = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    private static final UUID POWER_CHARGE =
            UUID.fromString("00000000-0000-0000-0000-0000000000e2");
    private static final UUID POWER = UUID.fromString("00000000-0000-0000-0000-0000000000f1");
    private static final LocalDate POWER_DUE = LocalDate.of(2026, 8, 15);

    static {
        POSTGRES.start();
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .target("21")
                .load()
                .migrate();
        seedAsVersion21StoredIt();
    }

    @Autowired private EnvelopeService envelopes;

    @Autowired private BillService bills;

    @Autowired private TransactionService transactions;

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
    void noExistingLinkIsMarkedAsRecordedByItsPlanItem() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM envelope_entries WHERE recorded_transaction",
                                Long.class))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bill_occurrences WHERE recorded_transaction",
                                Long.class))
                .isZero();
    }

    @Test
    void theEnvelopeAndTheBillReadAsTheyDidAndNowSayWhichAccountPaid() {
        assertThat(envelopes.get(OWNER, GROCERIES).spent().amount()).isEqualByComparingTo("178.55");
        List<EnvelopeEntryView> log = envelopes.log(OWNER, GROCERIES, 0, 50).entries();
        EnvelopeEntryView attached = entryFor(log, SHOP);
        assertThat(attached.paidFromAccountName()).isEqualTo("Everyday Checking");
        assertThat(attached.recordedTransaction()).isFalse();

        OccurrenceView power = powerOccurrence();
        assertThat(power.status()).isEqualTo(OccurrenceStatus.PAID);
        assertThat(power.actualAmount().amount()).isEqualByComparingTo("128.30");
        assertThat(power.transactionId()).isEqualTo(POWER_CHARGE);
        assertThat(power.paidFromAccountName()).isEqualTo("Everyday Checking");
        assertThat(power.recordedTransaction()).isFalse();
    }

    /** Rolled back, so the other cases read the seeded rows. */
    @Test
    @Transactional
    void undoingAnExistingLinkDeletesNoTransaction() {
        bills.forget(OWNER, POWER, POWER_DUE);
        envelopes.deleteEntry(OWNER, GROCERIES, entryFor(log(), SHOP).id());

        assertThat(transactions.get(OWNER, POWER_CHARGE).amount().amount())
                .isEqualByComparingTo("-128.30");
        assertThat(transactions.get(OWNER, SHOP).amount().amount()).isEqualByComparingTo("-86.40");
    }

    /** Rolled back, so the other cases read the seeded rows. */
    @ParameterizedTest
    @EnumSource(
            value = OccurrenceStatus.class,
            names = {"DUE", "SKIPPED"})
    @Transactional
    void markingAnExistingLinkDueOrSkippedDeletesNoTransaction(OccurrenceStatus status) {
        bills.record(OWNER, POWER, POWER_DUE, new StatusRecord(status, null, null, null, null));

        assertThat(powerOccurrence().transactionId()).isNull();
        assertThat(transactions.get(OWNER, POWER_CHARGE).amount().amount())
                .isEqualByComparingTo("-128.30");
    }

    /** A payment linked to a charge it did not record cannot move it to an account. */
    @Test
    @Transactional
    void payingAnExistingLinkFromAnAccountIsRefusedAndLeavesTheLink() {
        assertThatThrownBy(
                        () ->
                                bills.record(
                                        OWNER,
                                        POWER,
                                        POWER_DUE,
                                        new StatusRecord(
                                                OccurrenceStatus.PAID, null, null, null, CHECKING)))
                .isInstanceOfSatisfying(
                        ConflictException.class,
                        refused ->
                                assertThat(refused.errorCode())
                                        .isEqualTo(ErrorCode.BILL_PAYMENT_LINKED));

        assertThat(powerOccurrence().transactionId()).isEqualTo(POWER_CHARGE);
        assertThat(transactions.get(OWNER, POWER_CHARGE).amount().amount())
                .isEqualByComparingTo("-128.30");
        assertThat(
                        new JdbcTemplate(dataSource)
                                .queryForObject("SELECT count(*) FROM transactions", Long.class))
                .as("no second transaction was written")
                .isEqualTo(2L);
    }

    /** What a phone from before {@code V22} sends: a payment re-stated with no account. */
    @Test
    @Transactional
    void anOlderClientRestatingThePaymentKeepsItsLink() {
        bills.record(
                OWNER,
                POWER,
                POWER_DUE,
                new StatusRecord(OccurrenceStatus.PAID, "130.00", POWER_DUE, null, null));

        OccurrenceView power = powerOccurrence();
        assertThat(power.actualAmount().amount()).isEqualByComparingTo("130.00");
        assertThat(power.transactionId()).isEqualTo(POWER_CHARGE);
        assertThat(transactions.get(OWNER, POWER_CHARGE).amount().amount())
                .as("a transaction the payment did not record is not rewritten by it")
                .isEqualByComparingTo("-128.30");
    }

    /** Deleting an attached transaction leaves the entry and its amount, as it always has. */
    @Test
    @Transactional
    void deletingAnAttachedTransactionStillLeavesTheEntry() {
        transactions.delete(OWNER, SHOP);

        assertThat(envelopes.get(OWNER, GROCERIES).spent().amount()).isEqualByComparingTo("178.55");
    }

    private List<EnvelopeEntryView> log() {
        return envelopes.log(OWNER, GROCERIES, 0, 50).entries();
    }

    private static EnvelopeEntryView entryFor(List<EnvelopeEntryView> log, UUID transactionId) {
        return log.stream()
                .filter(entry -> transactionId.equals(entry.transactionId()))
                .findFirst()
                .orElseThrow();
    }

    private OccurrenceView powerOccurrence() {
        return bills.list(OWNER, YearMonth.of(2026, 8), true).bills().stream()
                .filter(bill -> bill.id().equals(POWER))
                .findFirst()
                .orElseThrow()
                .occurrences()
                .stream()
                .filter(occurrence -> occurrence.dueDate().equals(POWER_DUE))
                .findFirst()
                .orElseThrow();
    }

    /** Plain SQL against the V21 schema: no application code from after it touches these rows. */
    private static void seedAsVersion21StoredIt() {
        try (Connection owner =
                DriverManager.getConnection(
                        POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())) {
            owner.setAutoCommit(false);
            insert(
                    owner,
                    "INSERT INTO users (id, email, display_name) VALUES (?, ?, 'Ada')",
                    OWNER,
                    "ada@example.com");
            insert(
                    owner,
                    "INSERT INTO households (id, name, base_currency) VALUES (?, 'Demo', 'USD')",
                    HOUSEHOLD);
            insert(
                    owner,
                    "INSERT INTO household_members (id, household_id, user_id, role)"
                            + " VALUES (gen_random_uuid(), ?, ?, 'OWNER')",
                    HOUSEHOLD,
                    OWNER);
            insert(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, type, currency,"
                            + " opening_balance) VALUES (?, ?, 'Everyday Checking', 'CHECKING',"
                            + " 'USD', 1641.75)",
                    CHECKING,
                    HOUSEHOLD);
            insert(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount)"
                            + " VALUES (?, ?, ?, DATE '2026-08-03', -86.4000)",
                    SHOP,
                    HOUSEHOLD,
                    CHECKING);
            insert(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount)"
                            + " VALUES (?, ?, ?, DATE '2026-08-15', -128.3000)",
                    POWER_CHARGE,
                    HOUSEHOLD,
                    CHECKING);
            insert(
                    owner,
                    "INSERT INTO envelopes (id, household_id, name, period, amount)"
                            + " VALUES (?, ?, 'Groceries', DATE '2026-08-01', 400.0000)",
                    GROCERIES,
                    HOUSEHOLD);
            insert(
                    owner,
                    "INSERT INTO envelope_entries (id, household_id, envelope_id, date, amount,"
                            + " source, transaction_id) VALUES (gen_random_uuid(), ?, ?,"
                            + " DATE '2026-08-03', 86.4000, 'SYNCED', ?)",
                    HOUSEHOLD,
                    GROCERIES,
                    SHOP);
            insert(
                    owner,
                    "INSERT INTO envelope_entries (id, household_id, envelope_id, date, amount)"
                            + " VALUES (gen_random_uuid(), ?, ?, DATE '2026-08-06', 92.1500)",
                    HOUSEHOLD,
                    GROCERIES);
            insert(
                    owner,
                    "INSERT INTO bills (id, household_id, name, expected_amount, schedule,"
                            + " day_of_month) VALUES (?, ?, 'Metro Power', 120.0000, 'MONTHLY',"
                            + " 15)",
                    POWER,
                    HOUSEHOLD);
            insert(
                    owner,
                    "INSERT INTO bill_occurrences (id, household_id, bill_id, period, due_date,"
                            + " expected_amount, status, actual_amount, paid_date, transaction_id)"
                            + " VALUES (gen_random_uuid(), ?, ?, DATE '2026-08-01',"
                            + " DATE '2026-08-15', 120.0000, 'PAID', 128.3000,"
                            + " DATE '2026-08-15', ?)",
                    HOUSEHOLD,
                    POWER,
                    POWER_CHARGE);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V21 database", e);
        }
    }

    private static void insert(Connection connection, String sql, Object... values)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                statement.setObject(i + 1, values[i]);
            }
            statement.executeUpdate();
        }
    }
}
