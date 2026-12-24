package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.asset.domain.AssetEstimate;
import com.budgetowl.asset.service.AssetCommands.AssetChanges;
import com.budgetowl.asset.service.AssetService;
import com.budgetowl.asset.service.AssetViews.AssetView;
import com.budgetowl.asset.service.NetWorthService;
import com.budgetowl.common.Change;
import com.budgetowl.instance.domain.HousePriceArea;
import com.budgetowl.instance.domain.IndexQuarter;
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
 * An existing install upgrading across {@code V77} (docs/features/assets.md, "Home value from the
 * house price index"): every asset keeps its valuation, value and history, no home follows the
 * index, the switch is off, and the index tables are empty.
 *
 * <p>The database is migrated to {@code V76}, given a household shaped like the demo one (a home
 * with two typed values, a second home, a car, a typed metal holding and an investment a bank
 * values), and then upgraded by the application's own start-up.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class HomeIndexUpgradeIT {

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
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "76");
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
            value(owner, BROKERAGE, "52000.00", TODAY.minusDays(2), "BANK");
            asset(owner, COTTAGE, "Cottage", "PROPERTY", null);
            value(owner, COTTAGE, "200000.00", TODAY.minusDays(60), "MANUAL");
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V76 database", e);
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
                        + " VALUES (?, ?, ?, ?, 'USD', 'MANUAL', ?, ?::numeric, ?, ?::numeric, ?,"
                        + " ?)",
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
                        + " source, created_at) VALUES (gen_random_uuid(), ?, ?, ?::numeric, ?, ?,"
                        + " ?)",
                DEMO,
                asset,
                value,
                day,
                source,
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
    void every_asset_keeps_its_valuation_value_and_source_and_none_has_an_estimate() {
        AssetView home = assets.get(OWNER, HOME);
        AssetView car = assets.get(OWNER, CAR);
        AssetView bars = assets.get(OWNER, BARS);
        AssetView brokerage = assets.get(OWNER, BROKERAGE);

        assertThat(home.value().amount()).isEqualByComparingTo("410000");
        assertThat(home.valueAsOf()).isEqualTo(TODAY.minusDays(30));
        assertThat(car.value().amount()).isEqualByComparingTo("16500");
        assertThat(brokerage.valueSource().name()).isEqualTo("BANK");
        assertThat(List.of(home, car, bars, brokerage))
                .allSatisfy(
                        asset -> {
                            assertThat(asset.valuation().name()).isEqualTo("MANUAL");
                            assertThat(asset.estimate()).isNull();
                            assertThat(asset.homeIndex()).isNull();
                            assertThat(asset.version()).isZero();
                        });
        assertThat(netWorth.netWorth(OWNER).assets().amount()).isEqualByComparingTo("679070");
    }

    @Test
    void every_entry_keeps_its_source_and_the_index_is_off_and_empty() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForList(
                                "SELECT source FROM asset_values ORDER BY source", String.class))
                .containsExactly("BANK", "MANUAL", "MANUAL", "MANUAL", "MANUAL", "MANUAL");
        assertThat(
                        jdbc.queryForObject(
                                "SELECT house_price_index_enabled FROM instance_settings",
                                Boolean.class))
                .isFalse();
        for (String table : List.of("house_price_index_places", "house_price_index_values")) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class))
                    .as(table)
                    .isZero();
        }
        assertThat(
                        jdbc.queryForObject(
                                "SELECT tried_at IS NULL AND loaded_at IS NULL AND due_at IS NULL"
                                        + " FROM house_price_index_refresh",
                                Boolean.class))
                .isTrue();
    }

    @Test
    void the_database_keeps_an_estimate_to_a_home_with_an_area() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE assets SET estimate = 'HOUSE_PRICE_INDEX'"
                                                + " WHERE id = ?",
                                        HOME))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE assets SET estimate = 'HOUSE_PRICE_INDEX',"
                                                + " index_area = 'STATE', index_place_id = 'OH',"
                                                + " index_series = 'PURCHASE_ONLY' WHERE id = ?",
                                        CAR))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE assets SET index_area = 'STATE',"
                                                + " index_place_id = '18140',"
                                                + " index_series = 'PURCHASE_ONLY' WHERE id = ?",
                                        HOME))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void a_home_from_before_the_upgrade_can_follow_the_index() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        IndexQuarter from = IndexQuarter.of(TODAY.minusDays(60));
        jdbc.update("UPDATE instance_settings SET house_price_index_enabled = true");
        jdbc.update(
                "INSERT INTO house_price_index_places (area, place_id, name)"
                        + " VALUES ('STATE', 'OH', 'Ohio')");
        jdbc.update(
                "INSERT INTO house_price_index_values (area, place_id, series, year, quarter,"
                        + " index_value) VALUES ('STATE', 'OH', 'PURCHASE_ONLY', ?, ?, 431.17)",
                from.year(),
                from.quarter());
        try {
            AssetView home = assets.get(OWNER, COTTAGE);

            AssetView following =
                    assets.update(
                            OWNER,
                            COTTAGE,
                            new AssetChanges(
                                    null,
                                    null,
                                    null,
                                    null,
                                    null,
                                    null,
                                    null,
                                    null,
                                    Change.unchanged(),
                                    Change.unchanged(),
                                    home.version(),
                                    Change.setTo(AssetEstimate.HOUSE_PRICE_INDEX),
                                    HousePriceArea.STATE,
                                    "OH"));

            assertThat(following.estimate()).isEqualTo(AssetEstimate.HOUSE_PRICE_INDEX);
            assertThat(following.valuation().name()).isEqualTo("MANUAL");
            assertThat(following.homeIndex().placeName()).isEqualTo("Ohio");
            // It starts from its newest typed value, which stays its value until a later quarter.
            assertThat(following.value().amount()).isEqualByComparingTo("200000");
        } finally {
            jdbc.update(
                    "UPDATE assets SET estimate = NULL, index_area = NULL, index_place_id = NULL,"
                            + " index_series = NULL WHERE id = ?",
                    COTTAGE);
            jdbc.update("DELETE FROM house_price_index_values");
            jdbc.update("DELETE FROM house_price_index_places");
            jdbc.update("UPDATE instance_settings SET house_price_index_enabled = false");
        }
    }
}
