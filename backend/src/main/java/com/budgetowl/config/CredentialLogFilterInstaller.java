package com.budgetowl.config;

import com.budgetowl.common.web.CredentialPathLogFilter;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.boot.context.logging.LoggingApplicationListener;
import org.springframework.context.ApplicationListener;
import org.springframework.core.Ordered;

/**
 * Puts {@link CredentialPathLogFilter} in front of every logger the moment Spring Boot has set
 * logging up.
 *
 * <p>Not a bean, and not a call from {@code main}: Spring Boot resets Logback when it initialises
 * logging, which clears every turbo filter, and it does that after {@code main} has started and
 * before any bean exists. Registered in {@code META-INF/spring.factories} and ordered directly
 * after {@link LoggingApplicationListener}, this runs immediately after that reset, for every
 * {@code SpringApplication} — the server, and every test context, slices included, so a test
 * context that resets logging cannot leave a cached one unprotected.
 */
public final class CredentialLogFilterInstaller
        implements ApplicationListener<ApplicationEnvironmentPreparedEvent>, Ordered {

    @Override
    public void onApplicationEvent(ApplicationEnvironmentPreparedEvent event) {
        CredentialPathLogFilter.install();
    }

    @Override
    public int getOrder() {
        return LoggingApplicationListener.DEFAULT_ORDER + 1;
    }
}
