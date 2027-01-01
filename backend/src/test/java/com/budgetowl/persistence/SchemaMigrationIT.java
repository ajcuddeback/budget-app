package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Every migration applies cleanly to an empty database, and the JPA mappings validate against what
 * they produce.
 *
 * <p>The validation half needs no assertion of its own: {@code ddl-auto: validate} runs at startup
 * in every environment (ADR-0007), so an entity that disagrees with the schema fails this context
 * before a single test method runs. That is the intended behaviour in production too — the app
 * refuses to start rather than writing into a column that is not what it thinks it is.
 *
 * <p>Against real PostgreSQL 16 via Testcontainers, never H2 (ADR-0009): these migrations use
 * {@code citext}, expression indexes, partial indexes and a deferrable constraint trigger, none of
 * which H2 would have told the truth about.
 */
@SpringBootTest
class SchemaMigrationIT extends PersistenceTestBase {

    @Test
    void everyMigrationAppliedAndSucceeded() {
        List<String> applied =
                jdbc.queryForList(
                        "SELECT script FROM flyway_schema_history ORDER BY installed_rank",
                        String.class);

        assertThat(applied)
                .containsExactly(
                        "V1__baseline.sql",
                        "V2__users.sql",
                        "V3__households.sql",
                        "V4__invitations.sql",
                        "V5__auth_tokens.sql",
                        "V6__instance_settings.sql",
                        "V7__spring_session.sql",
                        "V8__harden_auth_constraints.sql",
                        "V9__accounts.sql",
                        "V10__application_role_grants.sql",
                        "V11__categories.sql",
                        "V12__payees_and_transactions.sql",
                        "V13__envelopes.sql",
                        "V14__bills_and_income.sql",
                        "V15__transfer_constraints.sql",
                        "V16__instance_settings_version.sql",
                        "V17__debts_and_payments.sql",
                        "V18__goals.sql",
                        "V19__file_import.sql",
                        "V20__weekly_check_in.sql",
                        "V21__income_terms_and_receipts.sql",
                        "V22__plan_items_record_transactions.sql",
                        "V23__payoff_plan_extra.sql",
                        "V24__debt_types.sql",
                        "V25__card_items.sql",
                        "V26__debt_payment_split.sql",
                        "V27__debt_original_term.sql",
                        "V28__debt_no_roll_over.sql",
                        "V30__bill_start_date.sql",
                        "V31__bill_paid_from_account.sql",
                        "V32__pay_urls.sql",
                        "V40__metal_prices_setting.sql",
                        "V41__assets.sql",
                        "V42__metal_prices.sql",
                        "V43__envelope_series.sql",
                        "V44__goal_contributions_record_transfers.sql",
                        "V45__instance_time_zone.sql",
                        "V46__envelope_entries_follow_their_transaction_date.sql",
                        "V47__net_worth_history.sql",
                        "V48__debt_plan_history.sql",
                        "V49__bill_and_debt_terms.sql",
                        "V50__planned_extra_payments.sql",
                        "V51__pay_a_card.sql",
                        "V52__import_same_one_and_card_payments.sql",
                        "V53__metal_value_history.sql",
                        "V54__income_receipts_record_deposits.sql",
                        "V55__scenarios.sql",
                        "V56__debt_payments_record_spending_and_check_in_accounts.sql",
                        "V57__asset_value_entries.sql",
                        "V58__one_time_schedule.sql",
                        "V59__sell_and_buy_assets.sql",
                        "V60__idempotency_keys.sql",
                        "V61__debt_payment_plan_link.sql",
                        "V62__debt_payment_plan_link_charge.sql",
                        "V63__check_in_overdue_paid_from_or_link.sql",
                        "V64__income_name_unique_recurring_only.sql",
                        "V65__balance_correction.sql",
                        "V66__card_item_refuses_balance_correction.sql",
                        "V67__scenario_goal_changes.sql",
                        "V68__bank_connections.sql",
                        "V69__bank_row_unpaired_payee_and_category.sql",
                        "V71__bill_end_date.sql",
                        "V72__card_usage.sql",
                        "V73__dismissed_tips.sql",
                        "V74__investments.sql",
                        "V75__bank_investment_links.sql",
                        "V76__card_cash_back.sql",
                        "V77__house_price_index.sql",
                        "V78__vehicle_value_estimate.sql",
                        "V79__notifications.sql",
                        "V80__calendar_feeds.sql",
                        "V81__rules.sql",
                        "V82__recurring_dismissals.sql",
                        "V83__income_receipts_fill_restores.sql",
                        "V84__bank_connections_switch.sql",
                        "V85__transaction_splits_and_tags.sql",
                        "V87__bank_loan_links.sql",
                        "V88__investment_opening_entry.sql",
                        "V89__investment_moves.sql",
                        "V90__bank_auto_pairs.sql",
                        "V91__bill_statement_names.sql",
                        "V92__card_payment_extras.sql",
                        "V93__debt_payment_marked_its_bill.sql",
                        "V94__debt_payment_claimed_due_date.sql",
                        "V95__bill_occurrence_debt_payment_held.sql",
                        "V96__debt_payment_extra.sql",
                        "V97__bank_pending_rows_and_new_rows.sql",
                        // 0.8.2: Admin -> Logs (ADR-0090). No gap (gotchas.md).
                        "V98__app_logs.sql",
                        "V99__admin_audit_events.sql",
                        "V100__debt_payment_claim_decided.sql",
                        // 0.10.1: Follow the linked card, Remove from plan (ADR-0092).
                        "V101__debt_follows_card.sql",
                        // 0.12.0: every few months (#210).
                        "V102__every_few_months_schedule.sql",
                        // 0.12.0: a bill saves up for itself (#212, ADR-0093).
                        "V103__bill_save_up_fund.sql",
                        "V104__check_in_save_up_answer.sql");

        Integer failures =
                jdbc.queryForObject(
                        "SELECT count(*) FROM flyway_schema_history WHERE NOT success",
                        Integer.class);
        assertThat(failures).isZero();
    }

