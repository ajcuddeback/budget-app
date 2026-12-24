package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.bill.service.BillService;
import com.budgetowl.calendar.service.CalendarFeedService;
import com.budgetowl.calendar.service.IssuedCalendarFeed;
import com.budgetowl.common.OpaqueToken;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An instance upgrading from 0.6.11 to 0.7.0 across {@code V80} (#153, calendar-feed.md, ADR-0075):
 * calendar links are off, nobody has one, the feed route answers nothing, and the bills read as
 * they did.
 *
 * <p>The database is migrated to {@code V67}, the last migration 0.6.11 shipped, and given two of
 * the demo household's bills ({@code tools/ui/fixtures/demo-data.ts}): rent on the 1st and a weekly
 * cleaner. The application then starts and Flyway applies everything 0.7.0 adds, {@code V80} among
 * it.
 */
@SpringBootTest
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class CalendarFeedUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES = PayoffPlanExtraUpgradeIT.container();

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID DEMO = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID RENT = UUID.fromString("00000000-0000-0000-0000-0000000000f1");
    private static final UUID CLEANER = UUID.fromString("00000000-0000-0000-0000-0000000000f2");

    static {
        POSTGRES.start();
        PayoffPlanExtraUpgradeIT.migrate(POSTGRES, "67");
        try (Connection owner = PayoffPlanExtraUpgradeIT.connect(POSTGRES)) {
            owner.setAutoCommit(false);
            PayoffPlanExtraUpgradeIT.household(owner, OWNER, "ada@example.com", DEMO, "Demo");
            bill(owner, RENT, "Rent", "1450.00", "'MONTHLY', 1, NULL");
            terms(owner, RENT, null, "1450.00");
            bill(owner, CLEANER, "Cleaner", "60.00", "'WEEKLY', NULL, 5");
            terms(owner, CLEANER, null, "60.00");
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V67 database", e);
        }
    }

    private static void bill(Connection owner, UUID id, String name, String amount, String schedule)
            throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO bills (id, household_id, name, expected_amount, schedule, day_of_month,"
                        + " day_of_week, amount_varies, active) VALUES (?, ?, ?, ?::numeric, "
                        + schedule
                        + ", false, true)",
                id,
                DEMO,
                name,
                amount);
    }

    private static void terms(Connection owner, UUID bill, String from, String amount)
            throws SQLException {
        PayoffPlanExtraUpgradeIT.update(
                owner,
                "INSERT INTO bill_terms (id, household_id, bill_id, effective_from,"
                        + " expected_amount, amount_varies) VALUES (gen_random_uuid(), ?, ?,"
                        + " ?::date, ?::numeric, false)",
                DEMO,
                bill,
                from,
                amount);
    }

    @Autowired private DataSource dataSource;
    @Autowired private CalendarFeedService feeds;
    @Autowired private BillService bills;

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
    }

    @Test
    void calendar_links_start_off_with_none_made_and_the_route_answers_nothing() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        assertThat(
                        jdbc.queryForObject(
                                "SELECT calendar_feeds_enabled FROM instance_settings",
                                Boolean.class))
                .isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM calendar_feeds", Long.class)).isZero();
        assertThat(feeds.overview(OWNER).available()).isFalse();
        assertThat(feeds.overview(OWNER).feeds()).isEmpty();
        assertThat(feeds.render(OpaqueToken.generate().value() + ".ics", "192.0.2.1")).isEmpty();
    }

    @Test
    void the_demo_bills_read_as_they_did_and_once_switched_on_reach_a_feed_without_amounts() {
        YearMonth thisMonth = YearMonth.now(ZoneOffset.UTC);
        assertThat(bills.list(OWNER, thisMonth, true).bills()).hasSize(2);

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("UPDATE instance_settings SET calendar_feeds_enabled = true");
        try {
            IssuedCalendarFeed issued = feeds.create(OWNER, false);
            String file = issued.secretPath().substring("/cal/".length());

            String calendar = feeds.render(file, "192.0.2.1").orElseThrow();

            assertThat(calendar)
                    .contains("SUMMARY:Rent due\r\n")
                    .contains("SUMMARY:Cleaner due\r\n");
            assertThat(calendar).doesNotContain("1450").doesNotContain("1,450");
        } finally {
            jdbc.update("DELETE FROM calendar_feeds");
            jdbc.update("UPDATE instance_settings SET calendar_feeds_enabled = false");
        }
    }
}
