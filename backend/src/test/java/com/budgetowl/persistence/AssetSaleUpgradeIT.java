package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.asset.domain.AssetStatus;
import com.budgetowl.asset.service.AssetService;
import com.budgetowl.asset.service.AssetViews.AssetView;
import com.budgetowl.asset.service.MetalEntryService;
import com.budgetowl.asset.service.MetalEntryService.EntryView;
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
 * An existing install upgrading across {@code V59} (docs/features/assets.md, "Sell and Add more
 * (#103)"): every entry and asset keeps what it meant, nothing displayed changes, no transaction is
 * created for past entries, and the entry a holding was created with is labelled "owned before".
 *
 * <p>The database is migrated to {@code V58}, given a household shaped like the demo one (a home, a
 * car, a manual metal holding with a second Bought and a sale, a live one, and one sold down to
 * nothing under 0.6.0), and then upgraded by the application's own start-up.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class AssetSaleUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID HOME = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID CAR = UUID.fromString("00000000-0000-0000-0000-0000000000c2");
    private static final UUID BARS = UUID.fromString("00000000-0000-0000-0000-0000000000c4");
    private static final UUID SOVEREIGNS = UUID.fromString("00000000-0000-0000-0000-0000000000c5");
    private static final UUID EMPTIED = UUID.fromString("00000000-0000-0000-0000-0000000000c6");

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    private static final UUID BARS_OPENING =
            UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    private static final UUID BARS_BOUGHT = UUID.fromString("00000000-0000-0000-0000-0000000000e2");
    private static final UUID BARS_SOLD = UUID.fromString("00000000-0000-0000-0000-0000000000e3");
    private static final UUID SOVEREIGNS_OPENING =
            UUID.fromString("00000000-0000-0000-0000-0000000000e4");
    private static final UUID EMPTIED_OPENING =
            UUID.fromString("00000000-0000-0000-0000-0000000000e5");
    private static final UUID EMPTIED_SOLD =
            UUID.fromString("00000000-0000-0000-0000-0000000000e6");

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "58");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            asset(owner, HOME, "Home", "PROPERTY", "MANUAL", null, null);
            value(owner, HOME, "380000.00", TODAY.minusDays(400));
            value(owner, HOME, "410000.00", TODAY.minusDays(30));
            asset(owner, CAR, "Subaru", "VEHICLE", "MANUAL", null, null);
            value(owner, CAR, "16500.00", TODAY.minusDays(15));
            // 15 troy ounces: the opening entry of 10, a purchase of 8, and a sale of 3.
            asset(owner, BARS, "Silver bars", "PRECIOUS_METAL", "MANUAL", "SILVER", "15.000000");
            value(owner, BARS, "570.00", TODAY.minusDays(10));
            entry(owner, BARS_OPENING, BARS, "BOUGHT", TODAY.minusDays(500), "10", 1);
            entry(owner, BARS_BOUGHT, BARS, "BOUGHT", TODAY.minusDays(100), "8", 2);
            entry(owner, BARS_SOLD, BARS, "SOLD", TODAY.minusDays(50), "3", 3);
            asset(
                    owner,
                    SOVEREIGNS,
                    "Gold sovereigns",
                    "PRECIOUS_METAL",
                    "LIVE_PRICE",
                    "GOLD",
                    "20.000000");
            entry(owner, SOVEREIGNS_OPENING, SOVEREIGNS, "BOUGHT", TODAY.minusDays(500), "20", 1);
            // Sold down to nothing under 0.6.0: it keeps its typed value, as it always showed.
            asset(owner, EMPTIED, "Old coins", "PRECIOUS_METAL", "MANUAL", "GOLD", "0.000000");
            value(owner, EMPTIED, "1200.00", TODAY.minusDays(20));
            entry(owner, EMPTIED_OPENING, EMPTIED, "BOUGHT", TODAY.minusDays(400), "2", 1);
            entry(owner, EMPTIED_SOLD, EMPTIED, "SOLD", TODAY.minusDays(40), "2", 2);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V58 database", e);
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

    /** {@code order} sets created_at so "the earliest-created" is unambiguous. */
    private static void entry(
            Connection owner,
            UUID id,
            UUID asset,
            String kind,
            LocalDate day,
            String quantity,
            int order)
            throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO metal_entries (id, household_id, asset_id, kind, entry_date,"
                        + " quantity, created_at) VALUES (?, ?, ?, ?, ?, ?::numeric, ?)",
                id,
                DEMO,
                asset,
                kind,
                day,
                quantity,
                OffsetDateTime.of(
                        TODAY.minusDays(500), LocalTime.NOON.plusMinutes(order), ZoneOffset.UTC));
    }

    @Autowired private AssetService assets;
    @Autowired private MetalEntryService entries;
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
    void every_entry_is_kept_with_no_price_and_no_transaction_and_none_is_created() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM metal_entries", Long.class))
                .isEqualTo(6);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM metal_entries WHERE amount IS NOT NULL"
                                        + " OR transaction_id IS NOT NULL",
                                Long.class))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM transactions", Long.class)).isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM assets WHERE sold_on IS NOT NULL"
                                        + " OR sold_amount IS NOT NULL"
                                        + " OR sold_transaction_id IS NOT NULL",
                                Long.class))
                .isZero();
    }

    @Test
    void the_entry_a_holding_was_created_with_is_labelled_owned_before_and_no_other() {
        List<EntryView> bars = entries.list(OWNER, BARS, 0, 50).content();

        assertThat(bars).hasSize(3);
        assertThat(bars)
                .filteredOn(EntryView::opening)
                .extracting(EntryView::id)
                .containsExactly(BARS_OPENING);
        assertThat(entries.list(OWNER, SOVEREIGNS, 0, 50).content())
                .singleElement()
                .satisfies(entry -> assertThat(entry.opening()).isTrue());
        assertThat(entries.list(OWNER, EMPTIED, 0, 50).content())
                .filteredOn(EntryView::opening)
                .extracting(EntryView::id)
                .containsExactly(EMPTIED_OPENING);
        // What they say is what they said: quantity, kind and date, with no price and no account.
        assertThat(bars)
                .allSatisfy(
                        entry -> {
                            assertThat(entry.amount()).isNull();
                            assertThat(entry.transactionId()).isNull();
                            assertThat(entry.accountId()).isNull();
                            assertThat(entry.costBasis()).isNull();
                            assertThat(entry.gain()).isNull();
                        });
    }

    @Test
    void nothing_displayed_changes() {
        AssetView home = assets.get(OWNER, HOME);
        AssetView car = assets.get(OWNER, CAR);
        AssetView bars = assets.get(OWNER, BARS);
        AssetView sovereigns = assets.get(OWNER, SOVEREIGNS);
        AssetView emptied = assets.get(OWNER, EMPTIED);

        assertThat(home.value().amount()).isEqualByComparingTo("410000");
        assertThat(home.valueAsOf()).isEqualTo(TODAY.minusDays(30));
        assertThat(car.value().amount()).isEqualByComparingTo("16500");
        assertThat(bars.value().amount()).isEqualByComparingTo("570");
        assertThat(bars.quantity()).isEqualByComparingTo("15");
        assertThat(sovereigns.quantity()).isEqualByComparingTo("20");
        // The holding sold to nothing before keeps the value it was typed, as it always showed.
        assertThat(emptied.value().amount()).isEqualByComparingTo("1200");
        assertThat(emptied.quantity()).isEqualByComparingTo("0");
        assertThat(List.of(home, car, bars, sovereigns, emptied))
                .allSatisfy(
                        asset -> {
                            assertThat(asset.version()).isZero();
                            assertThat(asset.soldOn()).isNull();
                            assertThat(asset.soldAmount()).isNull();
                            assertThat(asset.soldTransactionId()).isNull();
                        });
        assertThat(List.of(home, car, bars, sovereigns))
                .allSatisfy(asset -> assertThat(asset.sold()).isFalse());
        // A holding at nothing is shown as sold, as the owner asked, though it has no sale on
        // record.
        assertThat(emptied.sold()).isTrue();
        // Net worth is what it was: the home, the car, the bars and the empty holding's typed value
        // (the live holding has no stored price here).
        assertThat(netWorth.netWorth(OWNER).assets().amount()).isEqualByComparingTo("428270");
    }

    @Test
    void the_older_list_is_the_same_list_and_the_new_filters_split_it() {
        assertThat(assets.list(OWNER, null, null, 0, 50).content()).hasSize(5);
        assertThat(assets.list(OWNER, null, AssetStatus.ALL, 0, 50).content()).hasSize(5);
        assertThat(assets.list(OWNER, null, AssetStatus.ACTIVE, 0, 50).content())
                .extracting(AssetView::name)
                .containsExactlyInAnyOrder("Home", "Subaru", "Silver bars", "Gold sovereigns");
        assertThat(assets.list(OWNER, null, AssetStatus.SOLD, 0, 50).content())
                .extracting(AssetView::name)
                .containsExactly("Old coins");
    }

    @Test
    void the_new_checks_hold_in_the_database() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        // A price is never negative; a transaction needs a price; the opening entry has none.
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE metal_entries SET amount = -1 WHERE id = ?",
                                        BARS_BOUGHT))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE metal_entries SET amount = 5 WHERE id = ?",
                                        BARS_OPENING))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE assets SET sold_amount = 5 WHERE id = ?", CAR))
                .as("a price with no sale")
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