    @Autowired private EntityManagerFactory entityManagerFactory;

    @Test
    void hibernateValidatesTheSchemaAndNeverChangesIt() {
        // Legacy defect 8 (docs/domain/legacy-app.md): sequelize.sync() managed the schema. Only
        // Flyway writes it (ADR-0007); "update" or "create" here would be the same defect again.
        Object action = entityManagerFactory.getProperties().get("hibernate.hbm2ddl.auto");

        assertThat(action).hasToString("validate");
    }

    @Test
    void theApplicationRoleGrantsDoNothingWhereTheRoleDoesNotExist() {
        // ADR-0030. V10 grants DML to `budgetowl_app`, which is created in deployment and does
        // not exist on a developer's machine, in this container, or on an instance that has not
        // been reconfigured yet. The grant block is wrapped in a role-existence check so that all
        // three migrate cleanly; if that check regressed, V10 would fail here — which is the
        // point of asserting the absence rather than assuming it.
        Integer role =
                jdbc.queryForObject(
                        "SELECT count(*) FROM pg_roles WHERE rolname = 'budgetowl_app'",
                        Integer.class);
        assertThat(role).isZero();

        Integer succeeded =
                jdbc.queryForObject(
                        """
                        SELECT count(*) FROM flyway_schema_history
                         WHERE script = 'V10__application_role_grants.sql' AND success
                        """,
                        Integer.class);
        assertThat(succeeded).isEqualTo(1);

        // Nothing was granted to anything else on the way past, either.
        List<String> grantees =
                jdbc.queryForList(
                        """
                        SELECT DISTINCT grantee FROM information_schema.role_table_grants
                         WHERE table_schema = 'public' AND grantee <> current_user
                        """,
                        String.class);
        assertThat(grantees).isEmpty();
    }

    @Test
    void everyTableTheFeatureNeedsExists() {
        assertThat(tableNames())
                .contains(
                        "users",
                        "households",
                        "household_members",
                        "household_invitations",
                        "auth_tokens",
                        "instance_settings",
                        "spring_session",
                        "spring_session_attributes",
                        "accounts");
    }

