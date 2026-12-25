package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.budgetowl.asset.domain.MetalEntryKind;
import com.budgetowl.asset.service.InvestmentBankService;
import com.budgetowl.asset.service.InvestmentBankService.BankHolding;
import com.budgetowl.asset.service.InvestmentBankService.BankReport;
import com.budgetowl.asset.service.InvestmentService;
import com.budgetowl.asset.service.InvestmentService.EntryView;
import com.budgetowl.asset.service.InvestmentService.HoldingsView;
import com.budgetowl.asset.service.InvestmentService.PositionView;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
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
 * An existing install upgrading across {@code V88} (docs/features/assets.md, "Investments"): each
 * position's first entry is labelled as the one it was created with, and nothing else changes.
 *
 * <p>The database is migrated to {@code V83}, the last migration of 0.7.0, the release before, and
 * given the demo's brokerage: VTI with the Bought it was added with and a later one dated before
 * it, BND with a later sale, a position the bank reported first, the cash line, and VXUS, whose
 * original Bought was deleted by hand so nothing may be labelled. A second brokerage is valued by
 * the bank (ADR-0071): its fund's figures all came from syncs, the first one a Bought and a later
 * one a Sold. It is then upgraded by the application's own start-up, and a sync after the upgrade
 * must neither be refused nor mark a second opening entry.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class InvestmentOpeningUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID BROKERAGE = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID VTI = UUID.fromString("00000000-0000-0000-0000-0000000000d1");
    private static final UUID BND = UUID.fromString("00000000-0000-0000-0000-0000000000d2");
    private static final UUID AAPL = UUID.fromString("00000000-0000-0000-0000-0000000000d3");
    private static final UUID CASH = UUID.fromString("00000000-0000-0000-0000-0000000000d4");
    private static final UUID BANK_BROKERAGE =
            UUID.fromString("00000000-0000-0000-0000-0000000000c2");
    private static final UUID SCHD = UUID.fromString("00000000-0000-0000-0000-0000000000d5");
    private static final UUID VXUS = UUID.fromString("00000000-0000-0000-0000-0000000000d6");

    private static final UUID VTI_OPENING = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    private static final UUID VTI_BOUGHT = UUID.fromString("00000000-0000-0000-0000-0000000000e2");
    private static final UUID BND_OPENING = UUID.fromString("00000000-0000-0000-0000-0000000000e3");
    private static final UUID BND_SOLD = UUID.fromString("00000000-0000-0000-0000-0000000000e4");
    private static final UUID AAPL_FROM_BANK =
            UUID.fromString("00000000-0000-0000-0000-0000000000e5");
    private static final UUID CASH_OPENING =
            UUID.fromString("00000000-0000-0000-0000-0000000000e6");
    private static final UUID VTI_BACKDATED =
            UUID.fromString("00000000-0000-0000-0000-0000000000e7");
    private static final UUID SCHD_FIRST_SYNC =
            UUID.fromString("00000000-0000-0000-0000-0000000000e8");
    private static final UUID SCHD_LATER_SYNC =
            UUID.fromString("00000000-0000-0000-0000-0000000000e9");
    private static final UUID VXUS_LATER = UUID.fromString("00000000-0000-0000-0000-0000000000ea");

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "83");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO assets (id, household_id, name, kind, currency, valuation,"
                            + " created_at, updated_at) VALUES (?, ?, 'Retirement brokerage',"
                            + " 'INVESTMENT', 'USD', 'HOLDINGS', now(), now())",
                    BROKERAGE,
                    DEMO);
            position(owner, VTI, "VTI", "FUND", "MANUAL", "43.5", 1);
            entry(owner, VTI_OPENING, VTI, "BOUGHT", TODAY.minusDays(170), "40", "MANUAL", 1);
            entry(owner, VTI_BOUGHT, VTI, "BOUGHT", TODAY.minusDays(80), "2.5", "MANUAL", 2);
            // Typed later, dated before the opening: the oldest date, but not the first entry.
            entry(owner, VTI_BACKDATED, VTI, "BOUGHT", TODAY.minusDays(200), "1", "MANUAL", 7);
            position(owner, BND, "BND", "BOND", "MANUAL", "60", 3);
            entry(owner, BND_OPENING, BND, "BOUGHT", TODAY.minusDays(170), "70", "MANUAL", 3);
            entry(owner, BND_SOLD, BND, "SOLD", TODAY.minusDays(20), "10", "MANUAL", 4);
            position(owner, AAPL, "AAPL", "STOCK", "BANK", "12", 5);
            entry(owner, AAPL_FROM_BANK, AAPL, "BOUGHT", TODAY.minusDays(5), "12", "BANK", 5);
            position(owner, CASH, null, "CASH", "MANUAL", "1250", 6);
            // Its original Bought was deleted by hand: what is left was typed an hour after the
            // position was added, so it is a purchase, not the entry it was created with.
            position(owner, VXUS, "VXUS", "FUND", "MANUAL", "5", 10);
            entry(owner, VXUS_LATER, VXUS, "BOUGHT", TODAY.minusDays(60), "5", "MANUAL", 11);
            entry(owner, CASH_OPENING, CASH, "BOUGHT", TODAY.minusDays(170), "1250", "MANUAL", 6);
            PayoffPlanExtraUpgradeIT.update(
                    owner,
                    "INSERT INTO assets (id, household_id, name, kind, currency, valuation,"
                            + " created_at, updated_at) VALUES (?, ?, 'Linked brokerage',"
                            + " 'INVESTMENT', 'USD', 'MANUAL', now(), now())",
                    BANK_BROKERAGE,
                    DEMO);
            position(owner, BANK_BROKERAGE, SCHD, "SCHD", "OTHER", "BANK", "20", 8);
            entry(
                    owner,
                    BANK_BROKERAGE,
                    SCHD_FIRST_SYNC,
                    SCHD,
                    "BOUGHT",
                    TODAY.minusDays(30),
                    "25",
                    "BANK",
                    8);
            entry(
                    owner,
                    BANK_BROKERAGE,
                    SCHD_LATER_SYNC,
                    SCHD,
                    "SOLD",
                    TODAY.minusDays(10),
                    "5",
                    "BANK",
                    9);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V83 database", e);
        }
    }

    private static void position(
            Connection owner,
            UUID id,
            String symbol,
            String type,
            String source,
            String quantity,
            int order)
            throws SQLException {
        position(owner, BROKERAGE, id, symbol, type, source, quantity, order);
    }

    private static void position(
            Connection owner,
            UUID asset,
            UUID id,
            String symbol,
            String type,
            String source,
            String quantity,
            int order)
            throws SQLException {
        // Saved a moment before the entry of the same order, as one request saves both.
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO investment_positions (id, household_id, asset_id, symbol,"
                        + " security_type, source, quantity, created_at)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?::numeric, ?)",
                id,
                DEMO,
                asset,
                symbol,
                type,
                source,
                quantity,
                created(order).minusNanos(200_000_000));
    }

    /** The {@code order}th save, an hour apart, so first and later are never close. */
    private static OffsetDateTime created(int order) {
        return OffsetDateTime.of(TODAY.minusDays(170), LocalTime.MIDNIGHT, ZoneOffset.UTC)
                .plusHours(order);
    }

    private static void entry(
            Connection owner,
            UUID id,
            UUID position,
            String kind,
            LocalDate day,
            String quantity,
            String source,
            int order)
            throws SQLException {
        entry(owner, BROKERAGE, id, position, kind, day, quantity, source, order);
    }

    /** {@code order} sets created_at so "the earliest-created" is unambiguous. */
    private static void entry(
            Connection owner,
            UUID asset,
            UUID id,
            UUID position,
            String kind,
            LocalDate day,
            String quantity,
            String source,
            int order)
            throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO investment_entries (id, household_id, asset_id, position_id, kind,"
                        + " entry_date, quantity, source, created_at)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?::numeric, ?, ?)",
                id,
                DEMO,
                asset,
                position,
                kind,
                day,
                quantity,
                source,
                created(order));
    }

    @Autowired private InvestmentService investments;
    @Autowired private InvestmentBankService bank;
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
    void each_positions_first_entry_is_its_opening_one_and_no_other_entry_is() {
        assertThat(openings(VTI)).containsExactly(VTI_OPENING);
        assertThat(openings(BND)).containsExactly(BND_OPENING);
        assertThat(openings(AAPL)).containsExactly(AAPL_FROM_BANK);
        assertThat(openings(CASH)).containsExactly(CASH_OPENING);
        assertThat(openings(VXUS)).as("a first entry deleted before the upgrade").isEmpty();
        assertThat(
                        new JdbcTemplate(dataSource)
                                .queryForObject(
                                        "SELECT count(*) FROM investment_entries"
                                                + " WHERE opening AND asset_id = ?",
                                        Long.class,
                                        BROKERAGE))
                .isEqualTo(4);
    }

    @Test
    void a_position_the_bank_keeps_is_marked_by_its_first_sync_and_a_later_sync_adds_no_opening() {
        assertThat(openings(BANK_BROKERAGE, SCHD)).containsExactly(SCHD_FIRST_SYNC);

        // The bank now says 18 SCHD and a new holding, MSFT: a Sold of 2, which the
        // never-below-zero
        // rule allows, and MSFT's first figure, which is its opening entry.
        int applied =
                bank.recordFromSync(
                        DEMO,
                        BANK_BROKERAGE,
                        new BankReport(
                                null,
                                TODAY,
                                Optional.of(
                                        List.of(
                                                new BankHolding(
                                                        "SCHD",
                                                        null,
                                                        new BigDecimal("18"),
                                                        new BigDecimal("504")),
                                                new BankHolding(
                                                        "MSFT",
                                                        "Microsoft",
                                                        new BigDecimal("3"),
                                                        new BigDecimal("1260")))),
                                false));

        assertThat(applied).isEqualTo(2);
        List<EntryView> schd = investments.entries(OWNER, BANK_BROKERAGE, SCHD, 0, 50).content();
        assertThat(schd)
                .extracting(
                        EntryView::kind,
                        entry -> entry.quantity().toPlainString(),
                        EntryView::opening)
                .containsExactly(
                        tuple(MetalEntryKind.SOLD, "2.00000000", false),
                        tuple(MetalEntryKind.SOLD, "5.00000000", false),
                        tuple(MetalEntryKind.BOUGHT, "25.00000000", true));
        HoldingsView held = investments.holdings(OWNER, BANK_BROKERAGE, "1m");
        assertThat(held.positions())
                .extracting(PositionView::symbol, position -> position.quantity().toPlainString())
                .containsExactlyInAnyOrder(
                        tuple("SCHD", "18.00000000"), tuple("MSFT", "3.00000000"));
        UUID msft =
                held.positions().stream()
                        .filter(position -> "MSFT".equals(position.symbol()))
                        .findFirst()
                        .orElseThrow()
                        .id();
        assertThat(investments.entries(OWNER, BANK_BROKERAGE, msft, 0, 50).content())
                .extracting(EntryView::kind, EntryView::opening)
                .containsExactly(tuple(MetalEntryKind.BOUGHT, true));
    }

    @Test
    void every_entry_and_figure_is_what_it_was() {
        List<EntryView> vti = investments.entries(OWNER, BROKERAGE, VTI, 0, 50).content();
        HoldingsView holdings = investments.holdings(OWNER, BROKERAGE, "1m");

        assertThat(vti)
                .extracting(EntryView::date, entry -> entry.quantity().toPlainString())
                .containsExactly(
                        tuple(TODAY.minusDays(80), "2.50000000"),
                        tuple(TODAY.minusDays(170), "40.00000000"),
                        tuple(TODAY.minusDays(200), "1.00000000"));
        assertThat(holdings.positions())
                .extracting(PositionView::symbol, position -> position.quantity().toPlainString())
                .containsExactlyInAnyOrder(
                        tuple("VTI", "43.50000000"),
                        tuple("BND", "60.00000000"),
                        tuple("AAPL", "12.00000000"),
                        tuple("VXUS", "5.00000000"));
        assertThat(holdings.cash().quantity()).isEqualByComparingTo("1250");
    }

    @Test
    void the_database_keeps_one_opening_per_position_and_only_on_a_bought() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE investment_entries SET opening = true WHERE id = ?",
                                        VTI_BOUGHT))
                .as("a second opening entry")
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(
                        () ->
                                jdbc.update(
                                        "UPDATE investment_entries SET opening = true WHERE id = ?",
                                        BND_SOLD))
                .as("a sale as the opening entry")
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private List<UUID> openings(UUID position) {
        return openings(BROKERAGE, position);
    }

    private List<UUID> openings(UUID asset, UUID position) {
        return investments.entries(OWNER, asset, position, 0, 50).content().stream()
                .filter(EntryView::opening)
                .map(EntryView::id)
                .toList();
    }
}
