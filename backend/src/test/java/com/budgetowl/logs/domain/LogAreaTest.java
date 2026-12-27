package com.budgetowl.logs.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LogAreaTest {

    @ParameterizedTest
    @CsvSource({
        "com.budgetowl.bank.service.BankSyncWriter, BANK_SYNC",
        "com.budgetowl.bankmatch.service.X, BANK_SYNC",
        "com.budgetowl.bankpair.service.BankPairService, BANK_SYNC",
        "com.budgetowl.imports.service.ImportService, IMPORTS",
        "com.budgetowl.auth.service.AuthenticationService, AUTH",
        "com.budgetowl.household.service.InvitationService, AUTH",
        "com.budgetowl.debt.service.DebtService, DEBT",
        "com.budgetowl.planner.service.PlannerService, PLANNER",
        "com.budgetowl.common.web.CorrelationIdFilter, WEB_REQUESTS",
        "com.budgetowl.goal.service.GoalService, OTHER",
        "com.budgetowl, OTHER",
        "org.springframework.boot.SpringApplication, FRAMEWORK",
        "com.zaxxer.hikari.HikariDataSource, FRAMEWORK",
        "com.budgetowlx.bank.Lookalike, FRAMEWORK"
    })
    void a_logger_belongs_to_the_area_of_its_package(String logger, LogArea area) {
        assertThat(LogArea.of(logger)).isEqualTo(area);
    }

    @Test
    void a_missing_logger_is_framework() {
        assertThat(LogArea.of(null)).isEqualTo(LogArea.FRAMEWORK);
    }

    @Test
    void a_minimum_level_shows_itself_and_everything_worse() {
        assertThat(Severity.WARN.andWorse()).containsExactly("ERROR", "WARN");
        assertThat(Severity.TRACE.andWorse()).hasSize(5);
        assertThat(Severity.ERROR.atLeast(Severity.INFO)).isTrue();
        assertThat(Severity.DEBUG.atLeast(Severity.INFO)).isFalse();
        assertThat(Severity.fromLogback("warn")).contains(Severity.WARN);
        assertThat(Severity.fromLogback("NOPE")).isEmpty();
        assertThat(Severity.fromLogback(null)).isEmpty();
    }

    @Test
    void a_search_is_matched_as_text_and_never_as_a_pattern() {
        Instant now = Instant.parse("2026-12-27T09:00:00Z");
        LogFilter filter =
                new LogFilter(now.minus(Duration.ofDays(1)), now, null, null, "100%_off\\", null);

        assertThat(filter.likePattern()).isEqualTo("%100\\%\\_off\\\\%");
    }

    @Test
    void a_stored_debug_level_ends_at_its_expiry() {
        Instant at = Instant.parse("2026-12-27T09:00:00Z");
        StoredLevel debug =
                new StoredLevel(
                        LevelScope.BANK_SYNC, Severity.DEBUG, at, at.minusSeconds(60), null);

        assertThat(debug.expiredAt(at.minusSeconds(1))).isFalse();
        assertThat(debug.expiredAt(at)).isTrue();
    }
}
