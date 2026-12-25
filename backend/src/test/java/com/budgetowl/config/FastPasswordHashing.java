package com.budgetowl.config;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * The production password encoder at BCrypt cost 4, for the test suite only. Cost 12 spends about
 * 250 ms per login, which turns the API suite into something nobody runs. Configuration cannot
 * lower the cost ({@link SecurityProperties} refuses), so the suite replaces the bean, built by the
 * same factory so a stored hash still carries its {@code {bcrypt}} prefix.
 */
@TestConfiguration(proxyBeanMethods = false)
public class FastPasswordHashing {

    private static final int TEST_ONLY_STRENGTH = 4;

    @Bean
    @Primary
    PasswordEncoder fastPasswordEncoder() {
        return SecurityConfig.delegatingPasswordEncoder(TEST_ONLY_STRENGTH);
    }
}
