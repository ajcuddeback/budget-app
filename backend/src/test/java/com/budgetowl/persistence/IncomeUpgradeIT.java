package com.budgetowl.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.common.Change;
import com.budgetowl.income.service.IncomeChanges;
import com.budgetowl.income.service.IncomeForPeriod;
import com.budgetowl.income.service.IncomeService;
import com.budgetowl.income.service.IncomeView;
import com.budgetowl.income.service.PayTermsText;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * An instance upgrading across {@code V21} keeps every income figure it had (ADR-0044).
 *
 * <p>The database is migrated to {@code V20} and given the demo household's income sources as an
 * instance from before {@code V21} stored them (`tools/ui/fixtures/demo-data.ts`): a monthly
 * salary, a fortnightly weekend wage, and a retired retainer. The application then starts, Flyway
 * applies {@code V21}, and every month reads as the old arithmetic said — the amount times the
 * paydays, and nothing for the retired source.
 */
@SpringBootTest
class IncomeUpgradeIT {

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("budgetowl")
                    .withUsername("budgetowl")
                    .withPassword("test-only-not-a-secret");

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID HOUSEHOLD = UUID.fromString("00000000-0000-0000-0000-0000000000b1");
    private static final UUID SALARY = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID WEEKEND = UUID.fromString("00000000-0000-0000-0000-0000000000c2");
    private static final UUID RETAINER = UUID.fromString("00000000-0000-0000-0000-0000000000c3");

    /** The amounts {@link #seedAsVersion20StoredIt} writes, which every paycheck must still be. */
    private static final Map<UUID, BigDecimal> SEEDED =
            Map.of(
                    SALARY, new BigDecimal("3200.0000"),
                    WEEKEND, new BigDecimal("220.0000"),
                    RETAINER, new BigDecimal("500.0000"));

    static {
        POSTGRES.start();
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .target("20")
                .load()
                .migrate();
        seedAsVersion20StoredIt();
    }

    @Autowired private IncomeService income;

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
    void everySourceKeepsItsAmountAsTermsThatHaveAlwaysApplied() {
        List<Map<String, Object>> terms =
                new JdbcTemplate(dataSource)
                        .queryForList(
                                """
                                SELECT s.name, t.pay_kind, t.amount = s.amount AS same,
                                       t.effective_from
                                  FROM income_terms t
                                  JOIN income_sources s ON s.id = t.income_source_id
                                 ORDER BY s.name
                                """);

        assertThat(terms).hasSize(3);
        for (Map<String, Object> row : terms) {
            assertThat(row.get("pay_kind")).isEqualTo("FIXED");
            assertThat(row.get("same")).isEqualTo(true);
            assertThat(row.get("effective_from")).isNull();
        }
    }

    @Test
    void theDemoMonthReadsExactlyAsItDidBeforeTheUpgrade() {
        IncomeForPeriod august = income.list(OWNER, YearMonth.of(2026, 8), true);

        assertThat(august.total().amount()).isEqualByComparingTo("3640.00");
        assertThat(figure(august, "Salary")).isEqualTo("3200.0000");
        assertThat(figure(august, "Weekend work")).isEqualTo("440.0000");
        assertThat(figure(august, "Old retainer")).isEqualTo("0.0000");
    }

    @Test
    void everyMonthIsTheAmountTimesThePaydaysAndTheRetiredSourceCountsInNone() {
        for (YearMonth month = YearMonth.of(2025, 1);
                !month.isAfter(YearMonth.of(2027, 12));
                month = month.plusMonths(1)) {
            IncomeForPeriod found = income.list(OWNER, month, true);
            assertThat(found.sources()).hasSize(3);
            for (IncomeView source : found.sources()) {
                assertThat(source.expectedForPeriod().amount())
                        .as(source.name() + " in " + month)
                        .isEqualByComparingTo(
                                SEEDED.get(source.id())
                                        .multiply(BigDecimal.valueOf(source.dates().size())));
                assertThat(source.paychecks()).allMatch(paycheck -> !paycheck.received());
                if (!source.active()) {
                    assertThat(source.dates()).as("retired in " + month).isEmpty();
                    assertThat(source.endDate()).isNull();
                }
            }
            assertThat(figure(found, "Salary")).as("Salary in " + month).isEqualTo("3200.0000");
        }
    }

