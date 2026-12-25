package com.budgetowl.bank.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * The connections key's warnings, worked out when asked (ADR-0077), for System health and Admin.
 * Each is a code on the wire, never a key, an id or a path.
 */
@Service
public class ConnectionsKeyCheck {

    /**
     * Some stored connection or notification address was sealed with a key this server lacks, or
     * the stored rows could not be read to tell.
     */
    public static final String STORED_UNREADABLE = "STORED_UNREADABLE";

    /** The variable is set and a key file exists too; the file is not used. */
    public static final String FILE_UNUSED = "FILE_UNUSED";

    private static final Logger log = LoggerFactory.getLogger(ConnectionsKeyCheck.class);

    private final SecretSealer sealer;
    private final ConnectionsKeyNotes notes;
    private final JdbcTemplate jdbc;

    public ConnectionsKeyCheck(SecretSealer sealer, ConnectionsKeyNotes notes, JdbcTemplate jdbc) {
        this.sealer = sealer;
        this.notes = notes;
        this.jdbc = jdbc;
    }

    /** In the order the pages list them; empty when all is well. */
    public List<String> warnings() {
        List<String> found = new ArrayList<>();
        if (anyUnreadable()) {
            found.add(STORED_UNREADABLE);
        }
        if (notes.fileUnused()) {
            found.add(FILE_UNUSED);
        }
        return List.copyOf(found);
    }

    private boolean anyUnreadable() {
        Set<String> stored;
        try {
            stored = StoredSealedKeys.read(jdbc);
        } catch (RuntimeException failed) {
            // A page that cannot tell warns (fails closed): silence would read as all is well.
            log.warn("stored key ids not read type={}", failed.getClass().getSimpleName());
            return true;
        }
        return stored.stream().anyMatch(id -> !sealer.opens(id));
    }
}
