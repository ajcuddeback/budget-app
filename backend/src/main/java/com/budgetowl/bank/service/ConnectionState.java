package com.budgetowl.bank.service;

import com.budgetowl.bank.domain.BankConnection;
import com.budgetowl.bank.domain.ConnectionStatus;
import com.budgetowl.bank.domain.SuspendReason;
import com.budgetowl.common.BankCheck;
import java.time.Instant;
import java.util.Optional;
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

    public ConnectionState(ConnectionGuard guard, SecretSealer sealer) {
        this.guard = guard;
        this.sealer = sealer;
    }

    /** The connection's state now, and why it is suspended when it is. */
    public record Live(ConnectionStatus status, SuspendReason suspendReason) {}

    public Live of(BankConnection connection) {
        Optional<SuspendReason> suspended = guard.reasonToSuspend(connection);
        return suspended.isPresent()
                ? new Live(ConnectionStatus.SUSPENDED, suspended.get())
                : new Live(readable(connection), null);
    }

    /** When it last reached the bank, and whether it is failing to now, from its live state. */
    public BankCheck check(BankConnection connection, Instant now) {
        return BankCheck.of(
                of(connection).status().name(),
                connection.lastSyncAt(),
                connection.lastSuccessAt(),
                now);
    }

    private ConnectionStatus readable(BankConnection connection) {
        try {
            sealer.unseal(connection.sealed(), connection.secretContext());
        } catch (UnsealException unreadable) {
            return unreadable.reason() == UnsealException.Reason.KEY_UNAVAILABLE
                    ? ConnectionStatus.KEY_UNAVAILABLE
                    : ConnectionStatus.NEEDS_RECONNECT;
        }
        return connection.status() == ConnectionStatus.KEY_UNAVAILABLE
                ? ConnectionStatus.OK
                : connection.status();
    }
}
