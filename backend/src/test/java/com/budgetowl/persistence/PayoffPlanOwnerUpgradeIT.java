package com.budgetowl.persistence;

import static com.budgetowl.persistence.PayoffPlanExtraUpgradeIT.connect;
import static com.budgetowl.persistence.PayoffPlanExtraUpgradeIT.container;
import static com.budgetowl.persistence.PayoffPlanExtraUpgradeIT.debt;
import static com.budgetowl.persistence.PayoffPlanExtraUpgradeIT.household;
import static com.budgetowl.persistence.PayoffPlanExtraUpgradeIT.migrate;
import static com.budgetowl.persistence.PayoffPlanExtraUpgradeIT.payment;
import static com.budgetowl.persistence.PayoffPlanExtraUpgradeIT.plan;
import static com.budgetowl.persistence.PayoffPlanExtraUpgradeIT.snapshot;
import static com.budgetowl.persistence.PayoffPlanExtraUpgradeIT.update;
import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.debt.service.PayoffPlanService;
import com.budgetowl.debt.service.PlanView;
import java.sql.Connection;
import java.sql.SQLException;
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
 * The owner's instance upgrading across {@code V23}: $100 a month against minimums of $35.02 +
 * $125. A total below the minimums planned nothing and was the extra entered as a total, so it
 * becomes $100 on top of them, and the plan asks for $260.02.
 *
 * <p>Its archived, settled and cleared debts, and one in another currency, are not minimums the
 * plan ranks. The settled one was paid off before the upgrade, which the $100 was chosen with, so
 * it frees nothing; a debt paid off after it does.
 */
@SpringBootTest
class PayoffPlanOwnerUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a2");
    private static final UUID OWNERS = UUID.fromString("00000000-0000-0000-0000-0000000000b2");

    private static final UUID CARD;

    static {
        POSTGRES.start();
        migrate(POSTGRES, "21");
        try (Connection owner = connect(POSTGRES)) {
            owner.setAutoCommit(false);
            household(owner, OWNER, "owner@example.com", OWNERS, "Owner");
            CARD = debt(owner, OWNERS, "Card", "CREDIT_CARD", "USD", "24.990", "35.02", "1200.00");
            debt(owner, OWNERS, "Loan", "INSTALLMENT", "USD", "8.000", "125.00", "3000.00");
            UUID archived = debt(owner, OWNERS, "Old", "CREDIT_CARD", "USD", "20", "40", "900");
            update(owner, "UPDATE debts SET archived = true WHERE id = ?", archived);
            UUID settled = debt(owner, OWNERS, "Store", "CREDIT_CARD", "USD", "29", "25", "300");
            update(owner, "UPDATE debts SET paid_off_at = now() WHERE id = ?", settled);
            UUID cleared = debt(owner, OWNERS, "Phone", "INSTALLMENT", "USD", "0", "30", "60");
            payment(owner, OWNERS, cleared, "60.00");
            debt(owner, OWNERS, "Euro card", "CREDIT_CARD", "EUR", "18", "60", "800");
            plan(owner, OWNERS, "100.00");
            snapshot(owner, OWNERS, "100.00", "2027-06-01", "0.00");
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V21 database", e);
        }
    }

    @Autowired private PayoffPlanService plans;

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
    void theHundredIsTheExtraOnTopOfTheMinimumsAndTheRowSaysSo() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT extra_amount::text || ' ' || monthly_amount::text"
                                        + " FROM payoff_plans",
                                String.class))
                .isEqualTo("100.0000 260.0200");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT monthly_amount::text FROM payoff_plan_snapshots",
                                String.class))
                .isEqualTo("100.0000");

        PlanView plan = plans.plan(OWNER);
        assertThat(plan.extraAmount().amount()).isEqualByComparingTo("100.00");
        assertThat(plan.minimums().amount()).isEqualByComparingTo("160.02");
        assertThat(plan.freedAmount().amount()).isEqualByComparingTo("0");
        assertThat(plan.monthlyAmount().amount()).isEqualByComparingTo("260.02");
    }

    @Test
    void aDebtPaidOffAfterTheUpgradeKeepsItsMinimumInThePlan() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("UPDATE debts SET paid_off_at = now() WHERE id = ?", CARD);
        try {
            PlanView plan = plans.plan(OWNER);

            assertThat(plan.minimums().amount()).isEqualByComparingTo("125.00");
            assertThat(plan.freedAmount().amount()).isEqualByComparingTo("35.02");
            assertThat(plan.freedFrom())
                    .extracting(PlanView.FreedMinimum::name)
                    .containsExactly("Card");
            assertThat(plan.monthlyAmount().amount()).isEqualByComparingTo("260.02");
        } finally {
            jdbc.update("UPDATE debts SET paid_off_at = NULL WHERE id = ?", CARD);
        }
    }
}
