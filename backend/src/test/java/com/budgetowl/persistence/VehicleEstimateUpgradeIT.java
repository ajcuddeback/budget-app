package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.asset.domain.AssetEstimate;
import com.budgetowl.asset.domain.AssetValueSource;
import com.budgetowl.asset.service.AssetService;
import com.budgetowl.asset.service.AssetViews.AssetView;
import com.budgetowl.asset.service.NetWorthService;
import com.budgetowl.asset.service.VehicleEstimates;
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
 * An existing install upgrading across {@code V78} (docs/features/assets.md, "Vehicle value
 * (#151)"): every asset keeps its kind, valuation, value and history, no vehicle is estimated, the
 * VIN lookup is off, and the checks the migration recreates accept every value the chain allows.
 *
 * <p>The database is migrated to {@code V77}, the last version before these, given a household
 * shaped like the demo one (a home with two values, a car, a typed metal holding and an investment
 * a bank values) and a second home that follows the house price index with an {@code INDEX} entry,
 * and then upgraded by the application's own start-up.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class VehicleEstimateUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID HOME = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID CAR = UUID.fromString("00000000-0000-0000-0000-0000000000c2");
    private static final UUID BARS = UUID.fromString("00000000-0000-0000-0000-0000000000c4");
    private static final UUID BROKERAGE = UUID.fromString("00000000-0000-0000-0000-0000000000c6");
    private static final UUID COTTAGE = UUID.fromString("00000000-0000-0000-0000-0000000000c7");

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "77");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            asset(owner, HOME, "Home", "PROPERTY", null);
            value(owner, HOME, "380000.00", TODAY.minusDays(400), "MANUAL");
            value(owner, HOME, "410000.00", TODAY.minusDays(30), "MANUAL");
            asset(owner, CAR, "Subaru", "VEHICLE", null);
            value(owner, CAR, "16500.00", TODAY.minusDays(15), "MANUAL");
            asset(owner, BARS, "Silver bars", "PRECIOUS_METAL", "SILVER");
            value(owner, BARS, "570.00", TODAY.minusDays(10), "MANUAL");
            asset(owner, BROKERAGE, "Brokerage", "INVESTMENT", null);
            value(owner, BROKERAGE, "52000.00", TODAY.minusDays(1), "BANK");
            // V77's estimate: a home following the index from its typed value, with one estimate.
            asset(owner, COTTAGE, "Cottage", "PROPERTY", null);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "UPDATE assets SET estimate = 'HOUSE_PRICE_INDEX', index_area = 'STATE',"
                            + " index_place_id = 'OH', index_series = 'PURCHASE_ONLY'"
                            + " WHERE id = ?",
                    COTTAGE);
            value(owner, COTTAGE, "200000.00", TODAY.minusDays(200), "MANUAL");
            value(owner, COTTAGE, "210000.00", TODAY.minusDays(100), "INDEX");
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V77 database", e);
        }
    }

    private static void asset(Connection owner, UUID id, String name, String kind, String metal)
            throws SQLException {
        OffsetDateTime created =
                OffsetDateTime.of(TODAY.minusDays(500), LocalTime.NOON, ZoneOffset.UTC);
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO assets (id, household_id, name, kind, currency, valuation, metal,"
                        + " quantity, unit, purity, created_at, updated_at)"
                        + " VALUES (?, ?, ?, ?, 'USD', 'MANUAL', ?, ?::numeric, ?, ?::numeric,"
                        + " ?, ?)",
                id,
                DEMO,
                name,
                kind,
                metal,
                metal == null ? null : "15.000000",
                metal == null ? null : "TROY_OUNCE",
                metal == null ? null : "0.9990",
                created,
                created);
    }

    private static void value(
            Connection owner, UUID asset, String value, LocalDate day, String source)
            throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO asset_values (id, household_id, asset_id, value, value_as_of,"
                        + " source, created_at) VALUES (gen_random_uuid(), ?, ?, ?::numeric, ?,"
                        + " ?, ?)",
                DEMO,
                asset,
                value,
                day,
                source,
                OffsetDateTime.of(day, LocalTime.NOON, ZoneOffset.UTC));
    }

    @Autowired private AssetService assets;
    @Autowired private NetWorthService netWorth;
    @Autowired private VehicleEstimates estimates;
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
    void every_asset_keeps_its_value_and_no_vehicle_is_estimated() {
        AssetView home = assets.get(OWNER, HOME);
        AssetView car = assets.get(OWNER, CAR);
        AssetView bars = assets.get(OWNER, BARS);
        AssetView brokerage = assets.get(OWNER, BROKERAGE);

        assertThat(home.value().amount()).isEqualByComparingTo("410000");
        assertThat(car.value().amount()).isEqualByComparingTo("16500");
        assertThat(car.valueAsOf()).isEqualTo(TODAY.minusDays(15));
        assertThat(bars.value().amount()).isEqualByComparingTo("570");
        assertThat(brokerage.valueSource()).isEqualTo(AssetValueSource.BANK);
        assertThat(List.of(home, car, bars, brokerage))
                .allSatisfy(
                        asset -> {
                            assertThat(asset.estimate()).isNull();
                            assertThat(asset.valuation().name()).isEqualTo("MANUAL");
                            assertThat(asset.version()).isZero();
                        });
        // A car has details to fill in, all empty; nothing else has any.
        assertThat(car.vehicle()).isNotNull();
        assertThat(car.vehicle().purchasePrice()).isNull();
        assertThat(car.vehicle().vinEnding()).isNull();
        assertThat(car.vehicle().estimateRate()).isNull();
        assertThat(home.vehicle()).isNull();
        // With the cottage's index estimate.
        assertThat(netWorth.netWorth(OWNER).assets().amount()).isEqualByComparingTo("689070");
    }

    @Test
    void a_home_following_the_house_price_index_keeps_its_estimate_and_its_index_entry() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        AssetView cottage = assets.get(OWNER, COTTAGE);

        assertThat(cottage.estimate()).isEqualTo(AssetEstimate.HOUSE_PRICE_INDEX);
        assertThat(cottage.valueSource()).isEqualTo(AssetValueSource.INDEX);
        assertThat(cottage.value().amount()).isEqualByComparingTo("210000");
        assertThat(cottage.valueAsOf()).isEqualTo(TODAY.minusDays(100));
        assertThat(cottage.vehicle()).isNull();
        assertThat(
                        jdbc.queryForList(
                                "SELECT source FROM asset_values WHERE asset_id = ?"
                                        + " ORDER BY value_as_of",
                                String.class,
                                COTTAGE))
                .containsExactly("MANUAL", "INDEX");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT index_place_id FROM assets WHERE id = ?",
                                String.class,
                                COTTAGE))
                .isEqualTo("OH");
    }

    @Test
    void nothing_is_written_and_the_job_finds_nothing_to_do() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(estimates.refreshAll()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM asset_values", Long.class))
                .isEqualTo(7);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM asset_values WHERE source = 'ESTIMATE'",
                                Long.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM transactions", Long.class)).isZero();
    }

    @Test
    void the_vin_lookup_is_off() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForList(
                                "SELECT vin_lookup_enabled FROM instance_settings", Boolean.class))
                .allSatisfy(enabled -> assertThat(enabled).isFalse());
    }

    @Test
    void the_recreated_checks_accept_every_value_of_the_chain() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        for (String source : List.of("MANUAL", "BANK", "INDEX", "ESTIMATE")) {
            assertThatCode(
                            () ->
                                    jdbc.update(
                                            "INSERT INTO asset_values (id, household_id, asset_id,"
                                                    + " value, value_as_of, source) VALUES"
                                                    + " (gen_random_uuid(), ?, ?, 1, DATE"
                                                    + " '1990-01-01', ?)",
                                            DEMO,
                                            BARS,
                                            source))
                    .as(source)
                    .doesNotThrowAnyException();
        }
        jdbc.update(
                "DELETE FROM asset_values WHERE asset_id = ? AND value_as_of = '1990-01-01'", BARS);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO asset_values (id, household_id, asset_id,"
                                                + " value, value_as_of, source) VALUES"
                                                + " (gen_random_uuid(), ?, ?, 1, DATE"
                                                + " '1990-01-01', 'GUESS')",
                                        DEMO,
                                        BARS))
                .isInstanceOf(DataIntegrityViolationException.class);
        // Both estimates are allowed by ck_assets_estimate; each is then held to its own kind.
        assertThatCode(
                        () ->
                                jdbc.update(
                                        "UPDATE assets SET estimate = 'DEPRECIATION',"
                                                + " purchase_price = 30000, purchase_date ="
                                                + " DATE '2023-03-15', estimate_rate = 15,"
                                                + " estimate_from = 'PURCHASE',"
                                                + " estimate_start_value = 30000,"
                                                + " estimate_start_date = DATE '2023-03-15'"
                                                + " WHERE id = ?",
                                        CAR))
                .doesNotThrowAnyException();
        // Put the car back: the other tests read it as upgraded, with nothing set.
        jdbc.update(
                "UPDATE assets SET estimate = NULL, purchase_price = NULL, purchase_date = NULL,"
                        + " estimate_rate = NULL, estimate_from = NULL,"
                        + " estimate_start_value = NULL, estimate_start_date = NULL WHERE id = ?",
                CAR);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT pg_get_constraintdef(oid) FROM pg_constraint"
                                        + " WHERE conname = 'ck_assets_estimate'",
                                String.class))
                .contains("HOUSE_PRICE_INDEX")
                .contains("DEPRECIATION");
    }

    @Test
    void the_new_checks_hold_in_the_database() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE assets SET estimate = 'DEPRECIATION' WHERE id = ?",
                                        CAR))
                .as("a depreciation estimate needs its purchase and its curve")
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE assets SET purchase_price = 1 WHERE id = ?", HOME))
                .as("only a vehicle has vehicle details")
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE assets SET vehicle_vin = '19XFC1F35ME00000O'"
                                                + " WHERE id = ?",
                                        CAR))
                .as("a VIN has no O")
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(
                        () -> jdbc.update("UPDATE assets SET estimate_rate = 41 WHERE id = ?", CAR))
                .as("a rate is 5 to 40 percent")
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
