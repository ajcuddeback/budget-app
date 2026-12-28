package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.admin.domain.CountedTable;
import com.budgetowl.admin.persistence.DatabaseHealthRepository;
import com.budgetowl.admin.service.SchemaAtStartup;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * ADR-0030: the runtime connects as a role that <b>cannot change the schema</b>.
 *
 * <p>This is the only test in the suite that exercises that. Every other integration test connects
 * as the role that owns the tables — which is the whole problem the ADR is about, and the reason a
 * privilege model is invisible from the application's own tests. Without this class, ADR-0030 is a
 * comment in a migration.
 *
 * <p>It therefore runs its own PostgreSQL rather than sharing {@code PostgresTestBase}'s: the role
 * has to exist <b>before</b> Flyway runs, because {@code V10}'s grant block is conditional on
 * finding it, and nothing orders test classes against each other.
 *
 * <p>Everything here asserts the <b>effect</b>: the statement is executed and PostgreSQL's refusal
 * is the assertion. {@code 42501} is {@code insufficient_privilege}. Asserting on a grant table
 * would only prove that the migration said something, not that the database means it.
 *
 * <p>The context starting at all is the second thing this proves. The application's own DataSource
 * here cannot create a table, so if Spring Boot ignored {@code spring.flyway.user} and migrated
 * with it, {@code flyway_schema_history} could not be created and this class would fail before its
 * first assertion.
 */
@SpringBootTest
class ApplicationRoleRestrictionsIT {

    /** Hardcoded in {@code V10}, in the Compose init script, and here. A name, not a secret. */
    private static final String APP_ROLE = "budgetowl_app";

    /**
     * The restricted role's password in this test, fixed rather than taken from the container.
     *
     * <p>Not a secret: it exists for the few seconds this class's database does, and it matches the
     * shape of the other example passphrases in the suite.
     */
    private static final String APP_SECRET = "restricted-role-example-passphrase";

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("budgetowl")
                    .withUsername("budgetowl")
                    .withPassword("test-only-not-a-secret");

    static {
        POSTGRES.start();
        createRestrictedRole();
    }

    @Autowired private DataSource dataSource;

    @Autowired private PlatformTransactionManager transactionManager;

    @Autowired private DatabaseHealthRepository healthQueries;

    @Autowired private SchemaAtStartup schemaAtStartup;

