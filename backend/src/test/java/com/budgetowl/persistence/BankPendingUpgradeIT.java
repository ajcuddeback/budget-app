package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.household.persistence.MemberBankRowsSeen;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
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
 * An instance upgrading across {@code V97} (#184: pending rows, left-out counts, New rows). What an
 * existing install sees: an empty pending set the next sync fills, no left-out rows yet, and
 * <b>nothing already in the ledger marked New</b>; no balance moves.
 *
 * <p>The database is migrated to {@code V96} and given demo-shaped data (Checking and the Travel
 * Card, as {@code tools/ui/fixtures/demo-data.ts}): a linked card with rows a sync wrote a week
 * ago, and a member who joined a month ago. Without the backfill those rows would read as New.
 * {@code V97} is applied by the application's own start-up.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class BankPendingUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = UpgradeDatabase.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID CARD = UUID.fromString("00000000-0000-0000-0000-0000000000c2");
    private static final UUID CONNECTION = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID LINK = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    private static final UUID SYNCED = UUID.fromString("00000000-0000-0000-0000-0000000000f1");

    static {
        POSTGRES.start();
        UpgradeDatabase.migrate(POSTGRES, "96");
        try (Connection owner = UpgradeDatabase.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            UpgradeDatabase.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            UpgradeDatabase.update(
                    owner, "UPDATE household_members SET joined_at = now() - interval '30 days'");
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, last_four, type, currency,"
                            + " opening_balance) VALUES (?, ?, 'Checking', '2211', 'CHECKING',"
                            + " 'USD', 1000.00), (?, ?, 'Travel Card', '9921', 'CREDIT_CARD',"
                            + " 'USD', -500.00)",
                    CHECKING,
                    DEMO,
                    CARD,
                    DEMO);
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO bank_connections (id, household_id, provider, secret, nonce,"
                            + " key_id, status, confirmed_marker, created_by) VALUES (?, ?,"
                            + " 'SIMPLEFIN', '\\x00', '\\x000000000000000000000000', 'k1', 'OK', gen_random_uuid(), ?)",
                    CONNECTION,
                    DEMO,
                    OWNER);
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO bank_account_links (id, household_id, connection_id, account_id,"
                            + " provider_account_hash, bank_name, account_name, sync_from,"
                            + " bank_balance, balance_at) VALUES (?, ?, ?, ?, repeat('a', 64),"
                            + " 'Citi', 'Card', CURRENT_DATE - 30, -710.07, now())",
                    LINK,
                    DEMO,
                    CONNECTION,
                    CARD);
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount,"
                            + " status, external_id, created_at) VALUES (?, ?, ?, CURRENT_DATE - 7,"
                            + " -114.63, 'CLEARED', ?, now() - interval '7 days')",
                    SYNCED,
                    DEMO,
                    CARD,
                    "sfin1:" + "1".repeat(64));
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO bank_seen_transactions (household_id, provider_account_hash,"
                            + " provider_txn_hash, transaction_id, written, created_at) VALUES"
                            + " (?, repeat('a', 64), repeat('1', 64), ?, true,"
                            + " now() - interval '7 days')",
                    DEMO,
                    SYNCED);
            UpgradeDatabase.update(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount)"
                            + " VALUES (gen_random_uuid(), ?, ?, CURRENT_DATE - 2, -41.20)",
                    DEMO,
                    CHECKING);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V96 database", e);
        }
    }

    @Autowired private DataSource dataSource;
    @Autowired private MemberBankRowsSeen seen;

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }

    @Test
    void nothing_already_in_the_ledger_is_new_and_no_balance_moves() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(count(jdbc, "bank_pending_rows")).isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT left_out_rows FROM bank_account_links WHERE id = ?",
                                Integer.class,
                                LINK))
                .isZero();
        Instant mark = seen.seenAt(DEMO, OWNER);
        assertThat(mark).isAfter(Instant.now().minusSeconds(3600));
        assertThat(seen.newAmong(DEMO, mark, List.of(SYNCED))).isEmpty();
        assertThat(balance(jdbc, CHECKING)).isEqualByComparingTo("958.80");
        assertThat(balance(jdbc, CARD)).isEqualByComparingTo("-614.63");
    }

    @Test
    void the_new_constraints_hold_their_rows_to_a_link_of_their_household() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.update(
                                "INSERT INTO bank_pending_rows (id, household_id, link_id,"
                                        + " provider_txn_hash, date, amount, payee) VALUES"
                                        + " (gen_random_uuid(), ?, ?, repeat('b', 64),"
                                        + " CURRENT_DATE, -595.44, 'Pending')",
                                DEMO,
                                LINK))
                .isEqualTo(1);
        assertThat(balance(jdbc, CARD))
                .as("a pending row is never in a balance")
                .isEqualByComparingTo("-614.63");
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO bank_pending_rows (id, household_id, link_id,"
                                                + " provider_txn_hash, date, amount) VALUES"
                                                + " (gen_random_uuid(), gen_random_uuid(), ?,"
                                                + " repeat('c', 64), CURRENT_DATE, -1)",
                                        LINK))
                .as("another household's link")
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO bank_pending_rows (id, household_id, link_id,"
                                                + " provider_txn_hash, date, amount) VALUES"
                                                + " (gen_random_uuid(), ?, ?, repeat('c', 64),"
                                                + " CURRENT_DATE, 0)",
                                        DEMO,
                                        LINK))
                .as("a zero amount")
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        // V68's check refused the reason the parser has always listed.
        assertThat(
                        jdbc.update(
                                "INSERT INTO bank_rejected_rows (household_id, link_id,"
                                        + " provider_txn_hash, reason) VALUES (?, ?, repeat('d',"
                                        + " 64), 'BAD_PENDING')",
                                DEMO,
                                LINK))
                .isEqualTo(1);
        // Unlink deletes the set: a second link, so the first test's link stands whatever the
        // order.
        UUID other = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO bank_account_links (id, household_id, connection_id, account_id,"
                        + " provider_account_hash, bank_name, account_name, sync_from) VALUES"
                        + " (?, ?, ?, ?, repeat('f', 64), 'Bank', 'Checking', CURRENT_DATE)",
                other,
                DEMO,
                CONNECTION,
                CHECKING);
        jdbc.update(
                "INSERT INTO bank_pending_rows (id, household_id, link_id, provider_txn_hash,"
                        + " date, amount) VALUES (gen_random_uuid(), ?, ?, repeat('e', 64),"
                        + " CURRENT_DATE, -1)",
                DEMO,
                other);
        jdbc.update("DELETE FROM bank_account_links WHERE id = ?", other);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM bank_pending_rows WHERE link_id = ?",
                                Long.class,
                                other))
                .as("gone with its link")
                .isZero();
        jdbc.update("DELETE FROM bank_pending_rows");
        jdbc.update("DELETE FROM bank_rejected_rows");
    }

    private static long count(JdbcTemplate jdbc, String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    private static BigDecimal balance(JdbcTemplate jdbc, UUID account) {
        return jdbc.queryForObject(
                "SELECT a.opening_balance + coalesce(sum(t.amount), 0) FROM accounts a"
                        + " LEFT JOIN transactions t ON t.account_id = a.id"
                        + " WHERE a.id = ? GROUP BY a.opening_balance",
                BigDecimal.class,
                account);
    }
}
