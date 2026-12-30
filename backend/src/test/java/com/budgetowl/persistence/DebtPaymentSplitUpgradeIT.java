package com.budgetowl.persistence;

import static com.budgetowl.persistence.PayoffPlanExtraUpgradeIT.debt;
import static com.budgetowl.persistence.PayoffPlanExtraUpgradeIT.plan;
import static com.budgetowl.persistence.UpgradeDatabase.connect;
import static com.budgetowl.persistence.UpgradeDatabase.container;
import static com.budgetowl.persistence.UpgradeDatabase.household;
import static com.budgetowl.persistence.UpgradeDatabase.migrate;
import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An instance upgrading across {@code V24} and {@code V26} keeps every debt as it was: no escrow,
 * no insurance, no fees, no extra of its own, and an unconfirmed split, so a bill above a minimum
 * counts nothing extra until the household answers (ADR-0047). That no payoff month moves until
 * then is asserted through the application in {@code DebtBillCadenceIT}.
 */
class DebtPaymentSplitUpgradeIT {

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-0000-0000-0000000000b1");

    private static final List<String> NEW_COLUMNS =
            List.of(
                    "escrow_per_payment",
                    "insurance_per_payment",
                    "fees_per_payment",
                    "extra_per_month",
                    "bill_split_confirmed",
                    "type",
                    "balance_from_account",
                    "original_term_months",
                    "no_roll_over",
                    "pay_url",
                    "credit_limit",
                    "replaces_debt_id",
                    "archived_at");

    @Test
    void theDemoDebtsKeepTheirRowsAndCarryNothingNew() throws SQLException {
        try (PostgreSQLContainer<?> postgres = container()) {
            postgres.start();
            migrate(postgres, "23");
            try (Connection owner = connect(postgres)) {
                owner.setAutoCommit(false);
                household(owner, OWNER, "ada@example.com", HOUSEHOLD, "Demo");
                debt(owner, HOUSEHOLD, "Visa", "CREDIT_CARD", "USD", "22.900", "185.00", "6180.00");
                debt(
                        owner,
                        HOUSEHOLD,
                        "Mortgage",
                        "INSTALLMENT",
                        "USD",
                        "5.625",
                        "1346.68",
                        "218454.93");
                plan(owner, HOUSEHOLD, "1531.68");
                owner.commit();
            }
            JdbcTemplate jdbc =
                    new JdbcTemplate(
                            new DriverManagerDataSource(
                                    postgres.getJdbcUrl(),
                                    postgres.getUsername(),
                                    postgres.getPassword()));
            String withoutNew =
                    "SELECT (to_jsonb(d) - string_to_array(?, ','))::text FROM debts d ORDER BY name";
            String newColumns = String.join(",", NEW_COLUMNS);
            List<String> before = jdbc.queryForList(withoutNew, String.class, newColumns);

            migrate(postgres, "latest");

            assertThat(jdbc.queryForList(withoutNew, String.class, newColumns)).isEqualTo(before);
            assertThat(
                            jdbc.queryForList(
                                    "SELECT name || ' ' || coalesce(escrow_per_payment::text, '-')"
                                            + " || ' ' || coalesce(insurance_per_payment::text, '-')"
                                            + " || ' ' || coalesce(fees_per_payment::text, '-')"
                                            + " || ' ' || coalesce(extra_per_month::text, '-')"
                                            + " || ' ' || bill_split_confirmed"
                                            + " FROM debts ORDER BY name",
                                    String.class))
                    .containsExactly("Mortgage - - - - false", "Visa - - - - false");
        }
    }
}
