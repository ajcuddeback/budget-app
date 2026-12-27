package com.budgetowl.logs.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.budgetowl.logs.domain.LevelScope;
import com.budgetowl.logs.domain.Severity;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;

/**
 * The only code that changes a level at run time: Budget Owl's packages only, and never the loggers
 * that print credentials (docs/features/logs.md rule 5, ADR-0090).
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class LogLevelControlTest {

    private final LoggingSystem logging = LoggingSystem.get(getClass().getClassLoader());
    private LogLevelControl control;

    @BeforeEach
    void build() {
        logging.setLogLevel("com.budgetowl", LogLevel.INFO);
        control = new LogLevelControl(logging);
    }

    @AfterEach
    void reset() {
        control.apply(Map.of());
        logging.setLogLevel("com.budgetowl", null);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "org.apache.hc.client5.http.wire",
                "org.apache.hc.client5.http.headers",
                "org.hibernate.SQL",
                "org.hibernate.orm.jdbc.bind",
                "org.springframework.security.web.FilterChainProxy",
                "org.springframework.web.servlet.DispatcherServlet",
                "org.apache.coyote.http11.Http11InputBuffer",
                "org.apache.tomcat.util.http.Rfc6265CookieProcessor",
                "org.postgresql.Driver",
                "com.zaxxer.hikari",
                "com.budgetowl.audit",
                "ROOT",
                "com.budgetowlx.lookalike",
                ""
            })
    void a_logger_outside_budget_owl_or_on_the_deny_list_is_refused(String name) {
        assertThat(LogLevelControl.allowed(name)).isFalse();
        assertThatThrownBy(() -> control.set(name, LogLevel.TRACE))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void a_refused_logger_is_left_at_its_level() {
        String wire = "org.apache.hc.client5.http.wire";
        boolean before = LoggerFactory.getLogger(wire).isDebugEnabled();

        assertThatThrownBy(() -> control.set(wire, LogLevel.TRACE))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(LoggerFactory.getLogger(wire).isDebugEnabled()).isEqualTo(before);
    }

    @Test
    void no_scope_names_a_logger_the_deny_list_refuses() {
        for (LevelScope scope : LevelScope.values()) {
            assertThat(scope.loggers())
                    .as(scope.name())
                    .isNotEmpty()
                    .allSatisfy(logger -> assertThat(LogLevelControl.allowed(logger)).isTrue());
        }
    }

    @Test
    void an_area_is_raised_for_its_own_packages_only() {
        control.apply(Map.of(LevelScope.BANK_SYNC, Severity.DEBUG));

        assertThat(
                        LoggerFactory.getLogger("com.budgetowl.bank.service.BankSyncWriter")
                                .isDebugEnabled())
                .isTrue();
        assertThat(LoggerFactory.getLogger("com.budgetowl.bankpair.service.X").isDebugEnabled())
                .isTrue();
        assertThat(LoggerFactory.getLogger("com.budgetowl.debt.service.X").isDebugEnabled())
                .isFalse();
        assertThat(LoggerFactory.getLogger("org.apache.hc.client5.http.wire").isDebugEnabled())
                .isFalse();
        assertThat(control.effective(LevelScope.BANK_SYNC)).isEqualTo(Severity.DEBUG);
        assertThat(control.effective(LevelScope.APP)).isEqualTo(Severity.INFO);
    }

    @Test
    void an_areas_own_level_wins_over_the_apps() {
        control.apply(Map.of(LevelScope.APP, Severity.TRACE, LevelScope.IMPORTS, Severity.DEBUG));

        assertThat(LoggerFactory.getLogger("com.budgetowl.imports.service.X").isDebugEnabled())
                .isTrue();
        assertThat(LoggerFactory.getLogger("com.budgetowl.imports.service.X").isTraceEnabled())
                .isFalse();
        assertThat(LoggerFactory.getLogger("com.budgetowl.auth.service.X").isTraceEnabled())
                .isTrue();
        assertThat(control.effective(LevelScope.AUTH)).isEqualTo(Severity.TRACE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"WARN", "ERROR", "INFO"})
    void nothing_is_ever_applied_quieter_than_info(String level) {
        control.apply(
                Map.of(LevelScope.APP, Severity.valueOf(level), LevelScope.AUTH, Severity.ERROR));

        assertThat(LoggerFactory.getLogger("com.budgetowl.auth.service.X").isInfoEnabled())
                .isTrue();
        assertThat(LoggerFactory.getLogger("com.budgetowl.debt.service.X").isInfoEnabled())
                .isTrue();
        assertThat(control.effective(LevelScope.APP)).isEqualTo(Severity.INFO);
        assertThat(control.effective(LevelScope.AUTH)).isEqualTo(Severity.INFO);
    }

    @Test
    void the_audit_trail_is_in_no_scope() {
        for (LevelScope scope : LevelScope.values()) {
            assertThat(scope.loggers()).as(scope.name()).doesNotContain("com.budgetowl.audit");
        }
        assertThat(com.budgetowl.logs.domain.LogArea.of("com.budgetowl.audit"))
                .isEqualTo(com.budgetowl.logs.domain.LogArea.OTHER);
    }

    @Test
    void a_scope_no_longer_stored_goes_back_to_its_start_up_level() {
        control.apply(Map.of(LevelScope.APP, Severity.TRACE, LevelScope.DEBT, Severity.DEBUG));

        control.apply(Map.of());

        assertThat(control.effective(LevelScope.APP)).isEqualTo(Severity.INFO);
        assertThat(control.effective(LevelScope.DEBT)).isEqualTo(Severity.INFO);
        assertThat(LoggerFactory.getLogger("com.budgetowl.debt.X").isDebugEnabled()).isFalse();
    }
}
