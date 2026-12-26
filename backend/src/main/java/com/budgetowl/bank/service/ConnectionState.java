package com.budgetowl.bank.service;

import com.budgetowl.bank.domain.BankConnection;
import com.budgetowl.bank.domain.ConnectionStatus;
import com.budgetowl.bank.domain.SealedSecret;
import com.budgetowl.bank.domain.SuspendReason;
import com.budgetowl.bank.persistence.BankRecords;
import com.budgetowl.common.BankCheck;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * What state a connection is in <em>now</em> (rule 33), the one place that decides it. The stored
 * status can be out of date: the owner may have lost the role, the database may have been restored,
 * or the key may be missing, none of which a stored row says until the next sync. The Banks page
 * and every figure from the bank (#174, rule 33b) read it from here, so they never disagree. It
 * unseals the secret and reads the household's members: work it out once per connection per
 * request, never per row.
 */
@Component
public class ConnectionState {

    private final ConnectionGuard guard;
    private final SecretSealer sealer;
    private final BankRecords records;

    public ConnectionState(ConnectionGuard guard, SecretSealer sealer, BankRecords records) {
        this.guard = guard;
        this.sealer = sealer;
        this.records = records;
    }

    /** The connection's state now, and why it is suspended when it is. */
    public record Live(ConnectionStatus status, SuspendReason suspendReason) {}

    public Live of(BankConnection connection) {
        return of(connection, records.storedRestoreMarker());
    }

    /**
     * As {@link #of(BankConnection)}, with the instance's restore marker already read, so a list of
     * connections reads it once (see {@link BankRecords#storedRestoreMarker()}).
     */
    public Live of(BankConnection connection, Optional<UUID> restoreMarker) {
        Optional<SuspendReason> suspended = guard.reasonToSuspend(connection, restoreMarker);
        return suspended.isPresent()
                ? new Live(ConnectionStatus.SUSPENDED, suspended.get())
                : new Live(readable(connection), null);
    }

    /** When it last reached the bank, and whether it is failing to now, from its live state. */
    public BankCheck check(BankConnection connection, Instant now) {
        return check(connection, records.storedRestoreMarker(), now);
    }

    /** As {@link #check(BankConnection, Instant)}, with the restore marker already read. */
    public BankCheck check(BankConnection connection, Optional<UUID> restoreMarker, Instant now) {
        return BankCheck.of(
                of(connection, restoreMarker).status().name(),
                connection.lastSyncAt(),
                connection.lastSuccessAt(),
                now);
    }

    /**
     * Whether the stored credential still opens, never made into a {@code String} (it is only
     * tried, in a zeroed buffer). A key this server does not hold is KEY_UNAVAILABLE; one it holds
     * that will not open the secret means the secret is not the one sealed, NEEDS_RECONNECT.
     */
    private ConnectionStatus readable(BankConnection connection) {
        SealedSecret sealed = connection.sealed();
        if (!sealer.opens(sealed.keyId())) {
            return ConnectionStatus.KEY_UNAVAILABLE;
        }
        if (!sealer.canOpen(sealed, connection.secretContext())) {
            return ConnectionStatus.NEEDS_RECONNECT;
        }
        return connection.status() == ConnectionStatus.KEY_UNAVAILABLE
                ? ConnectionStatus.OK
                : connection.status();
    }
}