    @Test
    void instanceSettingsHasItsSingleRowFromFirstRun() {
        // ADR-0016: setup must complete with nothing configured beyond a database password, so the
        // row cannot be something the application has to remember to create.
        Integer rows = jdbc.queryForObject("SELECT count(*) FROM instance_settings", Integer.class);
        assertThat(rows).isEqualTo(1);
    }

    @Test
    void noColumnAnywhereUsesFloatingPoint() {
        // ADR-0006, checked against the database rather than the entities. ArchUnit stops a float
        // reaching a Java field; this stops one reaching a column, which is the half that would
        // survive a rewrite of the Java.
        List<String> floatingPoint =
                jdbc.queryForList(
                        """
                        SELECT table_name || '.' || column_name
                          FROM information_schema.columns
                         WHERE table_schema = 'public'
                           AND data_type IN ('real', 'double precision')
                        """,
                        String.class);

        assertThat(floatingPoint).isEmpty();
    }

    @Test
    void everyTimestampColumnCarriesItsTimeZone() {
        // A `timestamp without time zone` is a bug waiting for a daylight-saving boundary
        // (docs/guides/database-style.md). Spring Session's own tables use BIGINT epochs and are
        // its business, not ours.
        List<String> naive =
                jdbc.queryForList(
                        """
                        SELECT table_name || '.' || column_name
                          FROM information_schema.columns
                         WHERE table_schema = 'public'
                           AND data_type = 'timestamp without time zone'
                           AND table_name NOT LIKE 'spring_session%'
                           AND table_name <> 'flyway_schema_history'
                        """,
                        String.class);

        assertThat(naive).isEmpty();
    }

    @Test
    void everyPrimaryKeyOfAFeatureTableIsAUuid() {
        // Sequential ids leak volume and let anyone enumerate rows by incrementing a URL
        // (docs/guides/database-style.md). `instance_settings` is the documented exception: it is
        // a single row whose id is literally 1.
        List<String> nonUuid =
                jdbc.queryForList(
                        """
                        SELECT c.table_name || '.' || c.column_name
                          FROM information_schema.table_constraints tc
                          JOIN information_schema.key_column_usage k
                            ON k.constraint_name = tc.constraint_name
                          JOIN information_schema.columns c
                            ON c.table_name = k.table_name AND c.column_name = k.column_name
                         WHERE tc.constraint_type = 'PRIMARY KEY'
                           AND tc.table_schema = 'public'
                           AND c.table_name IN ('users', 'households', 'household_members',
                                                'household_invitations', 'auth_tokens',
                                                'accounts', 'categories', 'payees',
                                                'transactions', 'envelopes',
                                                'envelope_entries', 'debts', 'debt_payments',
                                                'payoff_plans', 'payoff_plan_snapshots')
                           AND c.udt_name <> 'uuid'
                        """,
                        String.class);

        assertThat(nonUuid).isEmpty();
    }

    @Test
    void everyForeignKeyIsIndexed() {
        // PostgreSQL does not index foreign keys for you, and an unindexed one turns a parent
        // delete into a sequential scan of the child table (docs/guides/database-style.md).
        List<String> unindexed =
                jdbc.queryForList(
                        """
                        SELECT con.conrelid::regclass::text || '.' || att.attname
                          FROM pg_constraint con
                          JOIN pg_attribute att
                            ON att.attrelid = con.conrelid AND att.attnum = con.conkey[1]
                         WHERE con.contype = 'f'
                           AND connamespace = 'public'::regnamespace
                           AND NOT EXISTS (
                               SELECT 1 FROM pg_index i
                                WHERE i.indrelid = con.conrelid
                                  AND i.indkey[0] = con.conkey[1])
                        """,
                        String.class);

        assertThat(unindexed).isEmpty();
    }

    private List<String> tableNames() {
        return jdbc.queryForList(
                """
                SELECT table_name FROM information_schema.tables
                 WHERE table_schema = 'public' AND table_type = 'BASE TABLE'
                """,
                String.class);
    }
}
