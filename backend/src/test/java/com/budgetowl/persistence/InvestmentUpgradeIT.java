package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.asset.service.AssetService;
import com.budgetowl.asset.service.AssetViews.AssetView;
import com.budgetowl.asset.service.NetWorthService;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An existing install upgrading across {@code V74} and {@code V75} (docs/features/assets.md,
 * "Investments (#99)"): every asset keeps its kind, valuation, value and history, every value entry
 * reads as typed, investment prices are off, and nothing is created.
 *
 * <p>The database is migrated to {@code V69}, the last version before these, given a household
 * shaped like the demo one (a home with two values, a car, a typed metal holding and a live one),
 * and then upgraded by the application's own start-up.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class InvestmentUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID HOME = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID CAR = UUID.fromString("00000000-0000-0000-0000-0000000000c2");
    private static final UUID BARS = UUID.fromString("00000000-0000-0000-0000-0000000000c4");
    private static final UUID SOVEREIGNS = UUID.fromString("00000000-0000-0000-0000-0000000000c5");

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "69");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            asset(owner, HOME, "Home", "PROPERTY", "MANUAL", null, null);
            value(owner, HOME, "380000.00", TODAY.minusDays(400));
            value(owner, HOME, "410000.00", TODAY.minusDays(30));
            asset(owner, CAR, "Subaru", "VEHICLE", "MANUAL", null, null);
            value(owner, CAR, "16500.00", TODAY.minusDays(15));
            asset(owner, BARS, "Silver bars", "PRECIOUS_METAL", "MANUAL", "SILVER", "15.000000");
            value(owner, BARS, "570.00", TODAY.minusDays(10));
            asset(
                    owner,
                    SOVEREIGNS,
                    "Gold sovereigns",
                    "PRECIOUS_METAL",
                    "LIVE_PRICE",
                    "GOLD",
                    "20.000000");
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V69 database", e);
        }
    }

    private static void asset(
            Connection owner,
            UUID id,
            String name,
            String kind,
            String valuation,
            String metal,
            String quantity)
            throws SQLException {
        OffsetDateTime created =
                OffsetDateTime.of(TODAY.minusDays(500), LocalTime.NOON, ZoneOffset.UTC);
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO assets (id, household_id, name, kind, currency, valuation, metal,"
                        + " quantity, unit, purity, created_at, updated_at)"
                        + " VALUES (?, ?, ?, ?, 'USD', ?, ?, ?::numeric, ?, ?::numeric, ?, ?)",
                id,
                DEMO,
                name,
                kind,
                valuation,
                metal,
                quantity,
                metal == null ? null : "TROY_OUNCE",
                metal == null ? null : "0.9990",
                created,
                created);
    }

    private static void value(Connection owner, UUID asset, String value, LocalDate day)
            throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO asset_values (id, household_id, asset_id, value, value_as_of,"
                        + " created_at) VALUES (gen_random_uuid(), ?, ?, ?::numeric, ?, ?)",
                DEMO,
                asset,
                value,
                day,
                OffsetDateTime.of(day, LocalTime.NOON, ZoneOffset.UTC));
    }

    @Autowired private AssetService assets;
    @Autowired private NetWorthService netWorth;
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
    void every_asset_keeps_its_kind_valuation_and_value_and_nothing_displayed_changes() {
        AssetView home = assets.get(OWNER, HOME);
        AssetView car = assets.get(OWNER, CAR);
        AssetView bars = assets.get(OWNER, BARS);
        AssetView sovereigns = assets.get(OWNER, SOVEREIGNS);

        assertThat(home.value().amount()).isEqualByComparingTo("410000");
        assertThat(home.valueAsOf()).isEqualTo(TODAY.minusDays(30));
        assertThat(car.value().amount()).isEqualByComparingTo("16500");
        assertThat(bars.value().amount()).isEqualByComparingTo("570");
        assertThat(List.of(home, car, bars, sovereigns))
                .extracting(AssetView::kind)
                .extracting(Enum::name)
                .containsExactly("PROPERTY", "VEHICLE", "PRECIOUS_METAL", "PRECIOUS_METAL");
        assertThat(List.of(home, car, bars))
                .allSatisfy(
                        asset -> {
                            assertThat(asset.valuation().name()).isEqualTo("MANUAL");
                            assertThat(asset.version()).isZero();
                            // Only an investment says where its value came from or what it holds.
                            assertThat(asset.positionCount()).isNull();
                            assertThat(asset.valueSource().name()).isEqualTo("MANUAL");
                            assertThat(asset.bankLinked()).isFalse();
                        });
        assertThat(sovereigns.valuation().name()).isEqualTo("LIVE_PRICE");
        // The home, the car and the bars; the live holding has no stored price here.
        assertThat(netWorth.netWorth(OWNER).assets().amount()).isEqualByComparingTo("427070");
    }

    @Test
    void every_value_entry_reads_as_typed_and_nothing_is_created() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM asset_values", Long.class))
                .isEqualTo(4);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM asset_values WHERE source <> 'MANUAL'",
                                Long.class))
                .isZero();
        for (String table :
                List.of(
                        "investment_positions",
                        "investment_entries",
                        "investment_prices",
                        "security_prices",
                        "bank_investment_links")) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class))
                    .as(table)
                    .isZero();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM transactions", Long.class)).isZero();
    }

    @Test
    void investment_prices_are_off() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForList(
                                "SELECT security_prices_enabled FROM instance_settings",
                                Boolean.class))
                .allSatisfy(enabled -> assertThat(enabled).isFalse());
    }

    @Test
    void the_new_checks_hold_in_the_database() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE assets SET valuation = 'HOLDINGS' WHERE id = ?",
                                        HOME))
                .as("only an investment is valued from its holdings")
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE assets SET kind = 'INVESTMENT' WHERE id = ?",
                                        SOVEREIGNS))
                .as("only a metal follows a spot price")
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
