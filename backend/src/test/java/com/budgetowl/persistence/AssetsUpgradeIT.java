package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.asset.service.AssetService;
import com.budgetowl.asset.service.AssetViews.NetWorthView;
import com.budgetowl.asset.service.NetWorthService;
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
 * An existing install upgrading across {@code V40}–{@code V42} (docs/features/assets.md): live
 * metal prices are off, there are no assets, and net worth is the demo household's debts,
 * unchanged.
 *
 * <p>The database is migrated to {@code V23}, given the demo household's three debts as an instance
 * from before the debt types stored them, and then upgraded through every later migration by the
 * application's own start-up.
 */
@SpringBootTest
class AssetsUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "23");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            PayoffPlanExtraUpgradeIT.debt(
                    owner, DEMO, "Visa", "CREDIT_CARD", "USD", "22.900", "185.00", "6180.00");
            PayoffPlanExtraUpgradeIT.debt(
                    owner, DEMO, "Car loan", "INSTALLMENT", "USD", "6.400", "342.00", "10650.00");
            PayoffPlanExtraUpgradeIT.debt(
                    owner,
                    DEMO,
                    "Student loan",
                    "INSTALLMENT",
                    "USD",
                    "4.500",
                    "118.00",
                    "9650.00");
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V23 database", e);
        }
    }

    @Autowired private NetWorthService netWorth;
    @Autowired private AssetService assets;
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
    void live_metal_prices_are_off_and_nothing_is_stored() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT metal_prices_enabled FROM instance_settings",
                                Boolean.class))
                .isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM metal_prices", Long.class)).isZero();
    }

    @Test
    void there_are_no_assets_and_net_worth_is_what_the_debts_already_said() {
        NetWorthView worth = netWorth.netWorth(OWNER);

        assertThat(assets.list(OWNER, null, 0, 50).totalElements()).isZero();
        assertThat(worth.assetCount()).isZero();
        assertThat(worth.assets().amount()).isEqualByComparingTo("0");
        assertThat(worth.accounts().amount()).isEqualByComparingTo("0");
        assertThat(worth.debts().amount()).isEqualByComparingTo("26480.00");
        assertThat(worth.netWorth().amount()).isEqualByComparingTo("-26480.00");
        assertThat(worth.trend()).isEmpty();
    }
}
