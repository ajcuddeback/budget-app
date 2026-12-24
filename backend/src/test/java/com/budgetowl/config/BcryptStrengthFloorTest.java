package com.budgetowl.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/**
 * A self-hoster who sets {@code BCRYPT_STRENGTH} below 12 gets an application that refuses to start
 * and says why, not one that quietly hashes every new password more cheaply. Bound through Spring
 * the way the running application binds it, so the check cannot be bypassed by binding.
 */
class BcryptStrengthFloorTest {

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(SecurityProperties.class)
    static class Binding {}

    private final ApplicationContextRunner context =
            new ApplicationContextRunner().withUserConfiguration(Binding.class);

    @Test
    void refusesToStartBelowTwelveAndNamesTheSetting() {
        context.withPropertyValues("budgetowl.security.bcrypt-strength=11")
                .run(
                        started -> {
                            assertThat(started).hasFailed();
                            assertThat(started.getStartupFailure())
                                    .rootCause()
                                    .hasMessageContaining("BCRYPT_STRENGTH")
                                    .hasMessageContaining("at least 12");
                        });
    }

    @Test
    void refusesTheCostTheTestSuiteUses() {
        context.withPropertyValues("budgetowl.security.bcrypt-strength=4")
                .run(started -> assertThat(started).hasFailed());
    }

    @Test
    void startsAtTwelveAndAboveSoAnInstallCanRaiseIt() {
        for (int strength : new int[] {12, 14}) {
            context.withPropertyValues("budgetowl.security.bcrypt-strength=" + strength)
                    .run(
                            started -> {
                                assertThat(started).hasNotFailed();
                                assertThat(
                                                started.getBean(SecurityProperties.class)
                                                        .bcryptStrength())
                                        .isEqualTo(strength);
                            });
        }
    }

    @Test
    void theEncoderTheApplicationBuildsHashesAtTheConfiguredCost() {
        // The API suite swaps this bean for a cheap one (FastPasswordHashing), so this is the one
        // place the real encoder's cost is checked: a stored hash records its cost after "$2a$".
        SecurityProperties atTwelve =
                new SecurityProperties(
                        12,
                        new SecurityProperties.Session(Duration.ofHours(12)),
                        new SecurityProperties.Token(Duration.ofDays(30), Duration.ofDays(180)),
                        new SecurityProperties.RateLimit(
                                3, Duration.ofSeconds(1), Duration.ofMinutes(1)));

        String stored =
                new SecurityConfig().passwordEncoder(atTwelve).encode("example-passphrase");

        assertThat(stored).startsWith("{bcrypt}$2a$12$");
    }
}
