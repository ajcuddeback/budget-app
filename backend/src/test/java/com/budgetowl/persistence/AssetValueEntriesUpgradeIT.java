package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.asset.service.AssetService;
import com.budgetowl.asset.service.AssetValueEntryService;
import com.budgetowl.asset.service.AssetValueEntryService.EntryView;
import com.budgetowl.asset.service.AssetValueHistoryService;
import com.budgetowl.asset.service.AssetValueHistoryService.AssetSeries;
import com.budgetowl.asset.service.AssetViews.AssetView;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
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
 * An existing install upgrading across {@code V57} (docs/features/assets.md, "Value history
 * (#102)"): every value an asset ever had is already a dated entry, so each one is kept as it was,
 * dated as it was; no value anyone sees changes; and the rule that a household's second value for a
 * day replaces its first still holds afterwards.
 *
 * <p>The database is migrated to {@code V56}, given a household shaped like the demo one (a home
 * revalued twice, a car, a guitar, a manual and a live metal holding) as an instance from before
 * the value entries held it, and then upgraded by the application's own start-up.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class AssetValueEntriesUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = UpgradeDatabase.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID HOME = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID CAR = UUID.fromString("00000000-0000-0000-0000-0000000000c2");
    private static final UUID GUITAR = UUID.fromString("00000000-0000-0000-0000-0000000000c3");
    private static final UUID BARS = UUID.fromString("00000000-0000-0000-0000-0000000000c4");
    private static final UUID SOVEREIGNS = UUID.fromString("00000000-0000-0000-0000-0000000000c5");
    private static final UUID BIKE = UUID.fromString("00000000-0000-0000-0000-0000000000c6");

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    /**
     * Rows in {@code asset_values} before the upgrade, not counting the bike (a test adds to it):
     * home 3, car 2, guitar 1, bars 1.
     */
    private static final int ROWS_BEFORE = 7;

    static {
        POSTGRES.start();
        UpgradeDatabase.migrate(POSTGRES, "56");
        try (Connection owner = UpgradeDatabase.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            UpgradeDatabase.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            asset(owner, HOME, "Home", "PROPERTY", "MANUAL", null);
            value(owner, HOME, "380000.00", today().minusDays(400));
            value(owner, HOME, "395000.00", today().minusDays(200));
            value(owner, HOME, "410000.00", today().minusDays(30));
            asset(owner, CAR, "Subaru", "VEHICLE", "MANUAL", null);
            value(owner, CAR, "17200.00", today().minusDays(120));
            value(owner, CAR, "16500.00", today().minusDays(15));
            asset(owner, GUITAR, "Vintage guitar", "OTHER", "MANUAL", null);
            value(owner, GUITAR, "4200.0000", today().minusDays(60));
            asset(owner, BARS, "Silver bars", "PRECIOUS_METAL", "MANUAL", "SILVER");
            value(owner, BARS, "570.00", today().minusDays(10));
            asset(owner, SOVEREIGNS, "Gold sovereigns", "PRECIOUS_METAL", "LIVE_PRICE", "GOLD");
            asset(owner, BIKE, "Bike", "OTHER", "MANUAL", null);
            value(owner, BIKE, "900.00", today().minusDays(20));
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V56 database", e);
        }
    }

    private static void asset(
            Connection owner, UUID id, String name, String kind, String valuation, String metal)
            throws SQLException {
        OffsetDateTime created =
                OffsetDateTime.of(today().minusDays(500), java.time.LocalTime.NOON, ZoneOffset.UTC);
        boolean isMetal = metal != null;
        UpgradeDatabase.update(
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
                isMetal ? "20.000000" : null,
                isMetal ? "TROY_OUNCE" : null,
                isMetal ? "0.9990" : null,
                created,
                created);
    }

    private static void value(Connection owner, UUID asset, String value, LocalDate day)
            throws SQLException {
        UpgradeDatabase.update(
                owner,
                "INSERT INTO asset_values (id, household_id, asset_id, value, value_as_of,"
                        + " created_at) VALUES (gen_random_uuid(), ?, ?, ?::numeric, ?, ?)",
                DEMO,
                asset,
                value,
                day,
                OffsetDateTime.of(day, java.time.LocalTime.NOON, ZoneOffset.UTC));
    }

    @Autowired private AssetService assets;
    @Autowired private AssetValueEntryService entries;
    @Autowired private AssetValueHistoryService history;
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
    void every_value_the_assets_ever_had_is_still_there_as_a_manual_entry() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM asset_values WHERE asset_id <> ?",
                                Long.class,
                                BIKE))
                .isEqualTo(ROWS_BEFORE);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM asset_values WHERE source = 'MANUAL'"
                                        + " AND asset_id <> ?",
                                Long.class,
                                BIKE))
                .isEqualTo(ROWS_BEFORE);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM asset_values WHERE asset_id = ?",
                                Long.class,
                                HOME))
                .isEqualTo(3);
        // The live-priced holding never had a typed value, and does not get one.
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM asset_values WHERE asset_id = ?",
                                Long.class,
                                SOVEREIGNS))
                .isZero();
    }

    @Test
    void no_value_anyone_sees_changes() {
        AssetView home = assets.get(OWNER, HOME);
        AssetView car = assets.get(OWNER, CAR);
        AssetView guitar = assets.get(OWNER, GUITAR);
        AssetView bars = assets.get(OWNER, BARS);

        assertThat(home.value().amount()).isEqualByComparingTo("410000");
        assertThat(home.valueAsOf()).isEqualTo(today().minusDays(30));
        assertThat(car.value().amount()).isEqualByComparingTo("16500");
        assertThat(car.valueAsOf()).isEqualTo(today().minusDays(15));
        assertThat(guitar.value().amount()).isEqualByComparingTo("4200");
        assertThat(bars.value().amount()).isEqualByComparingTo("570");
        assertThat(home.version()).isZero();
        assertThat(assets.get(OWNER, SOVEREIGNS).value()).isNull();
    }

    @Test
    void the_entries_are_the_old_values_with_their_dates_newest_first() {
        List<EntryView> home = entries.list(OWNER, HOME, 0, 50).content();

        assertThat(home)
                .extracting(EntryView::date)
                .containsExactly(
                        today().minusDays(30), today().minusDays(200), today().minusDays(400));
        assertThat(home.getFirst().value().amount()).isEqualByComparingTo("410000");
        assertThat(home.getLast().value().amount()).isEqualByComparingTo("380000");
        assertThat(home).allSatisfy(entry -> assertThat(entry.source().name()).isEqualTo("MANUAL"));
    }

    @Test
    void the_value_history_reads_the_old_values_as_a_line() {
        AssetSeries line = history.ofAsset(OWNER, HOME, "all");

        assertThat(line.points())
                .extracting(point -> point.value().toPlainString())
                .containsExactly("380000.0000", "395000.0000", "410000.0000", "410000.0000");
    }

    @Test
    void a_second_manual_value_for_a_day_is_still_refused_by_the_database() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO asset_values (id, household_id, asset_id,"
                                                + " value, value_as_of) VALUES (gen_random_uuid(),"
                                                + " ?, ?, 1, ?)",
                                        DEMO,
                                        CAR,
                                        today().minusDays(15)))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "INSERT INTO asset_values (id, household_id, asset_id,"
                                                + " value, value_as_of, source)"
                                                + " VALUES (gen_random_uuid(), ?, ?, 1, ?, 'GUESS')",
                                        DEMO,
                                        CAR,
                                        today().minusDays(14)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void a_past_value_can_be_added_afterwards_and_the_current_value_stays() {
        entries.add(OWNER, BIKE, new AssetValueEntryService.NewEntry("700", today().minusDays(90)));

        assertThat(entries.list(OWNER, BIKE, 0, 50).content()).hasSize(2);
        assertThat(assets.get(OWNER, BIKE).value().amount()).isEqualByComparingTo("900");
    }

    @Test
    void the_only_entry_of_an_upgraded_asset_cannot_be_deleted() {
        UUID only = entries.list(OWNER, GUITAR, 0, 50).content().getFirst().id();

        assertThatThrownBy(() -> entries.delete(OWNER, GUITAR, only))
                .isInstanceOf(com.budgetowl.common.ConflictException.class);
        assertThat(entries.list(OWNER, GUITAR, 0, 50).content()).hasSize(1);
    }
}
