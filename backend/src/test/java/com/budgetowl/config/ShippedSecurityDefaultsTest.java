package com.budgetowl.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySourcesPropertyResolver;
import org.springframework.core.io.ClassPathResource;

/**
 * What an install gets when it sets nothing: the shipped {@code application.yml} alone, resolved
 * with no environment at all, so a variable on the machine running the test cannot hide a weak
 * default.
 */
class ShippedSecurityDefaultsTest {

    @Test
    void anInstallThatSetsNothingHashesPasswordsAtCostTwelveOrMore() throws IOException {
        // Legacy defect 4 (docs/domain/legacy-app.md): bcrypt cost 10. The suite hashes at 4
        // (FastPasswordHashing), so nothing else would notice the shipped default dropping;
        // BcryptStrengthFloorTest covers a value an install sets.
        MutablePropertySources sources = new MutablePropertySources();
        new YamlPropertySourceLoader()
                .load("application.yml", new ClassPathResource("application.yml"))
                .forEach(sources::addLast);

        Integer strength =
                new PropertySourcesPropertyResolver(sources)
                        .getProperty("budgetowl.security.bcrypt-strength", Integer.class);

        assertThat(strength).isGreaterThanOrEqualTo(12);
    }
}
