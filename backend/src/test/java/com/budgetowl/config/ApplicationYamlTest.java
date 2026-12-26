package com.budgetowl.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.bank.service.ProviderUrlPolicy;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.yaml.snakeyaml.Yaml;

/**
 * application.yml is nested where the code reads it. Until 0.8.0 the bank connections block sat
 * under {@code logging:}, so none of its defaults applied and {@code BUDGETOWL_KEY_DIR} and {@code
 * BUDGETOWL_SIMPLEFIN_HOSTS} were silently ignored; nothing failed, because every property had a
 * default in code too.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class ApplicationYamlTest {

    /** The only top-level blocks: Spring's own, and ours under {@code budgetowl:}. */
    private static final Set<String> TOP_LEVEL =
            Set.of("spring", "server", "management", "logging", "budgetowl");

    /** Spring Boot's own {@code logging.*} keys. Nothing of the app's belongs there. */
    private static final Set<String> LOGGING_KEYS =
            Set.of(
                    "level",
                    "group",
                    "pattern",
                    "file",
                    "charset",
                    "config",
                    "threshold",
                    "structured",
                    "register-shutdown-hook",
                    "include-application-name");

    /** Blocks under {@code budgetowl:} that no {@code @ConfigurationProperties} record reads. */
    private static final Set<String> READ_ELSEWHERE = Set.of("version", "idempotency");

    @Test
    void only_springs_blocks_and_budgetowl_are_at_the_top_and_logging_holds_only_logging()
            throws IOException {
        Map<String, Object> yaml = yaml();

        assertThat(yaml.keySet()).isSubsetOf(TOP_LEVEL);
        assertThat(child(yaml, "logging").keySet()).isSubsetOf(LOGGING_KEYS);
    }

    @Test
    void every_budgetowl_prefix_the_code_declares_is_under_budgetowl_and_nowhere_else()
            throws IOException {
        Map<String, Object> yaml = yaml();
        Map<String, Object> ours = child(yaml, "budgetowl");
        Set<String> declared = declaredBlocks();
        assertThat(declared).contains("connections", "notifications", "security");

        for (String other : List.of("spring", "server", "management", "logging")) {
            assertThat(child(yaml, other).keySet())
                    .as("a budgetowl block nested under %s:", other)
                    .doesNotContainAnyElementsOf(union(declared, READ_ELSEWHERE));
        }
        assertThat(ours.keySet())
                .as("every block under budgetowl: is one the code reads")
                .isSubsetOf(union(declared, READ_ELSEWHERE));
    }

    @Test
    void the_connections_defaults_apply_with_nothing_set() throws IOException {
        BankConnectionsProperties properties = connections(Map.of());

        assertThat(properties.key()).isEmpty();
        assertThat(properties.keyPrevious()).isEmpty();
        assertThat(properties.keyDir()).isEqualTo("/var/lib/budgetowl/keys");
        assertThat(new ProviderUrlPolicy(properties.simplefinHosts()).hosts())
                .containsExactlyInAnyOrderElementsOf(ProviderUrlPolicy.DEFAULT_SIMPLEFIN_HOSTS);
        assertThat(
                        binder(Map.of())
                                .bind("budgetowl.connections.scheduler-enabled", Boolean.class)
                                .get())
                .isTrue();
    }

    @Test
    void the_connections_variables_are_read_and_empty_ones_mean_the_defaults() throws IOException {
        BankConnectionsProperties empty =
                connections(Map.of("BUDGETOWL_KEY_DIR", "", "BUDGETOWL_SIMPLEFIN_HOSTS", ""));
        BankConnectionsProperties set =
                connections(
                        Map.of(
                                "BUDGETOWL_KEY_DIR", "/srv/owl/keys",
                                "BUDGETOWL_SIMPLEFIN_HOSTS", "a.test,b.test"));

        assertThat(empty.keyDir()).isEqualTo(BankConnectionsProperties.DEFAULT_KEY_DIR);
        assertThat(new ProviderUrlPolicy(empty.simplefinHosts()).hosts())
                .containsExactlyInAnyOrderElementsOf(ProviderUrlPolicy.DEFAULT_SIMPLEFIN_HOSTS);
        assertThat(set.keyDir()).isEqualTo("/srv/owl/keys");
        assertThat(new ProviderUrlPolicy(set.simplefinHosts()).hosts())
                .containsExactlyInAnyOrder("a.test", "b.test");
    }

    private static BankConnectionsProperties connections(Map<String, Object> environment)
            throws IOException {
        return binder(environment)
                .bind("budgetowl.connections", Bindable.of(BankConnectionsProperties.class))
                .orElseGet(() -> new BankConnectionsProperties("", "", "", List.of()));
    }

    /** application.yml alone, with {@code environment} as the only variables: no system ones. */
    private static Binder binder(Map<String, Object> environment) throws IOException {
        MutablePropertySources sources = new MutablePropertySources();
        sources.addFirst(new MapPropertySource("environment", new HashMap<>(environment)));
        new YamlPropertySourceLoader()
                .load("application.yml", new ClassPathResource("application.yml"))
                .forEach(sources::addLast);
        return new Binder(
                ConfigurationPropertySources.from(sources),
                new PropertySourcesPlaceholdersResolver(sources));
    }

    /** The {@code x} of every {@code budgetowl.x} prefix a {@code @ConfigurationProperties} has. */
    private static Set<String> declaredBlocks() {
        ClassPathScanningCandidateComponentProvider scanner =
                new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(ConfigurationProperties.class));
        Set<String> blocks = new TreeSet<>();
        for (BeanDefinition found : scanner.findCandidateComponents("com.budgetowl")) {
            ConfigurationProperties annotation = annotation(found);
            String prefix =
                    annotation.prefix().isEmpty() ? annotation.value() : annotation.prefix();
            assertThat(prefix).as(found.getBeanClassName()).startsWith("budgetowl.");
            blocks.add(prefix.substring("budgetowl.".length()).split("\\.")[0]);
        }
        return blocks;
    }

    private static ConfigurationProperties annotation(BeanDefinition found) {
        try {
            return Class.forName(found.getBeanClassName())
                    .getAnnotation(ConfigurationProperties.class);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Set<String> union(Set<String> one, Set<String> two) {
        Set<String> both = new TreeSet<>(one);
        both.addAll(two);
        return both;
    }

    private static Map<String, Object> yaml() throws IOException {
        try (InputStream in = new ClassPathResource("application.yml").getInputStream()) {
            return new Yaml().load(in);
        }
    }

    private static Map<String, Object> child(Map<String, Object> tree, String key) {
        assertThat(tree).containsKey(key);
        return asTree((Map<?, ?>) tree.get(key));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asTree(Map<?, ?> map) {
        return (Map<String, Object>) map;
    }
}