    /**
     * What a phone from before {@code V21} sends after the upgrade: an amount alone, and retiring
     * with no end date. Rolled back, so the other cases read the seeded figures.
     */
    @Test
    @Transactional
    void anOlderClientsRaiseAndRetirementLeaveThePastAsItWas() {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        YearMonth past = YearMonth.of(2025, 1);

        income.update(
                OWNER, SALARY, olderClient(PayTermsText.fixed("3400.00"), null, versionOf(SALARY)));
        income.update(OWNER, WEEKEND, olderClient(null, false, versionOf(WEEKEND)));

        IncomeForPeriod before = income.list(OWNER, past, true);
        assertThat(figure(before, "Salary")).isEqualTo("3200.0000");
        assertThat(figure(before, "Weekend work"))
                .isEqualTo(
                        new BigDecimal("220.0000")
                                .multiply(BigDecimal.valueOf(paydays(before, "Weekend work")))
                                .toPlainString());
        IncomeForPeriod later = income.list(OWNER, YearMonth.from(today).plusYears(1), true);
        assertThat(figure(later, "Salary")).isEqualTo("3400.0000");
        assertThat(figure(later, "Weekend work")).isEqualTo("0.0000");
        assertThat(
                        later.sources().stream()
                                .filter(source -> source.id().equals(WEEKEND))
                                .findFirst()
                                .orElseThrow()
                                .endDate())
                .isEqualTo(today);
    }

    private long versionOf(UUID source) {
        return income.get(OWNER, source, YearMonth.of(2026, 8)).version();
    }

    private static IncomeChanges olderClient(PayTermsText terms, Boolean active, long version) {
        return new IncomeChanges(
                null,
                terms,
                null,
                null,
                Change.unchanged(),
                Change.unchanged(),
                active,
                null,
                null,
                version);
    }

    private static long paydays(IncomeForPeriod period, String name) {
        return period.sources().stream()
                .filter(source -> source.name().equals(name))
                .findFirst()
                .orElseThrow()
                .dates()
                .size();
    }

    private static String figure(IncomeForPeriod period, String name) {
        return period.sources().stream()
                .filter(source -> source.name().equals(name))
                .findFirst()
                .orElseThrow()
                .expectedForPeriod()
                .amount()
                .toPlainString();
    }

    /** Plain SQL against the V20 schema: no application code from after it touches these rows. */
    private static void seedAsVersion20StoredIt() {
        try (Connection owner =
                DriverManager.getConnection(
                        POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())) {
            owner.setAutoCommit(false);
            insert(
                    owner,
                    "INSERT INTO users (id, email, display_name) VALUES (?, ?, 'Ada')",
                    OWNER,
                    "ada@example.com");
            insert(
                    owner,
                    "INSERT INTO households (id, name, base_currency) VALUES (?, 'Demo', 'USD')",
                    HOUSEHOLD);
            insert(
                    owner,
                    "INSERT INTO household_members (id, household_id, user_id, role)"
                            + " VALUES (gen_random_uuid(), ?, ?, 'OWNER')",
                    HOUSEHOLD,
                    OWNER);
            insert(
                    owner,
                    "INSERT INTO income_sources (id, household_id, name, amount, schedule,"
                            + " day_of_month) VALUES (?, ?, 'Salary', 3200.0000, 'MONTHLY', 28)",
                    SALARY,
                    HOUSEHOLD);
            insert(
                    owner,
                    "INSERT INTO income_sources (id, household_id, name, amount, schedule,"
                            + " day_of_week, anchor_date) VALUES (?, ?, 'Weekend work', 220.0000,"
                            + " 'FORTNIGHTLY', 5, DATE '2026-08-07')",
                    WEEKEND,
                    HOUSEHOLD);
            insert(
                    owner,
                    "INSERT INTO income_sources (id, household_id, name, amount, schedule,"
                            + " day_of_month, active) VALUES (?, ?, 'Old retainer', 500.0000,"
                            + " 'MONTHLY', 15, false)",
                    RETAINER,
                    HOUSEHOLD);
            owner.commit();
        } catch (SQLException e) {
            throw new IllegalStateException("could not seed the V20 database", e);
        }
    }

    private static void insert(Connection connection, String sql, Object... values)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                statement.setObject(i + 1, values[i]);
            }
            statement.executeUpdate();
        }
    }
}
