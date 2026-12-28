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

    @Test
    void the_audit_trail_is_covered_by_no_scope_not_even_the_whole_app() {
        for (LevelScope scope : LevelScope.values()) {
            assertThat(scope.covers("com.budgetowl.audit")).as(scope.name()).isFalse();
        }
        assertThat(LevelScope.APP.covers("com.budgetowl.auditor.X")).isTrue();
    }

    @Test
    void only_debug_and_trace_are_ever_stored() {
        Instant at = Instant.parse("2026-12-27T09:00:00Z");

        for (Severity quiet : new Severity[] {Severity.ERROR, Severity.WARN, Severity.INFO}) {
            org.assertj.core.api.Assertions.assertThatThrownBy(
                            () -> new StoredLevel(LevelScope.APP, quiet, at, at, null))
                    .as(quiet.name())
                    .isInstanceOf(IllegalArgumentException.class);
        }
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> new StoredLevel(LevelScope.APP, Severity.DEBUG, null, at, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(Severity.WARN.isQuieterThan(Severity.INFO)).isTrue();
        assertThat(Severity.DEBUG.isQuieterThan(Severity.INFO)).isFalse();
    }
}
