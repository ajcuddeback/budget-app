package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.account.service.AccountService;
import com.budgetowl.card.service.CardService;
import com.budgetowl.card.service.CardView;
import com.budgetowl.debt.service.DebtService;
import com.budgetowl.debt.service.DebtView;
import com.budgetowl.transaction.service.NewTransaction;
import com.budgetowl.transaction.service.TransactionService;
import com.budgetowl.transaction.service.TransactionView;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An instance upgrading across {@code V25} sees its card exactly as before: the same balance, no
 * item it already had shown as unpaid, and its debts reading their own balances. Spending recorded
 * after the upgrade is a card item.
 *
 * <p>The database is migrated to {@code V24} (debt types) and given the demo household's Travel
 * Card as an instance from before {@code V25} stored it (`tools/ui/fixtures/demo-data.ts`: opening
 * -215.24, Corner Kitchen -41.20 and City Transit -62.00, so -318.44) and a debt linked to it, as
 * slice 10 allowed. The application then starts and Flyway applies {@code V25}.
 */
@SpringBootTest
class CardItemsUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("budgetowl")
                    .withUsername("budgetowl")
                    .withPassword("test-only-not-a-secret");

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID TRAVEL_CARD = UUID.fromString("00000000-0000-0000-0000-0000000000c3");
    private static final UUID KITCHEN = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    private static final UUID TRANSIT = UUID.fromString("00000000-0000-0000-0000-0000000000e2");
    private static final UUID DEBT = UUID.fromString("00000000-0000-0000-0000-0000000000d1");

    static {
        POSTGRES.start();
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .target("24")
                .load()
                .migrate();
        seedAsVersion24StoredIt();
    }

    @Autowired private CardService cards;

    @Autowired private AccountService accounts;

    @Autowired private TransactionService transactions;

    @Autowired private DebtService debts;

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
    void theCardOwesWhatItDidAndShowsNoItemItAlreadyHadAsUnpaid() {
        CardView card = cards.card(OWNER, TRAVEL_CARD);

        assertThat(accounts.get(OWNER, TRAVEL_CARD).balance().amount())
                .isEqualByComparingTo("-318.44");
        assertThat(card.owed().amount()).isEqualByComparingTo("318.44");
        assertThat(card.unpaidCount()).isZero();
        assertThat(card.unpaidTotal().amount()).isEqualByComparingTo("0");
        assertThat(card.creditLimit()).isNull();
        assertThat(card.debtId())
                .as("a debt linked before is not a card added to the plan")
                .isNull();
        TransactionView kitchen = transactions.get(OWNER, KITCHEN);
        assertThat(kitchen.cardItem()).as("neither unpaid nor paid").isNull();
        assertThat(kitchen.cardCharge()).isNull();
    }

    @Test
    void everyExistingAccountCountsItsItemsFromTheUpgradeAndNoRowIsAllocated() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM accounts WHERE card_items_since IS NULL",
                                Long.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM card_item_payments", Long.class))
                .isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE card_charge IS NOT NULL",
                                Long.class))
                .isZero();
    }

    @Test
    void aDebtLinkedToTheCardBeforeKeepsItsOwnBalance() {
        DebtView debt =
                debts.list(OWNER, false).debts().stream()
                        .filter(candidate -> candidate.id().equals(DEBT))
                        .findFirst()
                        .orElseThrow();

        assertThat(debt.balanceFromAccount()).isFalse();
        assertThat(debt.balance().amount()).isEqualByComparingTo("300.00");
    }

    /** Rolled back, so the other cases read the seeded rows. */
    @Test
    @Transactional
    void spendingRecordedAfterTheUpgradeIsAnUnpaidItem() {
        TransactionView lunch =
                transactions.create(
                        OWNER,
                        new NewTransaction(
                                TRAVEL_CARD,
                                LocalDate.of(2026, 8, 20),
                                "-12.40",
                                "Corner Kitchen",
                                null,
                                null,
                                null));

        assertThat(lunch.cardItem()).isNotNull();
        assertThat(lunch.cardItem().paid()).isFalse();
        assertThat(cards.card(OWNER, TRAVEL_CARD).unpaidCount()).isEqualTo(1);
    }

    /** Plain SQL against the V24 schema: no application code from after it touches these rows. */
    private static void seedAsVersion24StoredIt() {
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
                    "INSERT INTO accounts (id, household_id, name, last_four, type, currency,"
                            + " opening_balance) VALUES (?, ?, 'Travel Card', '8820',"
                            + " 'CREDIT_CARD', 'USD', -215.24)",
                    TRAVEL_CARD,
                    HOUSEHOLD);
            insert(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount)"
                            + " VALUES (?, ?, ?, DATE '2026-08-09', -41.2000)",
                    KITCHEN,
                    HOUSEHOLD,
                    TRAVEL_CARD);
            insert(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount)"
                            + " VALUES (?, ?, ?, DATE '2026-08-05', -62.0000)",
                    TRANSIT,
                    HOUSEHOLD,
                    TRAVEL_CARD);
            insert(
                    owner,
                    "INSERT INTO debts (id, household_id, name, kind, type, currency, apr,"
                            + " minimum_payment, anchor_balance, anchor_date, balance_source,"
                            + " account_id) VALUES (?, ?, 'Travel Card', 'CREDIT_CARD',"
                            + " 'CREDIT_CARD', 'USD', 22.900, 25.0000, 300.0000, CURRENT_DATE,"
                            + " 'CONFIRMED', ?)",
                    DEBT,
                    HOUSEHOLD,
                    TRAVEL_CARD);
            owner.commit();
        } catch (SQLException failed) {
            throw new IllegalStateException("could not seed the V24 database", failed);
        }
    }

    private static void insert(Connection connection, String sql, Object... values)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < values.length; index++) {
                statement.setObject(index + 1, values[index]);
            }
            statement.executeUpdate();
        }
    }
}
