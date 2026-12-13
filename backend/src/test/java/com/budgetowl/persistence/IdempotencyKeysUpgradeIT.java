package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.account.service.AccountService;
import com.budgetowl.idempotency.service.IdempotencyKey;
import com.budgetowl.idempotency.service.IdempotencyService;
import com.budgetowl.idempotency.service.IdempotencyService.Proceed;
import com.budgetowl.idempotency.service.IdempotencyService.Replay;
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
 * An existing install upgrading across {@code V60} (ADR-0063, #55): the migration adds one table
 * and touches nothing else, so every account and transaction keeps what it meant, and a key can
 * then be claimed and replayed against that very data.
 *
 * <p>The database is migrated to {@code V59}, given a household shaped like the demo one (an owner,
 * two accounts and a few transactions), and then upgraded by the application's own start-up.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class IdempotencyKeysUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID SAVINGS = UUID.fromString("00000000-0000-0000-0000-0000000000c2");

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "59");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            account(owner, CHECKING, "Checking", "CHECKING", "1250.00");
            account(owner, SAVINGS, "Savings", "SAVINGS", "5000.00");
            transaction(owner, CHECKING, "2026-08-01", "-41.2000");
            transaction(owner, CHECKING, "2026-08-03", "2400.0000");
            transaction(owner, SAVINGS, "2026-08-04", "100.0000");
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V59 database", e);
        }
    }

    private static void account(Connection owner, UUID id, String name, String type, String opening)
            throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO accounts (id, household_id, name, type, currency, opening_balance)"
                        + " VALUES (?, ?, ?, ?, 'USD', ?::numeric)",
                id,
                DEMO,
                name,
                type,
                opening);
    }

    private static void transaction(Connection owner, UUID account, String date, String amount)
            throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO transactions (id, household_id, account_id, date, amount)"
                        + " VALUES (gen_random_uuid(), ?, ?, ?::date, ?::numeric)",
                DEMO,
                account,
                date,
                amount);
    }

    @Autowired private DataSource dataSource;
    @Autowired private IdempotencyService idempotency;
    @Autowired private AccountService accounts;

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }

    @Test
    void the_table_arrives_empty_and_every_existing_row_is_exactly_as_it_was() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM idempotency_keys", Long.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM accounts", Long.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM transactions", Long.class))
                .isEqualTo(3);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT sum(amount) FROM transactions WHERE account_id = ?",
                                java.math.BigDecimal.class,
                                CHECKING))
                .isEqualByComparingTo("2358.80");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM flyway_schema_history WHERE version = '60'"
                                        + " AND success",
                                Long.class))
                .isEqualTo(1);
    }

    @Test
    void a_key_can_be_claimed_and_replayed_against_the_upgraded_data() {
        IdempotencyKey key = new IdempotencyKey("upgrade-check-0001");
        String fingerprint = "b".repeat(64);

        var first = idempotency.begin(OWNER, key, fingerprint);
        assertThat(first).isInstanceOf(Proceed.class);
        idempotency.complete(((Proceed) first).claim(), 201, "{\"ok\":true}");

        var again = idempotency.begin(OWNER, key, fingerprint);
        assertThat(again).isEqualTo(new Replay(201, "{\"ok\":true}"));
        assertThat(accounts.list(OWNER, false, 0, 50).accounts()).hasSize(2);
    }

    @Test
    void the_constraints_hold_in_the_database() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        String insert =
                "INSERT INTO idempotency_keys (id, household_id, user_id, idem_key,"
                        + " request_fingerprint, response_status, response_body, created_at)"
                        + " VALUES (gen_random_uuid(), ?, ?, ?, ?, ?, ?, now())";

        // The key's shape, the fingerprint's shape, a response that is both or neither, and a
        // success status only.
        assertThatThrownBy(
                        () -> jdbc.update(insert, DEMO, OWNER, "short", "c".repeat(64), 201, "{}"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        insert,
                                        DEMO,
                                        OWNER,
                                        "shape-check-0001",
                                        "nothex",
                                        201,
                                        "{}"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        insert,
                                        DEMO,
                                        OWNER,
                                        "shape-check-0002",
                                        "c".repeat(64),
                                        201,
                                        null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        insert,
                                        DEMO,
                                        OWNER,
                                        "shape-check-0003",
                                        "c".repeat(64),
                                        500,
                                        "{}"))
                .isInstanceOf(DataIntegrityViolationException.class);
        // One row per household, user and key.
        jdbc.update(insert, DEMO, OWNER, "unique-check-0001", "c".repeat(64), 201, "{}");
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        insert,
                                        DEMO,
                                        OWNER,
                                        "unique-check-0001",
                                        "d".repeat(64),
                                        201,
                                        "{}"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
