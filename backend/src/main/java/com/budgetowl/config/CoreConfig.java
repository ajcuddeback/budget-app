package com.budgetowl.config;

import com.budgetowl.common.web.CorrelationIdFilter;
import com.budgetowl.common.web.MoneyJsonModule;
import com.budgetowl.debt.service.DebtTermsSolver;
import com.budgetowl.debt.service.PayoffLadder;
import com.budgetowl.instance.service.InstanceTimeZone;
import java.time.Clock;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.type.LogicalType;

/** Beans that are not about security but are needed everywhere. */
@Configuration
public class CoreConfig {

    /**
     * Amounts are strings on the wire, never JSON numbers (ADR-0006). Registered as a bean so it
     * applies to <em>every</em> {@code ObjectMapper} Spring Boot builds, rather than to the one
     * mapper somebody remembered to configure.
     */
    @Bean
    MoneyJsonModule moneyJsonModule() {
        return new MoneyJsonModule();
    }

    /**
     * A JSON number is never accepted where this API expects text.
     *
     * <p>This closes the hole {@link MoneyJsonModule} cannot reach. Amounts are declared as {@code
     * String} on request DTOs so that a malformed one is a {@code validation-failed} naming the
     * field — but Jackson will happily coerce {@code {"openingBalance": 1234.56}} into the string
     * {@code "1234.56"}, and the module's deserializer never runs. The digits in that request are
     * already whatever the client's double rounded to (docs/memory/gotchas.md), so accepting them
     * silently is exactly the failure ADR-0006 exists to prevent — and an integration test proved
     * it was a {@code 201} before this bean existed.
     *
     * <p>Applied to every textual target rather than only to amounts, because a client sending a
     * number where a name belongs is also a mistake worth answering with a {@code 400}: {@code
     * fail-on-unknown-properties} already says a typo is an error rather than a guess, and this is
     * the same principle one level down.
     */
    @Bean
    JsonMapperBuilderCustomizer refuseCoercionIntoText() {
        return CoreConfig::refuseCoercion;
    }

    /**
     * The coercion rules above, as one function, so a mapper built by hand (the planner's strict
     * payload reader) applies exactly the application's and cannot drift from it.
     */
    public static void refuseCoercion(tools.jackson.databind.json.JsonMapper.Builder builder) {
        builder.withCoercionConfig(
                        LogicalType.Textual,
                        coercion -> {
                            coercion.setCoercion(CoercionInputShape.Integer, CoercionAction.Fail);
                            coercion.setCoercion(CoercionInputShape.Float, CoercionAction.Fail);
                            coercion.setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail);
                        })
                // An enum bound from a JSON integer is its ORDINAL, so {"role":0} was a silent
                // OWNER and {"role":2} a silent VIEWER. Role is the highest-value authorization
                // control this app has (security-model.md), so a typo must not grant it.
                .withCoercionConfig(
                        LogicalType.Enum,
                        coercion -> {
                            coercion.setCoercion(CoercionInputShape.Integer, CoercionAction.Fail);
                            coercion.setCoercion(CoercionInputShape.Float, CoercionAction.Fail);
                            coercion.setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail);
                        });
    }

    /**
     * Injected rather than called statically, so a test can fix time instead of waiting for it —
     * and so nothing in production calls {@code Instant.now()} at a point a test cannot reach
     * (docs/guides/testing-style.md).
     *
     * <p>Its zone is the instance's time zone, which the administrator sets, so "today" and "this
     * month" are the household's and not Greenwich's: at 8 p.m. in New York on the 30th it is still
     * the 30th. Instants are stored as they are; only dates read from the clock change (ADR-0053).
     */
    @Bean
    Clock clock(InstanceTimeZone timeZone) {
        return timeZone.clock();
    }

    /**
     * The debt arithmetic, as beans rather than as {@code @Component} scanning.
     *
     * <p>Both are stateless, thread-safe and hold no clock, no repository and no household, which
     * is what keeps them unit-testable with no Spring context at all — {@code DebtTermsSolverTest}
     * and {@code PayoffLadderTest} construct them directly. Declaring them here rather than
     * annotating them keeps that true: nothing in either class knows it is in an application.
     */
    @Bean
    DebtTermsSolver debtTermsSolver() {
        return new DebtTermsSolver();
    }

    @Bean
    PayoffLadder payoffLadder(DebtTermsSolver solver) {
        return new PayoffLadder(solver);
    }

    /**
     * Every request's correlation id (docs/features/logs.md rule 7), first in the chain — ahead of
     * Spring Security — so a refused request's lines and its {@code 401} or {@code 403} carry it
     * too.
     */
    @Bean
    FilterRegistrationBean<CorrelationIdFilter> correlationIdFilter() {
        FilterRegistrationBean<CorrelationIdFilter> registration =
                new FilterRegistrationBean<>(new CorrelationIdFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }
}
