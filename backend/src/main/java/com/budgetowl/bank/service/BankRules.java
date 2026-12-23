package com.budgetowl.bank.service;

import com.budgetowl.bank.domain.BankConnection;
import com.budgetowl.bank.persistence.BankConnectionRepository;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.NotFoundException;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** What several bank services check or record the same way. */
@Component
class BankRules {

    private final SecretSealer sealer;
    private final BankConnectionRepository connections;
    private final ConnectionGuard guard;

    BankRules(SecretSealer sealer, BankConnectionRepository connections, ConnectionGuard guard) {
        this.sealer = sealer;
        this.connections = connections;
        this.guard = guard;
    }

    /** Rule 1: without a key only listing and disconnect work. */
    void requireConfigured() {
        if (!sealer.isConfigured()) {
            throw notConfigured();
        }
    }

    static ConflictException notConfigured() {
        return new ConflictException(
                ErrorCode.CONNECTIONS_NOT_CONFIGURED, "no usable connections key");
    }

    static ConflictException suspended() {
        return new ConflictException(ErrorCode.CONNECTION_SUSPENDED, "the connection is suspended");
    }

    void requireStanding(BankConnection connection) {
        if (guard.reasonToSuspend(connection).isPresent()) {
            throw suspended();
        }
    }

    BankConnection require(UUID connectionId, UUID householdId) {
        return connections
                .findByIdAndHouseholdId(connectionId, householdId)
                .orElseThrow(BankRules::noConnection);
    }

    BankConnection lock(UUID connectionId, UUID householdId) {
        return connections
                .findByIdAndHouseholdIdForUpdate(connectionId, householdId)
                .orElseThrow(BankRules::noConnection);
    }

    static NotFoundException noConnection() {
        return new NotFoundException("no such connection");
    }
}
