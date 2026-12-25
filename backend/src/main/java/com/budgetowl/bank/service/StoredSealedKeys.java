package com.budgetowl.bank.service;

import java.util.Set;
import java.util.TreeSet;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The key ids of every secret stored sealed under the connections key (ADR-0077): bank credentials
 * and notification addresses. The id beside each ciphertext is what tells whether a key opens it;
 * it is a truncated, purpose-labelled digest, never the key.
 *
 * <p>A new sealed column must be added here, or a missing key could be replaced while rows of it
 * are stored.
 */
public final class StoredSealedKeys {

    public static final String KEY_IDS =
            "SELECT key_id FROM bank_connections"
                    + " UNION SELECT target_key_id FROM notification_settings"
                    + " WHERE target_key_id IS NOT NULL"
                    + " UNION SELECT token_key_id FROM notification_settings"
                    + " WHERE token_key_id IS NOT NULL";

    private StoredSealedKeys() {}

    /** Every distinct key id stored; empty on an instance that has sealed nothing. */
    public static Set<String> read(JdbcTemplate jdbc) {
        return new TreeSet<>(jdbc.queryForList(KEY_IDS, String.class));
    }
}
