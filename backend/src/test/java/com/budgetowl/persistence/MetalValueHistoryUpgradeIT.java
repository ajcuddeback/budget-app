package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.asset.domain.MetalEntryKind;
import com.budgetowl.asset.service.AssetCommands.AssetChanges;
import com.budgetowl.asset.service.AssetService;
import com.budgetowl.asset.service.AssetViews.AssetView;
import com.budgetowl.asset.service.MetalEntryService;
import com.budgetowl.asset.service.MetalEntryService.EntryView;
import com.budgetowl.asset.service.MetalHistoryService;
import com.budgetowl.asset.service.MetalHistoryService.MetalHistoryView;
import com.budgetowl.asset.service.MetalHistoryService.Point;
import com.budgetowl.common.Change;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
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
 * An existing install upgrading across {@code V53} (docs/features/assets.md, "Value history"): each
 * metal holding gets one Bought entry of its quantity, dated the day it was created in the
 * instance's time zone; nothing else gets one; the stored daily prices are the history before the
 * upgrade; and the old edit path keeps the entries in step afterwards.
 *
 * <p>The database is migrated to {@code V52}, given a household shaped like the demo one (a car, a
 * gold and a silver holding, daily prices) as an instance from before the value history held it,
 * and then upgraded by the application's own start-up.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class MetalValueHistoryUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID CAR = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID SOVEREIGNS = UUID.fromString("00000000-0000-0000-0000-0000000000c2");
    private static final UUID BARS = UUID.fromString("00000000-0000-0000-0000-0000000000c3");
    private static final UUID PLATINUM = UUID.fromString("00000000-0000-0000-0000-0000000000c4");

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "52");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            // New York: 02:30 UTC is the evening before there, so the entry's date must be read in
            // the instance's zone, not in UTC.
            PayoffPlanExtraUpgradeIT.update(
                    owner, "UPDATE instance_settings SET time_zone = 'America/New_York'");
            asset(
                    owner, CAR, "Subaru", "VEHICLE", "MANUAL", null, null, null, null, TODAY,
                    "12:00");
            asset(
                    owner,
                    SOVEREIGNS,
                    "Gold sovereigns",
                    "PRECIOUS_METAL",
                    "LIVE_PRICE",
                    "GOLD",
                    "79.880000",
                    "GRAM",
                    "0.9167",
                    TODAY.minusDays(60),
                    "02:30");
            asset(
                    owner,
                    BARS,
                    "Silver bars",
                    "PRECIOUS_METAL",
                    "MANUAL",
                    "SILVER",
                    "20.000000",
                    "TROY_OUNCE",
                    "0.9990",
                    TODAY.minusDays(10),
                    "12:00");
            asset(
                    owner,
                    PLATINUM,
                    "Platinum coin",
                    "PRECIOUS_METAL",
                    "MANUAL",
                    "PLATINUM",
                    "2.000000",
                    "TROY_OUNCE",
                    "0.9995",
                    TODAY.minusDays(5),
                    "12:00");
            price(owner, "GOLD", TODAY.minusDays(65), "2200.00");
            price(owner, "GOLD", TODAY.minusDays(30), "2318.75");
            price(owner, "GOLD", TODAY.minusDays(1), "2341.10");
            price(owner, "SILVER", TODAY.minusDays(20), "28.10");
            price(owner, "SILVER", TODAY.minusDays(2), "28.62");
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V52 database", e);
        }
    }

    private static void asset(
            Connection owner,
            UUID id,
            String name,
            String kind,
            String valuation,
            String metal,
            String quantity,
            String unit,
            String purity,
            LocalDate createdOn,
            String atUtc)
            throws SQLException {
        OffsetDateTime created =
                OffsetDateTime.of(createdOn, java.time.LocalTime.parse(atUtc), ZoneOffset.UTC);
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
                unit,
                purity,
                created,
                created);
        if (valuation.equals("MANUAL")) {
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO asset_values (id, household_id, asset_id, value, value_as_of)"
                            + " VALUES (gen_random_uuid(), ?, ?, 17200.00, ?)",
                    DEMO,
                    id,
                    createdOn);
        }
    }

    private static void price(Connection owner, String metal, LocalDate day, String price)
            throws SQLException {
        OffsetDateTime at = OffsetDateTime.of(day, java.time.LocalTime.NOON, ZoneOffset.UTC);
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO metal_prices (metal, price_day, price, currency, taken_at,"
                        + " fetched_at) VALUES (?, ?, ?::numeric, 'USD', ?, ?)",
                metal,
                day,
                price,
                at,
                at);
    }

    @Autowired private AssetService assets;
    @Autowired private MetalEntryService entries;
    @Autowired private MetalHistoryService history;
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
    void each_metal_holding_has_one_bought_entry_of_its_quantity_and_nothing_else_has_any() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        // (The platinum is the one the edit-path test adds to, so it is counted by its opening
        // entry, the one the migration wrote.)
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM metal_entries WHERE asset_id IN (?, ?)",
                                Long.class,
                                SOVEREIGNS,
                                BARS))
                .isEqualTo(2);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM metal_entries WHERE asset_id = ?"
                                        + " AND entry_date = ?",
                                Long.class,
                                PLATINUM,
                                TODAY.minusDays(5)))
                .isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM metal_entries WHERE asset_id = ?",
                                Long.class,
                                CAR))
                .isZero();
        List<EntryView> sovereigns = entries.list(OWNER, SOVEREIGNS, 0, 50).content();
        assertThat(sovereigns).hasSize(1);
        assertThat(sovereigns.getFirst().kind()).isEqualTo(MetalEntryKind.BOUGHT);
        assertThat(sovereigns.getFirst().quantity()).isEqualByComparingTo("79.88");
        assertThat(entries.list(OWNER, BARS, 0, 50).content().getFirst().quantity())
                .isEqualByComparingTo("20");
    }

    @Test
    void the_entry_is_dated_the_day_the_holding_was_created_in_the_instances_zone() {
        // Created 02:30 UTC, which is the evening before in New York.
        assertThat(entries.list(OWNER, SOVEREIGNS, 0, 50).content().getFirst().date())
                .isEqualTo(TODAY.minusDays(61));
        assertThat(entries.list(OWNER, BARS, 0, 50).content().getFirst().date())
                .isEqualTo(TODAY.minusDays(10));
    }

    @Test
    void the_current_quantity_and_everything_that_reads_it_are_unchanged() {
        AssetView sovereigns = assets.get(OWNER, SOVEREIGNS);

        assertThat(sovereigns.quantity()).isEqualByComparingTo("79.88");
        assertThat(sovereigns.version()).isZero();
        assertThat(assets.get(OWNER, CAR).quantity()).isNull();
    }

    @Test
    void the_stored_daily_prices_are_the_history_before_the_upgrade() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM metal_price_readings", Long.class))
                .isZero();

        MetalHistoryView all = history.history(OWNER, "all");

        assertThat(all.livePrices()).isFalse();
        assertThat(all.resolution().text()).isEqualTo("weekly");
        Map<String, List<Point>> byMetal = new java.util.HashMap<>();
        all.series().forEach(series -> byMetal.put(series.metal().name(), series.points()));
        // Nothing before the sovereigns were held: the price 65 days ago is not a point.
        assertThat(byMetal.get("GOLD"))
                .extracting(point -> point.value().toPlainString())
                .containsExactly("5458.96", "5511.58");
        // The bars were bought 10 days ago, so the silver price 20 days ago is not a point either.
        assertThat(byMetal.get("SILVER"))
                .extracting(point -> point.value().toPlainString())
                .containsExactly("571.83");
    }

    @Test
    void the_older_edit_path_records_the_difference_as_an_entry_dated_today() {
        AssetView before = assets.get(OWNER, PLATINUM);

        AssetView edited =
                assets.update(
                        OWNER,
                        PLATINUM,
                        new AssetChanges(
                                null,
                                null,
                                null,
                                null,
                                null,
                                "7",
                                null,
                                null,
                                Change.unchanged(),
                                Change.unchanged(),
                                before.version(),
                                Change.unchanged(),
                                null,
                                null));

        assertThat(edited.quantity()).isEqualByComparingTo("7");
        List<EntryView> recorded = entries.list(OWNER, PLATINUM, 0, 50).content();
        assertThat(recorded).hasSize(2);
        assertThat(recorded.getFirst().kind()).isEqualTo(MetalEntryKind.BOUGHT);
        assertThat(recorded.getFirst().quantity()).isEqualByComparingTo("5");
        assertThat(recorded.getFirst().date())
                .isEqualTo(java.time.LocalDate.now(java.time.ZoneId.of("America/New_York")));
        assertThat(recorded.getLast().date()).isEqualTo(TODAY.minusDays(5));
    }

    @Test
    void a_holding_can_be_sold_to_nothing_but_not_below() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        jdbc.update("UPDATE assets SET quantity = 0 WHERE id = ?", SOVEREIGNS);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE assets SET quantity = -1 WHERE id = ?", SOVEREIGNS))
                .isInstanceOf(DataIntegrityViolationException.class);
        jdbc.update("UPDATE assets SET quantity = 79.88 WHERE id = ?", SOVEREIGNS);
    }
}
