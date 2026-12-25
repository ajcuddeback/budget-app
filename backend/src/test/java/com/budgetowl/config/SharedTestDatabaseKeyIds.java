package com.budgetowl.config;

import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Test classpath only: the shared test database holds rows sealed under other tests' keys, so
 * start-up there does not judge the key by them (ADR-0077). Production has no such bean, so it
 * always reads the stored rows; no setting can turn that off.
 *
 * <p>A test that proves the start-up rule sets {@code budgetowl.test.check-stored-keys=true}, which
 * leaves this bean out and the real rows read.
 */
@Component
@ConditionalOnProperty(
        name = "budgetowl.test.check-stored-keys",
        havingValue = "false",
        matchIfMissing = true)
class SharedTestDatabaseKeyIds implements ConnectionsKeyFile.StoredKeyIds {

    @Override
    public Set<String> keyIds() {
        return Set.of();
    }
}
