package com.budgetowl.persistence;

import static com.budgetowl.persistence.PayoffPlanExtraUpgradeIT.connect;
import static com.budgetowl.persistence.PayoffPlanExtraUpgradeIT.container;
import static com.budgetowl.persistence.PayoffPlanExtraUpgradeIT.debt;
import static com.budgetowl.persistence.PayoffPlanExtraUpgradeIT.household;
import static com.budgetowl.persistence.PayoffPlanExtraUpgradeIT.migrate;
import static com.budgetowl.persistence.PayoffPlanExtraUpgradeIT.plan;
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
 * An instance upgrading across {@code V24} keeps every debt as it was and gives each the type its
 * kind implies: the demo household's card becomes a credit card and its two loans become other
 * loans, because nothing stored says which loan each one is.
 */
class DebtTypeUpgradeIT {

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-0000-0000-0000000000b1");

    /** Every column but the new one, so the upgrade can be shown to have touched nothing else. */
    private static final String ROWS_WITHOUT_TYPE =
            "SELECT (to_jsonb(d) - 'type')::text FROM debts d ORDER BY name";

    @Test
    void theDemoDebtsKeepTheirRowsAndTakeTheirKindsType() throws SQLException {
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
                        "Car loan",
                        "INSTALLMENT",
                        "USD",
                        "6.400",
                        "342.00",
                        "18400.00");
                debt(
                        owner,
                        HOUSEHOLD,
                        "Student loan",
                        "INSTALLMENT",
                        "USD",
                        "4.500",
                        "118.00",
                        "9650.00");
                plan(owner, HOUSEHOLD, "905.00");
                owner.commit();
            }
            JdbcTemplate jdbc =
                    new JdbcTemplate(
                            new DriverManagerDataSource(
                                    postgres.getJdbcUrl(),
                                    postgres.getUsername(),
                                    postgres.getPassword()));
            List<String> before = jdbc.queryForList(ROWS_WITHOUT_TYPE, String.class);

            // V24 itself: a later migration's columns are that migration's own test's business.
            migrate(postgres, "24");

            assertThat(jdbc.queryForList(ROWS_WITHOUT_TYPE, String.class)).isEqualTo(before);
            assertThat(
                            jdbc.queryForList(
                                    "SELECT name || ' ' || kind || ' ' || type FROM debts"
                                            + " ORDER BY name",
                                    String.class))
                    .containsExactly(
                            "Car loan INSTALLMENT OTHER",
                            "Student loan INSTALLMENT OTHER",
                            "Visa CREDIT_CARD CREDIT_CARD");

            // A card upgraded this way can be re-typed as the other revolving type, and a loan
            // cannot: the constraint maps both revolving types to the card kind.
            jdbc.update("UPDATE debts SET type = 'LINE_OF_CREDIT' WHERE name = 'Visa'");
            org.assertj.core.api.Assertions.assertThatThrownBy(
                            () ->
                                    jdbc.update(
                                            "UPDATE debts SET type = 'LINE_OF_CREDIT'"
                                                    + " WHERE name = 'Car loan'"))
                    .hasMessageContaining("ck_debts_type_kind");
        }
    }
}