    /**
     * Creates the application role the way deployment does — as a plain {@code LOGIN} role with no
     * attributes and no grants — before the Spring context, and therefore before Flyway, starts.
     * {@code V10} then grants it DML, which is the code path being tested.
     *
     * <p>It reuses the owner's login credential because this test is about privileges and a second
     * literal would only be a second thing to explain. A deployment must <b>not</b> do that: the
     * point of the split is that the credential sitting in the application container is not the
     * owner's.
     */
    private static void createRestrictedRole() {
        try (Connection owner =
                        DriverManager.getConnection(
                                POSTGRES.getJdbcUrl(),
                                POSTGRES.getUsername(),
                                POSTGRES.getPassword());
                Statement statement = owner.createStatement()) {
            // Both halves are compile-time constants, so there is no value here for anything to
            // inject through. It used to interpolate the container's generated password, which
            // CodeQL flagged as query-building from a possibly-untrusted string — correctly as a
            // pattern, even though the value came from Testcontainers. A literal is simpler than
            // arguing about it, and PostgreSQL will not take CREATE ROLE's password as a bind
            // parameter, so escaping-and-concatenating was the only other option.
            statement.execute("CREATE ROLE " + APP_ROLE + " LOGIN PASSWORD '" + APP_SECRET + "'");
        } catch (SQLException e) {
            throw new IllegalStateException("could not create the restricted role", e);
        }
    }

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        // The application pool: the restricted role.
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", () -> APP_ROLE);
        registry.add("spring.datasource.password", () -> APP_SECRET);
        // Flyway: the owner. This is the production arrangement, exactly as application.yml
        // resolves it from DB_USER/DB_PASSWORD.
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }

    // ------------------------------------------------------------------ the arrangement itself

    @Test
    void theApplicationPoolIsNotTheRoleThatOwnsTheTables() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(jdbc.queryForObject("SELECT current_user", String.class)).isEqualTo(APP_ROLE);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT tableowner FROM pg_tables WHERE tablename = 'accounts'",
                                String.class))
                .isEqualTo(POSTGRES.getUsername());
    }

    @Test
    void flywayRanAsTheOwnerWithItsOwnCredentials() {
        // Spring Boot 4.1.1's FlywayAutoConfiguration#getMigrationDataSource derives a DataSource
        // from the primary one and overrides the credentials when `spring.flyway.user` is set and
        // `spring.flyway.url` is not. Verified in the bytecode, and then verified here: the
        // migrations are applied and owned by the owner, while the pool is the restricted role,
        // which could not have created a single one of these objects.
        JdbcTemplate owner = new JdbcTemplate(ownerDataSource());

        assertThat(
                        owner.queryForObject(
                                """
                                SELECT count(*) FROM flyway_schema_history
                                 WHERE script = 'V10__application_role_grants.sql' AND success
                                """,
                                Integer.class))
                .isEqualTo(1);
    }

    // -------------------------------------------------------------------------- what it cannot do

    @Test
    void cannotTruncateATable() {
        // TRUNCATE is the dangerous one: it empties a table without firing row triggers, so the
        // owner-count sync and the last-owner rule never see it happen.
        assertThatThrownBy(() -> execute("TRUNCATE accounts"))
                .isInstanceOf(SQLException.class)
                .satisfies(e -> assertThat(sqlState(e)).isEqualTo("42501"));
    }

    @Test
    void cannotDropAConstraint() {
        // Every CHECK in V8 and V9 depends on this refusal. Dropping one requires ownership of the
        // table, which this role does not have — and cannot grant itself.
        assertThatThrownBy(
                        () ->
                                execute(
                                        "ALTER TABLE accounts DROP CONSTRAINT"
                                                + " ck_accounts_last_four"))
                .isInstanceOf(SQLException.class)
                .satisfies(e -> assertThat(sqlState(e)).isEqualTo("42501"));

        // And it is still there afterwards, which is the assertion that would catch a refusal that
        // was reported but not enforced.
        assertThat(
                        new JdbcTemplate(dataSource)
                                .queryForObject(
                                        """
                                        SELECT count(*) FROM pg_constraint
                                         WHERE conname = 'ck_accounts_last_four'
                                        """,
                                        Integer.class))
                .isEqualTo(1);
    }

    @Test
    void cannotDisableATrigger() {
        // ALTER TABLE ... DISABLE TRIGGER is the other way past the last-owner rule.
        assertThatThrownBy(() -> execute("ALTER TABLE household_members DISABLE TRIGGER ALL"))
                .isInstanceOf(SQLException.class)
                .satisfies(e -> assertThat(sqlState(e)).isEqualTo("42501"));
    }

    @Test
    void cannotCreateATable() {
        // No DDL at all: a role that can create a table can create one that shadows another in its
        // own search_path, and it is one GRANT away from the rest.
        assertThatThrownBy(() -> execute("CREATE TABLE smuggled (id uuid PRIMARY KEY)"))
                .isInstanceOf(SQLException.class)
                .satisfies(e -> assertThat(sqlState(e)).isEqualTo("42501"));
    }

    @Test
    void cannotSwitchOffTriggersForItsOwnSession() {
        // `SET session_replication_role = replica` skips every non-replica trigger in the session,
        // including the deferred last-owner constraint trigger. It is superuser-only, and the
        // restricted role is not one — assert it rather than trust the ADR's table.
        assertThatThrownBy(() -> execute("SET session_replication_role = replica"))
                .isInstanceOf(SQLException.class)
                .satisfies(e -> assertThat(sqlState(e)).isEqualTo("42501"));
    }

    @Test
    void cannotRewriteTheSchemasOwnHistory() {
        // V10 takes flyway_schema_history back off the application role. `validate-on-migrate` is
        // worth something only if the process being validated cannot edit the record it is
        // validated against. 42501 again: the table exists, the privilege does not.
        assertThatThrownBy(() -> execute("DELETE FROM flyway_schema_history"))
                .isInstanceOf(SQLException.class)
                .satisfies(e -> assertThat(sqlState(e)).isEqualTo("42501"));
    }

    /**
     * The logging audit trail (V99, ADR-0090) is append-only for the application's role: it can add
     * a row, and cannot rewrite one, delete one younger than a year, empty the table, backdate a
     * row, or switch the triggers off. The stored log (V98) it can write freely.
     */
    @Test
    void canAppendToTheAuditTrailAndTheLogAndNeverRewriteOrEmptyTheAuditTrail()
            throws SQLException {
        execute(
                "INSERT INTO app_logs (id, logged_at, level, area, logger, thread, message)"
                        + " VALUES (gen_random_uuid(), now(), 'INFO', 'OTHER',"
                        + " 'com.budgetowl.audit', 'main', 'restricted role writes the log')");
        execute(
                "INSERT INTO admin_audit_events (id, occurred_at, actor_user_id, action, created_at)"
                        + " VALUES (gen_random_uuid(), now() - interval '400 days',"
                        + " gen_random_uuid(), 'LOGS_DOWNLOADED', now() - interval '400 days')");

        assertThatThrownBy(
                        () -> execute("UPDATE admin_audit_events SET action = 'LOGS_DOWNLOADED'"))
                .isInstanceOf(SQLException.class)
                .satisfies(e -> assertThat(sqlState(e)).isEqualTo("23514"))
                .hasMessageContaining("append-only");
        // Asked to backdate it, the database stamped its own clock: the row is a minute old, not
        // 400 days, so it cannot be deleted.
        assertThatThrownBy(() -> execute("DELETE FROM admin_audit_events"))
                .isInstanceOf(SQLException.class)
                .satisfies(e -> assertThat(sqlState(e)).isEqualTo("23514"))
                .hasMessageContaining("365 days");
        assertThatThrownBy(() -> execute("TRUNCATE admin_audit_events"))
                .isInstanceOf(SQLException.class)
                .satisfies(e -> assertThat(sqlState(e)).isEqualTo("42501"));
        assertThatThrownBy(
                        () ->
                                execute(
                                        "ALTER TABLE admin_audit_events DISABLE TRIGGER"
                                                + " trg_admin_audit_events_append_only"))
                .isInstanceOf(SQLException.class)
                .satisfies(e -> assertThat(sqlState(e)).isEqualTo("42501"));

        JdbcTemplate owner = new JdbcTemplate(ownerDataSource());
        assertThat(
                        owner.queryForObject(
                                "SELECT count(*) FROM admin_audit_events"
                                        + " WHERE created_at > now() - interval '1 hour'",
                                Integer.class))
                .isEqualTo(1);
        assertThat(
                        owner.queryForObject(
                                "SELECT count(*) FROM app_logs"
                                        + " WHERE message = 'restricted role writes the log'",
                                Integer.class))
                .isEqualTo(1);
    }

    // ----------------------------------------------------------------------------- what it can do

    @Test
    void canReadAndWriteRows() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        UUID user = UUID.randomUUID();
        UUID household = UUID.randomUUID();
        UUID account = UUID.randomUUID();

        // The household chain is not scenery: inserting a membership fires
        // sync_household_owner_count(), an invoker-rights trigger function that UPDATEs
        // `households`. If the grants in V10 were short of what the application needs, this is
        // where it would show — a restriction that breaks ordinary writes is not a restriction,
        // it is an outage.
        assertThatCode(
                        () ->
                                transaction.executeWithoutResult(
                                        status -> {
                                            jdbc.update(
                                                    """
                                                    INSERT INTO users (id, email, display_name)
                                                    VALUES (?, ?, ?)
                                                    """,
                                                    user,
                                                    "ada@example.com",
                                                    "Ada");
                                            jdbc.update(
                                                    """
                                                    INSERT INTO households (id, name, base_currency)
                                                    VALUES (?, ?, ?)
                                                    """,
                                                    household,
                                                    "Home",
                                                    "GBP");
                                            jdbc.update(
                                                    """
                                                    INSERT INTO household_members
                                                        (id, household_id, user_id, role)
                                                    VALUES (?, ?, ?, 'OWNER')
                                                    """,
                                                    UUID.randomUUID(),
                                                    household,
                                                    user);
                                            jdbc.update(
                                                    """
                                                    INSERT INTO accounts (id, household_id, name,
                                                        type, currency, opening_balance)
                                                    VALUES (?, ?, 'Current', 'CHECKING', 'GBP',
                                                        100.0000)
                                                    """,
                                                    account,
                                                    household);
                                        }))
                .doesNotThrowAnyException();

        assertThat(
                        jdbc.queryForObject(
                                "SELECT name FROM accounts WHERE id = ?", String.class, account))
                .isEqualTo("Current");
        assertThat(jdbc.update("UPDATE accounts SET name = 'Joint' WHERE id = ?", account))
                .isEqualTo(1);
        assertThat(jdbc.update("DELETE FROM accounts WHERE id = ?", account)).isEqualTo(1);

        // Leave the database as it was found: this class shares one container across its methods.
        transaction.executeWithoutResult(
                status -> {
                    jdbc.update("DELETE FROM household_members WHERE household_id = ?", household);
                    jdbc.update("DELETE FROM households WHERE id = ?", household);
                    jdbc.update("DELETE FROM users WHERE id = ?", user);
                });
    }

    /**
     * File import's three tables and the payee upsert, as the restricted role (slice 12). V19 adds
     * no grant, relying on V10's default privileges; this is what proves that was enough — and the
     * import path's {@code INSERT … ON CONFLICT DO NOTHING} against an expression index is the
     * statement most likely to need something unusual.
     */
    @Test
    void canWriteTheImportTables() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        UUID user = UUID.randomUUID();
        UUID household = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        UUID batch = UUID.randomUUID();

        assertThatCode(
                        () ->
                                transaction.executeWithoutResult(
                                        status -> {
                                            jdbc.update(
                                                    "INSERT INTO users (id, email, display_name)"
                                                            + " VALUES (?, ?, 'Ada')",
                                                    user,
                                                    "ada-import@example.com");
                                            jdbc.update(
                                                    "INSERT INTO households (id, name,"
                                                            + " base_currency) VALUES (?, 'Home',"
                                                            + " 'GBP')",
                                                    household);
                                            jdbc.update(
                                                    "INSERT INTO household_members (id,"
                                                            + " household_id, user_id, role)"
                                                            + " VALUES (?, ?, ?, 'OWNER')",
                                                    UUID.randomUUID(),
                                                    household,
                                                    user);
                                            jdbc.update(
                                                    "INSERT INTO accounts (id, household_id, name,"
                                                            + " type, currency, opening_balance)"
                                                            + " VALUES (?, ?, 'Current',"
                                                            + " 'CHECKING', 'GBP', 0)",
                                                    account,
                                                    household);
                                            jdbc.update(
                                                    "INSERT INTO import_batches (id, household_id,"
                                                            + " account_id, imported_by, format,"
                                                            + " imported_count, duplicate_count,"
                                                            + " excluded_count, unreadable_count,"
                                                            + " zero_count, preview_digest)"
                                                            + " VALUES (?, ?, ?, ?, 'OFX', 1, 0, 0,"
                                                            + " 0, 0, ?)",
                                                    batch,
                                                    household,
                                                    account,
                                                    user,
                                                    "a".repeat(64));
                                            jdbc.update(
                                                    "INSERT INTO payees (id, household_id, name)"
                                                            + " VALUES (gen_random_uuid(), ?,"
                                                            + " 'Corner shop') ON CONFLICT"
                                                            + " (household_id, (lower(name))) DO"
                                                            + " NOTHING",
                                                    household);
                                            jdbc.update(
                                                    "INSERT INTO transactions (id, household_id,"
                                                            + " account_id, date, amount,"
                                                            + " external_id, import_batch_id)"
                                                            + " VALUES (?, ?, ?, DATE '2026-08-01',"
                                                            + " -3.5000, ?, ?)",
                                                    UUID.randomUUID(),
                                                    household,
                                                    account,
                                                    "fp1:" + "b".repeat(64),
                                                    batch);
                                            jdbc.update(
                                                    "INSERT INTO import_mappings (id,"
                                                            + " household_id, account_id,"
                                                            + " delimiter, date_format,"
                                                            + " decimal_separator, header_row,"
                                                            + " columns) VALUES (?, ?, ?, ',',"
                                                            + " 'uuuu-MM-dd', '.', 1,"
                                                            + " '{\"roles\":{}}'::jsonb)",
                                                    UUID.randomUUID(),
                                                    household,
                                                    account);
                                        }))
                .doesNotThrowAnyException();

        // Undo is a delete of the batch's rows and then of the batch.
        assertThat(jdbc.update("DELETE FROM transactions WHERE import_batch_id = ?", batch))
                .isEqualTo(1);
        assertThat(jdbc.update("DELETE FROM import_batches WHERE id = ?", batch)).isEqualTo(1);

        transaction.executeWithoutResult(
                status -> {
                    jdbc.update("DELETE FROM import_mappings WHERE household_id = ?", household);
                    jdbc.update("DELETE FROM payees WHERE household_id = ?", household);
                    jdbc.update("DELETE FROM accounts WHERE household_id = ?", household);
                    jdbc.update("DELETE FROM household_members WHERE household_id = ?", household);
                    jdbc.update("DELETE FROM households WHERE id = ?", household);
                    jdbc.update("DELETE FROM users WHERE id = ?", user);
                });
    }

    /**
     * The weekly check-in's four tables, and the two provenance columns V20 changes, as the
     * restricted role (slice 14). V20 adds no grant and relies on V10's default privileges; this is
     * what proves that was enough — every statement the check-in's write path issues, including the
     * row lock completion takes.
     */
    @Test
    void canWriteTheCheckInTables() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        UUID user = UUID.randomUUID();
        UUID household = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        UUID payee = UUID.randomUUID();
        UUID category = UUID.randomUUID();
        UUID bill = UUID.randomUUID();
        UUID row = UUID.randomUUID();
        UUID checkIn = UUID.randomUUID();

        assertThatCode(
                        () ->
                                transaction.executeWithoutResult(
                                        status -> {
                                            jdbc.update(
                                                    "INSERT INTO users (id, email, display_name)"
                                                            + " VALUES (?, ?, 'Ada')",
                                                    user,
                                                    "ada-check-in@example.com");
                                            jdbc.update(
                                                    "INSERT INTO households (id, name,"
                                                            + " base_currency) VALUES (?, 'Home',"
                                                            + " 'GBP')",
                                                    household);
                                            jdbc.update(
                                                    "INSERT INTO household_members (id,"
                                                            + " household_id, user_id, role)"
                                                            + " VALUES (?, ?, ?, 'OWNER')",
                                                    UUID.randomUUID(),
                                                    household,
                                                    user);
                                            jdbc.update(
                                                    "INSERT INTO accounts (id, household_id, name,"
                                                            + " type, currency, opening_balance)"
                                                            + " VALUES (?, ?, 'Current',"
                                                            + " 'CHECKING', 'GBP', 0)",
                                                    account,
                                                    household);
                                            jdbc.update(
                                                    "INSERT INTO payees (id, household_id, name)"
                                                            + " VALUES (?, ?, 'Corner shop')",
                                                    payee,
                                                    household);
                                            jdbc.update(
                                                    "INSERT INTO categories (id, household_id,"
                                                            + " name, kind) VALUES (?, ?, 'Food',"
                                                            + " 'EXPENSE')",
                                                    category,
                                                    household);
                                            jdbc.update(
                                                    "INSERT INTO bills (id, household_id, name,"
                                                            + " expected_amount, schedule,"
                                                            + " day_of_month) VALUES (?, ?,"
                                                            + " 'Internet', 71.9900, 'MONTHLY', 25)",
                                                    bill,
                                                    household);
                                            jdbc.update(
                                                    "INSERT INTO transactions (id, household_id,"
                                                            + " account_id, date, amount, payee_id)"
                                                            + " VALUES (?, ?, ?, DATE '2026-08-19',"
                                                            + " -71.9900, ?)",
                                                    row,
                                                    household,
                                                    account,
                                                    payee);
                                            jdbc.update(
                                                    "INSERT INTO check_ins (id, household_id,"
                                                            + " week_start, status, window_start,"
                                                            + " started_by) VALUES (?, ?, DATE"
                                                            + " '2026-08-17', 'DRAFT', DATE"
                                                            + " '2026-08-17', ?)",
                                                    checkIn,
                                                    household,
                                                    user);
                                            jdbc.update(
                                                    "INSERT INTO check_in_answers (id,"
                                                            + " household_id, check_in_id,"
                                                            + " item_kind, choice, transaction_id,"
                                                            + " bill_id, due_date, remember,"
                                                            + " answered_by) VALUES"
                                                            + " (gen_random_uuid(), ?, ?,"
                                                            + " 'BILL_CHARGE', 'ATTACH', ?, ?, DATE"
                                                            + " '2026-08-25', true, ?)",
                                                    household,
                                                    checkIn,
                                                    row,
                                                    bill,
                                                    user);
                                            jdbc.queryForList(
                                                    "SELECT id FROM check_ins WHERE id = ? FOR"
                                                            + " UPDATE",
                                                    checkIn);
                                            jdbc.update(
                                                    "INSERT INTO payee_rules (id, household_id,"
                                                            + " payee_id, category_id) VALUES"
                                                            + " (gen_random_uuid(), ?, ?, ?)",
                                                    household,
                                                    payee,
                                                    category);
                                            jdbc.update(
                                                    "INSERT INTO charge_rules (id, household_id,"
                                                            + " bill_id, payee_id, account_id)"
                                                            + " VALUES (gen_random_uuid(), ?, ?, ?,"
                                                            + " ?)",
                                                    household,
                                                    bill,
                                                    payee,
                                                    account);
                                            jdbc.update(
                                                    "UPDATE check_ins SET status = 'COMPLETED',"
                                                            + " completed_at = now(), completed_by"
                                                            + " = ?, currency = 'GBP',"
                                                            + " week_spending = 487,"
                                                            + " next_week_target = 480 WHERE id ="
                                                            + " ?",
                                                    user,
                                                    checkIn);
                                        }))
                .doesNotThrowAnyException();

        transaction.executeWithoutResult(
                status -> {
                    assertThat(
                                    jdbc.update(
                                            "DELETE FROM charge_rules WHERE household_id = ?",
                                            household))
                            .isEqualTo(1);
                    assertThat(
                                    jdbc.update(
                                            "DELETE FROM payee_rules WHERE household_id = ?",
                                            household))
                            .isEqualTo(1);
                    assertThat(jdbc.update("DELETE FROM check_ins WHERE id = ?", checkIn))
                            .isEqualTo(1);
                    jdbc.update("DELETE FROM transactions WHERE household_id = ?", household);
                    jdbc.update("DELETE FROM bills WHERE household_id = ?", household);
                    jdbc.update("DELETE FROM categories WHERE household_id = ?", household);
                    jdbc.update("DELETE FROM payees WHERE household_id = ?", household);
                    jdbc.update("DELETE FROM accounts WHERE household_id = ?", household);
                    jdbc.update("DELETE FROM household_members WHERE household_id = ?", household);
                    jdbc.update("DELETE FROM households WHERE id = ?", household);
                    jdbc.update("DELETE FROM users WHERE id = ?", user);
                });
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM check_in_answers WHERE household_id = ?",
                                Long.class,
                                household))
                .as("answers cascade from their check-in")
                .isZero();
    }

    /**
     * The house price index (V77) is written by the monthly refresh as this role: places upserted,
     * a series replaced, the one bookkeeping row updated. A grant short of that would fail every
     * download quietly, on a server where nothing else looks wrong.
     */
    @Test
    void canWriteTheHousePriceIndexTables() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        assertThatCode(
                        () ->
                                transaction.executeWithoutResult(
                                        status -> {
                                            jdbc.update(
                                                    "INSERT INTO house_price_index_places (area,"
                                                            + " place_id, name) VALUES ('STATE',"
                                                            + " 'OH', 'Ohio') ON CONFLICT (area,"
                                                            + " place_id) DO UPDATE SET name ="
                                                            + " EXCLUDED.name");
                                            jdbc.update(
                                                    "INSERT INTO house_price_index_values (area,"
                                                            + " place_id, series, year, quarter,"
                                                            + " index_value) VALUES ('STATE', 'OH',"
                                                            + " 'PURCHASE_ONLY', 2026, 3, 431.17)");
                                            jdbc.update(
                                                    "UPDATE house_price_index_refresh SET"
                                                            + " tried_at = now(), loaded_at = now(),"
                                                            + " due_at = NULL WHERE id = 1");
                                        }))
                .doesNotThrowAnyException();

        transaction.executeWithoutResult(
                status -> {
                    assertThat(
                                    jdbc.update(
                                            "DELETE FROM house_price_index_values WHERE area ="
                                                    + " 'STATE' AND place_id = 'OH'"))
                            .isEqualTo(1);
                    assertThat(
                                    jdbc.update(
                                            "DELETE FROM house_price_index_places WHERE area ="
                                                    + " 'STATE' AND place_id = 'OH'"))
                            .isEqualTo(1);
                    jdbc.update(
                            "UPDATE house_price_index_refresh SET tried_at = NULL, loaded_at ="
                                    + " NULL WHERE id = 1");
                });
    }

    /**
     * A car's estimate (V78) is written as this role, by a member's save and by the curve job: the
     * vehicle's facts on its row, and {@code ESTIMATE} value entries written, revalued and removed.
     * Rolled back, so the database is as it was.
     */
    @Test
    void canWriteAVehiclesEstimate() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        UUID household = UUID.randomUUID();
        UUID car = UUID.randomUUID();

        assertThatCode(
                        () ->
                                new TransactionTemplate(transactionManager)
                                        .executeWithoutResult(
                                                status -> {
                                                    jdbc.update(
                                                            "INSERT INTO households (id, name,"
                                                                    + " base_currency) VALUES (?,"
                                                                    + " 'Estimated', 'USD')",
                                                            household);
                                                    jdbc.update(
                                                            "INSERT INTO assets (id, household_id,"
                                                                    + " name, kind, currency,"
                                                                    + " valuation, estimate,"
                                                                    + " purchase_price,"
                                                                    + " purchase_date,"
                                                                    + " estimate_rate,"
                                                                    + " estimate_from,"
                                                                    + " estimate_start_value,"
                                                                    + " estimate_start_date) VALUES"
                                                                    + " (?, ?, 'Civic', 'VEHICLE',"
                                                                    + " 'USD', 'MANUAL',"
                                                                    + " 'DEPRECIATION', 32000, DATE"
                                                                    + " '2024-03-15', 15,"
                                                                    + " 'PURCHASE', 32000, DATE"
                                                                    + " '2024-03-15')",
                                                            car,
                                                            household);
                                                    jdbc.update(
                                                            "INSERT INTO asset_values (id,"
                                                                    + " household_id, asset_id,"
                                                                    + " value, value_as_of, source)"
                                                                    + " VALUES (gen_random_uuid(),"
                                                                    + " ?, ?, 32000, DATE"
                                                                    + " '2024-03-15', 'ESTIMATE')",
                                                            household,
                                                            car);
                                                    assertThat(
                                                                    jdbc.update(
                                                                            "UPDATE asset_values"
                                                                                    + " SET value ="
                                                                                    + " 31600 WHERE"
                                                                                    + " asset_id = ?",
                                                                            car))
                                                            .isEqualTo(1);
                                                    assertThat(
                                                                    jdbc.update(
                                                                            "DELETE FROM"
                                                                                    + " asset_values"
                                                                                    + " WHERE asset_id"
                                                                                    + " = ? AND source"
                                                                                    + " = 'ESTIMATE'",
                                                                            car))
                                                            .isEqualTo(1);
                                                    status.setRollbackOnly();
                                                }))
                .doesNotThrowAnyException();
    }

    /**
     * Notifications (V79) are written as this role: a member's settings row with its sealed
     * destination, the delivery ledger's claim ({@code INSERT ... ON CONFLICT DO NOTHING}), its
     * updates and its purge, and the administrator's home-network list. Rolled back.
     */
    @Test
    void canWriteTheNotificationTables() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        UUID household = UUID.randomUUID();
        UUID user = UUID.randomUUID();

        assertThatCode(
                        () ->
                                new TransactionTemplate(transactionManager)
                                        .executeWithoutResult(
                                                status -> {
                                                    jdbc.update(
                                                            "INSERT INTO users (id, email,"
                                                                    + " display_name) VALUES (?,"
                                                                    + " 'grace@example.com',"
                                                                    + " 'Grace')",
                                                            user);
                                                    jdbc.update(
                                                            "INSERT INTO households (id, name,"
                                                                    + " base_currency) VALUES (?,"
                                                                    + " 'Notified', 'USD')",
                                                            household);
                                                    jdbc.update(
                                                            "INSERT INTO household_members (id,"
                                                                    + " household_id, user_id,"
                                                                    + " role) VALUES"
                                                                    + " (gen_random_uuid(), ?, ?,"
                                                                    + " 'OWNER')",
                                                            household,
                                                            user);
                                                    jdbc.update(
                                                            "INSERT INTO notification_settings"
                                                                    + " (user_id, household_id,"
                                                                    + " bills_due, destination_kind,"
                                                                    + " destination_host,"
                                                                    + " target_secret, target_nonce,"
                                                                    + " target_key_id) VALUES (?, ?,"
                                                                    + " true, 'NTFY', 'ntfy.lan',"
                                                                    + " '\\x01'::bytea,"
                                                                    + " '\\x000000000000000000000000'::bytea,"
                                                                    + " 'k')",
                                                            user,
                                                            household);
                                                    String claim =
                                                            "INSERT INTO notification_deliveries"
                                                                    + " (id, user_id, household_id,"
                                                                    + " kind, alert_key, status,"
                                                                    + " attempts) VALUES"
                                                                    + " (gen_random_uuid(), ?, ?,"
                                                                    + " 'BILL_DUE', 'BILL:x:2026-12-25',"
                                                                    + " 'SENDING', 1) ON CONFLICT"
                                                                    + " (user_id, alert_key) DO"
                                                                    + " NOTHING";
                                                    assertThat(jdbc.update(claim, user, household))
                                                            .isEqualTo(1);
                                                    assertThat(jdbc.update(claim, user, household))
                                                            .isZero();
                                                    jdbc.update(
                                                            "UPDATE notification_deliveries SET"
                                                                    + " status = 'SENT' WHERE"
                                                                    + " user_id = ?",
                                                            user);
                                                    jdbc.update(
                                                            "DELETE FROM notification_deliveries"
                                                                    + " WHERE user_id = ?",
                                                            user);
                                                    jdbc.update(
                                                            "UPDATE instance_settings SET"
                                                                    + " notifications_lan_hosts ="
                                                                    + " ARRAY['ntfy.lan'] WHERE id"
                                                                    + " = 1");
                                                    status.setRollbackOnly();
                                                }))
                .doesNotThrowAnyException();
    }

    @Test
    void andTheConstraintsItCannotDropStillRefuseBadData() {
        // The point of the whole arrangement, in one assertion: a CHECK the connection cannot drop
        // is a CHECK that holds. Five digits in `last_four` would be a full-ish account number
        // (ADR-0028).
        assertThatThrownBy(
                        () ->
                                new JdbcTemplate(dataSource)
                                        .update(
                                                """
                                                INSERT INTO accounts (id, household_id, name, type,
                                                    currency, opening_balance, last_four)
                                                VALUES (?, ?, 'Current', 'CHECKING', 'GBP', 0,
                                                    '98765')
                                                """,
                                                UUID.randomUUID(),
                                                UUID.randomUUID()))
                .hasMessageContaining("ck_accounts_last_four");
    }

    // --------------------------------------------------------------------------------- plumbing

    // ------------------------------------------------------------------- what System health reads

    @Test
    void systemHealthReadsSizesAndCountsAsTheRestrictedRole() {
        // ADR-0070. The owner could read all of this; the point is that the role that serves
        // requests can, without a grant beyond V10's. pg_database_size needs CONNECT on the
        // database, pg_total_relation_size no privilege on the table, count(*) SELECT.
        TransactionTemplate readOnly = new TransactionTemplate(transactionManager);
        readOnly.setReadOnly(true);

        readOnly.executeWithoutResult(
                status -> {
                    assertThat(
                                    new JdbcTemplate(dataSource)
                                            .queryForObject("SELECT current_user", String.class))
                            .isEqualTo(APP_ROLE);
                    healthQueries.limitStatementTime();
                    assertThat(healthQueries.databaseSizeBytes()).isPositive();
                    assertThat(healthQueries.largestTables(5))
                            .hasSize(5)
                            .allSatisfy(table -> assertThat(table.bytes()).isPositive());
                    assertThat(healthQueries.rowCounts()).hasSize(CountedTable.values().length);
                    assertThat(healthQueries.serverVersion()).startsWith("16.");
                });
    }

    @Test
    void theSchemasLastMigrationIsKnownWithoutTheRuntimeReadingItsHistory() {
        // The runtime cannot read flyway_schema_history (cannotRewriteTheSchemasOwnHistory and
        // V10's REVOKE ALL), so System health has what Flyway reported as the owner, at start-up.
        assertThatThrownBy(() -> execute("SELECT count(*) FROM flyway_schema_history"))
                .isInstanceOf(SQLException.class)
                .satisfies(e -> assertThat(sqlState(e)).isEqualTo("42501"));

        String latest =
                new JdbcTemplate(ownerDataSource())
                        .queryForObject(
                                "SELECT version FROM flyway_schema_history WHERE success"
                                        + " ORDER BY installed_rank DESC LIMIT 1",
                                String.class);
        assertThat(schemaAtStartup.schema()).get().extracting("version").isEqualTo(latest);
    }

    private void execute(String sql) throws SQLException {
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private DataSource ownerDataSource() {
        DriverManagerDataSource owner =
                new DriverManagerDataSource(
                        POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        owner.setDriverClassName("org.postgresql.Driver");
        return owner;
    }

    private static String sqlState(Throwable e) {
        return e instanceof SQLException sql ? sql.getSQLState() : null;
    }
}
