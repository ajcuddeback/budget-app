package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An existing install upgrading across {@code V46} (docs/features/money-flow.md, "Linked pairs"):
 * no entry is rewritten, whatever its date and its transaction's say: nothing stored tells a date
 * left behind from one chosen on purpose.
 *
 * <p>The database is migrated to {@code V45}, given the demo household's August groceries as they
 * were filed (every entry dated as its transaction is) and entries whose dates differ from their
 * transactions', then upgraded by the application's own start-up.
 */
@SpringBootTest
class EnvelopeEntryDateUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID ACCOUNT = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID AUGUST = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    private static final UUID NOVEMBER = UUID.fromString("00000000-0000-0000-0000-0000000000e2");
    private static final UUID DECEMBER = UUID.fromString("00000000-0000-0000-0000-0000000000e3");

    private static final UUID IN_STEP = UUID.fromString("00000000-0000-0000-0000-000000000101");
    private static final UUID WALMART = UUID.fromString("00000000-0000-0000-0000-000000000102");
    private static final UUID SAME_MONTH = UUID.fromString("00000000-0000-0000-0000-000000000103");
    private static final UUID NO_ENVELOPE = UUID.fromString("00000000-0000-0000-0000-000000000104");
    private static final UUID EDITED_HERE = UUID.fromString("00000000-0000-0000-0000-000000000105");
    private static final UUID CHOSEN = UUID.fromString("00000000-0000-0000-0000-000000000107");
    private static final UUID SPLIT = UUID.fromString("00000000-0000-0000-0000-000000000106");

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "45");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO accounts (id, household_id, name, type, currency,"
                            + " opening_balance) VALUES (?, ?, 'Everyday', 'CHECKING', 'USD', 0)",
                    ACCOUNT,
                    DEMO);
            envelope(owner, AUGUST, "2026-08-01");
            envelope(owner, NOVEMBER, "2026-11-01");
            envelope(owner, DECEMBER, "2026-12-01");

            // The demo household's August groceries: dated as their transactions are.
            filed(owner, IN_STEP, AUGUST, "2026-08-03", "2026-08-03", "-86.40", "86.40", false);
            // The owner's Walmart: the date was edited after it was filed.
            filed(owner, WALMART, DECEMBER, "2026-12-01", "2026-11-28", "-210.14", "210.14", false);
            filed(
                    owner,
                    SAME_MONTH,
                    DECEMBER,
                    "2026-12-01",
                    "2026-12-20",
                    "-12.00",
                    "12.00",
                    false);
            filed(
                    owner,
                    NO_ENVELOPE,
                    DECEMBER,
                    "2026-12-01",
                    "2026-10-05",
                    "-30.00",
                    "30.00",
                    false);
            // An entry date set on the entry itself, after the transaction was last edited.
            filed(
                    owner,
                    EDITED_HERE,
                    DECEMBER,
                    "2026-12-01",
                    "2026-11-28",
                    "-40.00",
                    "40.00",
                    true);
            // Rent dated Dec 1, filed in November's envelope with its own date, then reconciled.
            filed(owner, CHOSEN, NOVEMBER, "2026-11-30", "2026-12-01", "-900.00", "900.00", false);
            // An amount set apart from its transaction on purpose is left as it is.
            filed(owner, SPLIT, DECEMBER, "2026-12-01", "2026-12-01", "-100.00", "60.00", false);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V45 database", e);
        }
    }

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
    void no_entry_changes_whichever_way_its_date_and_transaction_differ() {
        assertThat(entry(IN_STEP).get("envelope_id")).isEqualTo(AUGUST);
        assertThat(entry(WALMART).get("envelope_id")).isEqualTo(DECEMBER);
        assertThat(entry(WALMART).get("date").toString()).isEqualTo("2026-12-01");
        assertThat(entry(SAME_MONTH).get("date").toString()).isEqualTo("2026-12-01");
        assertThat(entry(NO_ENVELOPE).get("envelope_id")).isEqualTo(DECEMBER);
        assertThat(entry(EDITED_HERE).get("date").toString()).isEqualTo("2026-12-01");
        assertThat(entry(SPLIT).get("amount").toString()).isEqualTo("60.0000");
    }

    @Test
    void an_entry_dated_on_purpose_and_a_transaction_reconciled_since_is_untouched() {
        Map<String, Object> entry = entry(CHOSEN);

        assertThat(entry.get("envelope_id")).isEqualTo(NOVEMBER);
        assertThat(entry.get("date").toString()).isEqualTo("2026-11-30");
        assertThat(entry.get("version")).isEqualTo(0L);
    }

    private Map<String, Object> entry(UUID id) {
        return new JdbcTemplate(dataSource)
                .queryForMap(
                        "SELECT envelope_id, date, amount, version FROM envelope_entries"
                                + " WHERE id = ?",
                        id);
    }

    private static void envelope(Connection connection, UUID id, String period)
            throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                connection,
                "INSERT INTO envelopes (id, household_id, name, period, amount)"
                        + " VALUES (?, ?, 'Groceries', ?::date, 400)",
                id,
                DEMO,
                period);
    }

    /**
     * A transaction and the entry filed from it. The transaction was last edited a day after the
     * entry, unless {@code entryEditedLast}.
     */
    private static void filed(
            Connection connection,
            UUID entry,
            UUID envelope,
            String entryDate,
            String transactionDate,
            String transactionAmount,
            String entryAmount,
            boolean entryEditedLast)
            throws SQLException {
        UUID transaction = UUID.randomUUID();
        PayoffPlanExtraUpgradeIT.update(
                connection,
                "INSERT INTO transactions (id, household_id, account_id, date, amount, updated_at)"
                        + " VALUES (?, ?, ?, ?::date, ?::numeric, '2026-11-30T10:00:00Z')",
                transaction,
                DEMO,
                ACCOUNT,
                transactionDate,
                transactionAmount);
        PayoffPlanExtraUpgradeIT.update(
                connection,
                "INSERT INTO envelope_entries (id, household_id, envelope_id, date, amount,"
                        + " source, transaction_id, updated_at)"
                        + " VALUES (?, ?, ?, ?::date, ?::numeric, 'SYNCED', ?, ?::timestamptz)",
                entry,
                DEMO,
                envelope,
                entryDate,
                entryAmount,
                transaction,
                entryEditedLast ? "2026-12-01T10:00:00Z" : "2026-11-29T10:00:00Z");
    }
}
