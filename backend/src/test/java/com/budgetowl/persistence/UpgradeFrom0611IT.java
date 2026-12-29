package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.account.service.AccountService;
import com.budgetowl.rule.service.RuleService;
import com.budgetowl.rule.service.RuleViews.RuleView;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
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
 * The live install's upgrade, whole: 0.6.11 (last migration {@code V67}) through 0.7.0 ({@code
 * V68}–{@code V83}; there is no {@code V70}) to this release ({@code V84}–{@code V91}; there is no
 * {@code V86}), on a household shaped like the demo one (non-negotiable 11). An install that
 * skipped 0.7.0 takes every one of them in one start-up, and every later release's too: the
 * migrations it must apply are read from the files on the classpath, so a new one needs no edit.
 *
 * <p>The per-migration {@code *UpgradeIT}s each seed what their one migration touches. This one
 * seeds everything the previous release can hold at once — balances in two currencies, a transfer,
 * a paycheck received, bills paid with Paid from, envelope entries, a goal contribution that moved
 * money, debt payments (one through its bill, one a card payment), a card item paid by that card
 * payment, a completed check-in, its "always file here" payee rules and a balance correction — from
 * {@code db/upgrade/demo-household-v67.sql}, and then lets the application's own start-up migrate
 * it, as {@code deploy/upgrade.sh} does.
 *
 * <p>Before the upgrade it records, with Flyway alone at {@code V67}: every account's balance by
 * the application's own formula, every table's row count, and a digest of every row over the
 * columns {@code V67} has. After it, every one of those must be what it was. The only backfill is
 * {@code V81}'s, which numbers the payee rules in a column of its own, so the only new data an
 * existing install has is that order and each migration's defaults, which the remaining cases
 * assert one migration at a time.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class UpgradeFrom0611IT {

    private static final PostgreSQLContainer<?> POSTGRES = UpgradeDatabase.container();

    private static final UUID ALEX = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID CHECKING = UUID.fromString("a0000000-0000-4000-8000-000000000001");
    private static final UUID EMERGENCY_FUND =
            UUID.fromString("a0000000-0000-4000-8000-000000000002");
    private static final UUID TRAVEL_CARD = UUID.fromString("a0000000-0000-4000-8000-000000000003");
    private static final UUID BERLIN_SAVINGS =
            UUID.fromString("a0000000-0000-4000-8000-000000000004");
    private static final UUID OLD_JOINT = UUID.fromString("a0000000-0000-4000-8000-000000000005");

    /**
     * An account's balance as the application derives it: the opening balance plus every row in it,
     * whatever its status ({@code TransactionRepository.totalsByAccount}, read by {@code
     * AccountService}). A balance correction is a row, so it counts.
     */
    private static final String BALANCES =
            """
            SELECT a.id, a.opening_balance + coalesce(sum(t.amount), 0)
              FROM accounts a
              LEFT JOIN transactions t ON t.account_id = a.id AND t.household_id = a.household_id
             GROUP BY a.id, a.opening_balance
            """;

    /** Tables that are not household data, or that start-up rewrites as a matter of course. */
    private static final List<String> NOT_COMPARED =
            List.of("flyway_schema_history", "spring_session", "spring_session_attributes");

    private static final Map<UUID, BigDecimal> BALANCES_BEFORE = new TreeMap<>();
    private static final Map<String, Long> COUNTS_BEFORE = new TreeMap<>();
    private static final Map<String, String> DIGESTS_BEFORE = new TreeMap<>();
    private static final Map<String, List<String>> V67_COLUMNS = new LinkedHashMap<>();

    static {
        POSTGRES.start();
        UpgradeDatabase.migrate(POSTGRES, "67");
        try (Connection owner = UpgradeDatabase.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            UpgradeDatabase.script(owner, "db/upgrade/demo-household-v67.sql");
            owner.commit();
            readColumns(owner);
            for (Map.Entry<UUID, BigDecimal> balance : balances(owner).entrySet()) {
                BALANCES_BEFORE.put(balance.getKey(), balance.getValue());
            }
            for (String table : V67_COLUMNS.keySet()) {
                COUNTS_BEFORE.put(table, count(owner, table));
                DIGESTS_BEFORE.put(table, digest(owner, table));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V67 database", e);
        }
    }

    @Autowired private AccountService accounts;
    @Autowired private RuleService rules;
    @Autowired private DataSource dataSource;

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }

    // ------------------------------------------------------------------------ the upgrade itself

    @Test
    void start_up_applies_every_migration_of_this_release_and_nothing_fails() {
        List<String> applied =
                jdbc().queryForList(
                                "SELECT version FROM flyway_schema_history"
                                        + " WHERE success AND version::int > 67"
                                        + " ORDER BY installed_rank",
                                String.class);

        List<String> expected = UpgradeDatabase.migrationVersionsFrom(68);
        assertThat(expected)
                .as("every migration after 0.6.11's V67, read from the classpath")
                .startsWith("68", "69", "71")
                .contains("91", "99", "100")
                .as("the numbers never used stay unused")
                .doesNotContain("70", "86");
        assertThat(applied).containsExactlyElementsOf(expected);
        assertThat(
                        jdbc().queryForObject(
                                        "SELECT count(*) FROM flyway_schema_history"
                                                + " WHERE NOT success",
                                        Long.class))
                .isZero();
    }

    // ------------------------------------------------------------ existing rows mean what they
    // meant

    @Test
    void every_account_balance_is_the_one_it_had_before_the_upgrade() throws SQLException {
        Map<UUID, BigDecimal> after;
        try (Connection connection = dataSource.getConnection()) {
            after = balances(connection);
        }

        assertThat(after.keySet()).isEqualTo(BALANCES_BEFORE.keySet());
        after.forEach(
                (account, balance) ->
                        assertThat(balance)
                                .as("balance of %s", account)
                                .isEqualByComparingTo(BALANCES_BEFORE.get(account)));
    }

    @Test
    void the_application_shows_every_account_at_the_demo_balance() {
        // Worked by hand from the seed, so a change to the formula itself shows here too.
        assertThat(accounts.get(ALEX, CHECKING).balance().amount()).isEqualByComparingTo("1362.55");
        assertThat(accounts.get(ALEX, EMERGENCY_FUND).balance().amount())
                .isEqualByComparingTo("6270.42");
        assertThat(accounts.get(ALEX, TRAVEL_CARD).balance().amount())
                .isEqualByComparingTo("-187.86");
        assertThat(accounts.get(ALEX, BERLIN_SAVINGS).balance().amount())
                .isEqualByComparingTo("1196.67");
        assertThat(accounts.get(ALEX, BERLIN_SAVINGS).balance().currency().getCurrencyCode())
                .isEqualTo("EUR");
        assertThat(accounts.get(ALEX, OLD_JOINT).balance().amount()).isEqualByComparingTo("84.60");
    }

    @Test
    void every_table_the_previous_release_had_holds_the_rows_it_held() {
        Map<String, Long> after = new TreeMap<>();
        for (String table : COUNTS_BEFORE.keySet()) {
            after.put(table, jdbc().queryForObject("SELECT count(*) FROM " + table, Long.class));
        }

        assertThat(after).isEqualTo(COUNTS_BEFORE);
        assertThat(COUNTS_BEFORE.get("transactions")).isEqualTo(17L);
    }

    @Test
    void every_existing_row_keeps_every_value_the_previous_release_wrote() throws SQLException {
        Map<String, String> after = new TreeMap<>();
        try (Connection connection = dataSource.getConnection()) {
            for (String table : DIGESTS_BEFORE.keySet()) {
                after.put(table, digest(connection, table));
            }
        }

        assertThat(after).isEqualTo(DIGESTS_BEFORE);
        assertThat(after).containsKeys("transactions", "debt_payments", "check_in_answers");
    }

    @Test
    void every_money_item_still_owns_the_ledger_row_it_recorded() {
        // item | its row's account | its row's amount | whether undo removes the row (ADR-0045)
        List<String> links =
                jdbc().queryForList(
                                """
                                SELECT 'paycheck ' || r.pay_date || ' ' || t.account_id || ' '
                                       || t.amount || ' ' || r.recorded_transaction
                                  FROM income_receipts r JOIN transactions t ON t.id = r.transaction_id
                                UNION ALL
                                SELECT 'bill ' || o.due_date || ' ' || t.account_id || ' '
                                       || t.amount || ' ' || o.recorded_transaction
                                  FROM bill_occurrences o JOIN transactions t ON t.id = o.transaction_id
                                UNION ALL
                                SELECT 'goal ' || g.contributed_on || ' ' || t.account_id || ' '
                                       || t.amount || ' ' || g.recorded_transaction
                                  FROM goal_contributions g JOIN transactions t ON t.id = g.transaction_id
                                UNION ALL
                                SELECT 'debt ' || p.paid_date || ' ' || t.account_id || ' '
                                       || t.amount || ' ' || p.recorded_transaction
                                  FROM debt_payments p JOIN transactions t ON t.id = p.transaction_id
                                UNION ALL
                                SELECT 'envelope ' || e.date || ' ' || t.account_id || ' '
                                       || t.amount || ' ' || e.recorded_transaction
                                  FROM envelope_entries e JOIN transactions t ON t.id = e.transaction_id
                                UNION ALL
                                SELECT 'card item ' || i.date || ' paid ' || c.amount || ' by '
                                       || p.amount || ' on ' || p.account_id
                                  FROM card_item_payments c
                                  JOIN transactions i ON i.id = c.item_id
                                  JOIN transactions p ON p.id = c.payment_id
                                ORDER BY 1
                                """,
                                String.class);

        String checking = CHECKING.toString();
        String card = TRAVEL_CARD.toString();
        assertThat(links)
                .containsExactly(
                        "bill 2026-08-01 " + checking + " -1450.0000 true",
                        "bill 2026-08-12 " + checking + " -45.0000 true",
                        "bill 2026-08-15 " + checking + " -350.0000 true",
                        "card item 2026-08-05 paid 62.0000 by 100.0000 on " + card,
                        "debt 2026-08-11 " + card + " 100.0000 false",
                        "debt 2026-08-15 " + checking + " -350.0000 false",
                        "envelope 2026-08-04 " + checking + " -84.2000 false",
                        "goal 2026-08-10 " + EMERGENCY_FUND + " 150.0000 true",
                        "paycheck 2026-08-01 " + checking + " 2400.0000 true");
    }

    @Test
    void plan_items_still_point_at_the_accounts_and_bills_they_named() {
        List<String> links =
                jdbc().queryForList(
                                """
                                SELECT 'bill ' || name || ' paid from ' || paid_from_account_id
                                  FROM bills
                                UNION ALL
                                SELECT 'income ' || name || ' into ' || account_id FROM income_sources
                                UNION ALL
                                SELECT 'goal ' || name || ' in ' || account_id FROM goals
                                UNION ALL
                                SELECT 'debt ' || name || ' account ' || coalesce(account_id::text, '-')
                                       || ' bill ' || coalesce(bill_id::text, '-')
                                  FROM debts
                                ORDER BY 1
                                """,
                                String.class);

        assertThat(links)
                .containsExactly(
                        "bill Car payment paid from " + CHECKING,
                        "bill Phone paid from " + CHECKING,
                        "bill Rent paid from " + CHECKING,
                        "debt Car loan account - bill b1000000-0000-4000-8000-000000000003",
                        "debt Travel Card account " + TRAVEL_CARD + " bill -",
                        "goal Summer trip in " + EMERGENCY_FUND,
                        "income Salary into " + CHECKING);
    }

    @Test
    void the_balance_correction_is_still_a_balance_correction() {
        assertThat(
                        jdbc().queryForList(
                                        "SELECT account_id FROM transactions WHERE balance_correction",
                                        UUID.class))
                .containsExactly(EMERGENCY_FUND);
    }

    // ---------------------------------------------- what each migration adds, and nothing more

    @Test
    void v68_leaves_the_install_with_no_bank_connection_and_nothing_synced() {
        assertThat(rows("bank_connections")).isZero();
        assertThat(rows("bank_account_links")).isZero();
        assertThat(rows("bank_opened_accounts")).isZero();
        assertThat(rows("bank_seen_transactions")).isZero();
        assertThat(rows("bank_pending_matches")).isZero();
        assertThat(rows("connection_acknowledgements")).isZero();
        assertThat(
                        jdbc().queryForObject(
                                        "SELECT count(*) FROM transactions"
                                                + " WHERE external_id LIKE 'sfin1:%'",
                                        Long.class))
                .isZero();
    }

    @Test
    void v69_gives_no_row_a_payee_or_category_to_restore() {
        assertThat(
                        jdbc().queryForObject(
                                        "SELECT count(*) FROM transactions WHERE unpaired_payee_id"
                                                + " IS NOT NULL OR unpaired_category_id IS NOT NULL",
                                        Long.class))
                .isZero();
    }

    @Test
    void v71_gives_no_bill_an_end_date() {
        assertThat(
                        jdbc().queryForObject(
                                        "SELECT count(*) FROM bills WHERE end_date IS NOT NULL",
                                        Long.class))
                .isZero();
    }

    @Test
    void v72_gives_no_debt_a_limit_of_its_own_and_writes_no_usage_settings() {
        assertThat(
                        jdbc().queryForObject(
                                        "SELECT count(*) FROM debts WHERE credit_limit IS NOT NULL",
                                        Long.class))
                .isZero();
        assertThat(rows("card_usage_settings")).isZero();
    }

    @Test
    void v73_dismisses_no_tip() {
        assertThat(rows("dismissed_tips")).isZero();
    }

    @Test
    void v74_keeps_every_asset_as_it_was_and_every_value_entry_manual() {
        assertThat(jdbc().queryForList("SELECT kind || ' ' || valuation FROM assets", String.class))
                .containsExactly("VEHICLE MANUAL");
        assertThat(jdbc().queryForList("SELECT DISTINCT source FROM asset_values", String.class))
                .containsExactly("MANUAL");
    }

    @Test
    void v74_adds_no_investment_and_leaves_security_prices_off() {
        assertThat(rows("investment_positions")).isZero();
        assertThat(rows("investment_entries")).isZero();
        assertThat(rows("investment_prices")).isZero();
        assertThat(rows("security_prices")).isZero();
        assertThat(
                        jdbc().queryForObject(
                                        "SELECT security_prices_enabled FROM instance_settings",
                                        Boolean.class))
                .isFalse();
    }

    @Test
    void v75_links_no_bank_account_to_an_investment() {
        assertThat(rows("bank_investment_links")).isZero();
    }

    @Test
    void v76_records_no_cash_back_and_gives_no_card_a_rate() {
        assertThat(rows("card_cash_backs")).isZero();
        assertThat(
                        jdbc().queryForObject(
                                        "SELECT count(*) FROM accounts WHERE cash_back_rate IS NOT NULL",
                                        Long.class))
                .isZero();
    }

    @Test
    void v77_has_no_home_follow_the_house_price_index_and_leaves_it_off() {
        assertThat(
                        jdbc().queryForObject(
                                        "SELECT count(*) FROM assets WHERE estimate IS NOT NULL"
                                                + " OR index_area IS NOT NULL OR index_held_back",
                                        Long.class))
                .isZero();
        assertThat(rows("house_price_index_places")).isZero();
        assertThat(rows("house_price_index_values")).isZero();
        assertThat(
                        jdbc().queryForObject(
                                        "SELECT house_price_index_enabled FROM instance_settings",
                                        Boolean.class))
                .isFalse();
    }

    @Test
    void v78_gives_the_car_no_details_or_estimate_and_leaves_vin_lookup_off() {
        assertThat(
                        jdbc().queryForObject(
                                        """
                                        SELECT count(*) FROM assets
                                         WHERE model_year IS NOT NULL OR vehicle_make IS NOT NULL
                                            OR vehicle_vin IS NOT NULL OR purchase_price IS NOT NULL
                                            OR estimate_rate IS NOT NULL
                                            OR estimate_start_value IS NOT NULL
                                        """,
                                        Long.class))
                .isZero();
        assertThat(
                        jdbc().queryForObject(
                                        "SELECT vin_lookup_enabled FROM instance_settings",
                                        Boolean.class))
                .isFalse();
        // The car's value is still the one typed, and still the only entry.
        assertThat(
                        jdbc().queryForList(
                                        "SELECT value || ' ' || source FROM asset_values",
                                        String.class))
                .containsExactly("14200.0000 MANUAL");
    }

    @Test
    void v79_sets_up_no_notification_for_anyone_and_leaves_them_off() {
        assertThat(rows("notification_settings")).isZero();
        assertThat(rows("notification_deliveries")).isZero();
        assertThat(
                        jdbc().queryForObject(
                                        "SELECT notifications_enabled FROM instance_settings",
                                        Boolean.class))
                .isFalse();
    }

    @Test
    void v80_makes_no_calendar_link_and_leaves_them_off() {
        assertThat(rows("calendar_feeds")).isZero();
        assertThat(
                        jdbc().queryForObject(
                                        "SELECT calendar_feeds_enabled FROM instance_settings",
                                        Boolean.class))
                .isFalse();
    }

    @Test
    void v81_makes_each_always_file_here_answer_a_rule_in_the_old_lists_order() {
        List<RuleView> carried = rules.list(ALEX);

        // The categories page listed them by payee name; the ids were the other way round.
        assertThat(carried)
                .extracting(
                        rule ->
                                rule.position()
                                        + " "
                                        + rule.matchKind()
                                        + " "
                                        + rule.matchText()
                                        + " -> "
                                        + rule.categoryName()
                                        + " rename "
                                        + rule.renameTo())
                .containsExactly(
                        "0 EXACT Corner Market -> Groceries rename null",
                        "1 EXACT Trattoria Roma -> Eating Out rename null");
        assertThat(carried)
                .extracting(RuleView::payeeId)
                .containsExactly(
                        UUID.fromString("b0000000-0000-4000-8000-000000000001"),
                        UUID.fromString("b0000000-0000-4000-8000-000000000002"));
        assertThat(rows("rule_runs")).isZero();
        assertThat(rows("rule_run_rows")).isZero();
    }

    @Test
    void v82_dismisses_no_recurring_charge() {
        assertThat(rows("recurring_dismissals")).isZero();
    }

    @Test
    void v83_marks_no_paycheck_as_a_fill_so_unlinking_its_deposit_works_as_before() {
        assertThat(
                        jdbc().queryForList(
                                        "SELECT received_amount || ' ' || recorded_transaction || ' '"
                                                + " || coalesce(received_before_fill::text, '-')"
                                                + " FROM income_receipts",
                                        String.class))
                .containsExactly("2400.0000 true -");
    }

    // ------------------------------------------------------------------------------ helpers

    private JdbcTemplate jdbc() {
        return new JdbcTemplate(dataSource);
    }

    private long rows(String table) {
        return jdbc().queryForObject("SELECT count(*) FROM " + table, Long.class);
    }

    /** The public tables at V67 and their columns, in order: what a digest covers. */
    private static void readColumns(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rows =
                        statement.executeQuery(
                                """
                                SELECT c.table_name, c.column_name
                                  FROM information_schema.columns c
                                  JOIN information_schema.tables t
                                    ON t.table_schema = c.table_schema
                                   AND t.table_name = c.table_name
                                 WHERE c.table_schema = 'public' AND t.table_type = 'BASE TABLE'
                                 ORDER BY c.table_name, c.ordinal_position
                                """)) {
            while (rows.next()) {
                String table = rows.getString(1);
                if (!NOT_COMPARED.contains(table)) {
                    V67_COLUMNS
                            .computeIfAbsent(table, ignored -> new ArrayList<>())
                            .add(rows.getString(2));
                }
            }
        }
    }

    private static Map<UUID, BigDecimal> balances(Connection connection) throws SQLException {
        Map<UUID, BigDecimal> balances = new TreeMap<>();
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(BALANCES)) {
            while (rows.next()) {
                balances.put(rows.getObject(1, UUID.class), rows.getBigDecimal(2));
            }
        }
        return balances;
    }

    private static long count(Connection connection, String table) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT count(*) FROM " + table)) {
            rows.next();
            return rows.getLong(1);
        }
    }

    /**
     * An order-independent digest of every row of {@code table}, over the columns it had at V67
     * only: a column a later migration added is not part of what the previous release wrote. The
     * table and column names come from the catalogue, never from input.
     */
    private static String digest(Connection connection, String table) throws SQLException {
        StringBuilder columns = new StringBuilder();
        for (String column : V67_COLUMNS.get(table)) {
            if (!columns.isEmpty()) {
                columns.append(", ");
            }
            columns.append('"').append(column).append('"');
        }
        String sql =
                "SELECT md5(coalesce(string_agg(r, E'\\n' ORDER BY r), '')) FROM (SELECT ROW("
                        + columns
                        + ")::text AS r FROM "
                        + table
                        + ") x";
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(sql)) {
            rows.next();
            return rows.getString(1);
        }
    }
}
