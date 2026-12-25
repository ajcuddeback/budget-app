package com.budgetowl.bank.service;

import com.budgetowl.bank.domain.BankConnection;
import com.budgetowl.bank.persistence.BankConnectionRepository;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.instance.persistence.InstanceSettingsRepository;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** What several bank services check or record the same way. */
@Component
class BankRules {

    private final SecretSealer sealer;
    private final BankConnectionRepository connections;
    private final ConnectionGuard guard;
    private final InstanceSettingsRepository settings;

    BankRules(
            SecretSealer sealer,
            BankConnectionRepository connections,
            ConnectionGuard guard,
            InstanceSettingsRepository settings) {
        this.sealer = sealer;
        this.connections = connections;
        this.guard = guard;
        this.settings = settings;
    }

    /** Rule 1: without a key only listing and disconnect work. */
    void requireConfigured() {
        if (!sealer.isConfigured()) {
            throw notConfigured();
        }
    }

    /**
     * Rule 1: before anything that talks to the bank, a key and the administrator's switch
     * (ADR-0077). With the switch off, what is stored stays usable; only the bank is not asked.
     */
    void requireSwitchedOn() {
        requireConfigured();
        if (!switchedOn()) {
            throw switchedOff();
        }
    }

    /** The administrator's switch, read on its own (ADR-0077). */
    boolean switchedOn() {
        return settings.findBankConnectionsEnabled().orElse(false);
    }

    static ConflictException switchedOff() {
        return new ConflictException(
                ErrorCode.BANK_CONNECTIONS_OFF, "bank connections are switched off");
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
