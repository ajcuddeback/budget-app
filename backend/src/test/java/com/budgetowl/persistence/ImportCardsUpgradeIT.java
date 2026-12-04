package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.card.service.CardService;
import com.budgetowl.card.service.CardView;
import com.budgetowl.imports.service.ImportBatchView;
import com.budgetowl.imports.service.ImportHistoryService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.sql.Connection;
import java.sql.SQLException;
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
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An instance upgrading across {@code V52} ("Same one?" and card payments in an import, ADR-0059,
 * docs/features/file-import.md rule 13; #57, #65): nothing moves until somebody answers a question
 * in an import review through the new code.
 *
 * <p>The database is migrated to {@code V51} and given the demo household as an instance from
 * before this release stored it: a Checking account and the Travel Card (opening -215.24, Corner
 * Kitchen -41.20 and City Transit -62.00, as {@code tools/ui/fixtures/demo-data.ts}), a statement
 * imported into Checking (a batch of two rows carrying their identities), a lump sum over two cards
 * made by hand with Pay a card, and a payment of 100.00 into the card. {@code V52} is applied by
 * the application's own start-up.
 *
 * <p>Every figure asserted is arithmetic on that data, written here, not read back from the code
 * under test.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ImportCardsUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CHECKING = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID TRAVEL_CARD = UUID.fromString("00000000-0000-0000-0000-0000000000c3");
    private static final UUID BATCH = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    private static final UUID GROUP = UUID.fromString("00000000-0000-0000-0000-0000000000e2");
    private static final UUID TRANSFER = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
    private static final UUID IMPORTED_ROW =
            UUID.fromString("00000000-0000-0000-0000-0000000000f2");

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "46");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, last_four, type, currency,"
                            + " opening_balance) VALUES (?, ?, 'Checking', '2211', 'CHECKING',"
                            + " 'USD', 1000.00)",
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
            // A statement imported into Checking: one batch, two rows carrying their identities.
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO import_batches (id, household_id, account_id, imported_by, format,"
                            + " imported_count, duplicate_count, excluded_count, unreadable_count,"
                            + " zero_count, preview_digest) VALUES (?, ?, ?, ?, 'OFX', 2, 0, 0, 0,"
                            + " 0, ?)",
                    BATCH,
                    DEMO,
                    CHECKING,
                    OWNER,
                    "a".repeat(64));
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount,"
                            + " status, external_id, import_batch_id) VALUES (?, ?, ?,"
                            + " DATE '2026-08-03', -3.5000, 'CLEARED', ?, ?)",
                    IMPORTED_ROW,
                    DEMO,
                    CHECKING,
                    "ofx1:" + "1".repeat(64),
                    BATCH);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO transactions (id, household_id, account_id, date, amount,"
                            + " status, external_id, import_batch_id) VALUES (gen_random_uuid(), ?,"
                            + " ?, DATE '2026-08-04', 2400.0000, 'CLEARED', ?, ?)",
                    DEMO,
                    CHECKING,
                    "ofx1:" + "2".repeat(64),
                    BATCH);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V46 database", e);
        }
        // The release before this one: V47 to V51 as it shipped them.
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "51");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            // A lump sum made by hand with Pay a card, at V51: it has no bank line.
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO card_payment_groups (id, household_id, from_account_id, date,"
                            + " total, currency) VALUES (?, ?, ?, DATE '2026-08-12', 100.0000,"
                            + " 'USD')",
                    GROUP,
                    DEMO,
                    CHECKING);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V51 database", e);
        }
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

    @PersistenceContext private EntityManager entityManager;
    @Autowired private DataSource dataSource;
    @Autowired private CardService cards;
    @Autowired private ImportHistoryService history;

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }

    @Test
    void the_migration_applied_and_the_new_tables_are_empty() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT max(version::int) FROM flyway_schema_history WHERE success",
                                Integer.class))
                .isGreaterThanOrEqualTo(52);
        for (String table :
                new String[] {"import_card_rules", "import_adoptions", "import_pairs"}) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class))
                    .as(table)
                    .isZero();
        }
    }

    @Test
    void a_lump_sum_made_before_has_no_bank_line_and_every_transaction_is_as_it_was() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT external_id FROM card_payment_groups WHERE id = ?",
                                String.class,
                                GROUP))
                .isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM transactions", Long.class))
                .isEqualTo(6L);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE external_id IS NOT NULL",
                                Long.class))
                .as("the imported rows keep their identities")
                .isEqualTo(2L);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM transactions WHERE import_batch_id = ?",
                                Long.class,
                                BATCH))
                .isEqualTo(2L);
    }

    @Test
    void the_card_owes_what_it_did_and_the_import_history_reads_as_it_did() {
        CardView card = cards.card(OWNER, TRAVEL_CARD);

        // -215.24 - 41.20 - 62.00 + 100.00 = -218.44
        assertThat(card.owed().amount()).isEqualByComparingTo("218.44");
        ImportBatchView batch = history.get(OWNER, BATCH);
        assertThat(batch.counts().imported()).isEqualTo(2);
        assertThat(batch.counts().duplicate()).isZero();
        assertThat(batch.removable()).as("both rows would be removed by an undo").isEqualTo(2);
        assertThat(batch.adopted()).isZero();
        assertThat(batch.cardPayments()).isZero();
        assertThat(history.list(OWNER, null, 0, 50).totalElements()).isEqualTo(1);
    }

    /** Rolled back, so the cases above read the seeded rows. */
    @Test
    @Transactional
    void undoing_an_import_made_before_the_upgrade_removes_its_rows_and_nothing_else() {
        history.undo(OWNER, BATCH);
        entityManager.flush();

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM transactions", Long.class))
                .isEqualTo(4L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM import_batches", Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM card_payment_groups", Long.class))
                .isEqualTo(1L);
        assertThat(cards.card(OWNER, TRAVEL_CARD).owed().amount()).isEqualByComparingTo("218.44");
    }
}
