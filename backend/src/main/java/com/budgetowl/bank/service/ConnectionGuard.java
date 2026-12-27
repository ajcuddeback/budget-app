package com.budgetowl.bank.service;

import com.budgetowl.bank.domain.BankConnection;
import com.budgetowl.bank.domain.ConnectionEvent;
import com.budgetowl.bank.domain.SuspendReason;
import com.budgetowl.bank.domain.SyncCounts;
import com.budgetowl.bank.persistence.BankConnectionRepository;
import com.budgetowl.bank.persistence.BankRecords;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.domain.HouseholdRole;
import com.budgetowl.household.persistence.HouseholdMemberRepository;
import com.budgetowl.household.service.MembershipChanged;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Whether a connection's credential may still be used (rules 4a and 4b, controls C3 and C4): its
 * owner is still an active {@code OWNER}, and the database has not been restored since an owner
 * last confirmed it.
 */
@Service
public class ConnectionGuard {

    private final BankConnectionRepository connections;
    private final BankRecords records;
    private final HouseholdMemberRepository members;
    private final Clock clock;

    public ConnectionGuard(
            BankConnectionRepository connections,
            BankRecords records,
            HouseholdMemberRepository members,
            Clock clock) {
        this.connections = connections;
        this.records = records;
        this.members = members;
        this.clock = clock;
    }

    /** Why it may not be used, or empty. Writes nothing to the connection. */
    @Transactional
    public Optional<SuspendReason> reasonToSuspend(BankConnection connection) {
        return reasonToSuspend(connection, records.storedRestoreMarker());
    }

    /**
     * As {@link #reasonToSuspend(BankConnection)}, with the instance's restore marker already read
     * ({@link BankRecords#storedRestoreMarker()}), so a list reads it once.
     */
    public Optional<SuspendReason> reasonToSuspend(
            BankConnection connection, Optional<UUID> restoreMarker) {
        if (!ownerStillStands(connection)) {
            return Optional.of(SuspendReason.OWNER_LOST_ROLE);
        }
        if (connection.suspendReason().isPresent()) {
            return connection.suspendReason();
        }
        // Read, never made here, so the Banks page and every figure from the bank can ask inside a
        // read-only transaction (#174). No marker at all is a restore, as a new one would be.
        if (!restoreMarker.map(connection.confirmedMarker()::equals).orElse(false)) {
            return Optional.of(SuspendReason.RESTORED);
        }
        return Optional.empty();
    }

    /**
     * Suspends the connection, which the caller holds locked, if it may not be used.
     *
     * @return true when it may be used
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean enforce(BankConnection connection) {
        if (connection.isSuspended()
                && !(connection.suspendReason().orElse(null) == SuspendReason.RESTORED
                        && !ownerStillStands(connection))) {
            // A restore suspension must not hide that its owner has since lost the role.
            return false;
        }
        Optional<SuspendReason> reason = reasonToSuspend(connection);
        if (reason.isEmpty()) {
            return true;
        }
        connection.suspend(reason.get());
        records.event(
                connection.householdId(),
                connection.id(),
                null,
                ConnectionEvent.SUSPENDED.name(),
                clock.instant(),
                SyncCounts.NONE.written(),
                SyncCounts.NONE.skipped(),
                SyncCounts.NONE.held(),
                SyncCounts.NONE.rejected());
        return false;
    }

    /** Locks one connection and enforces; for the start-up and scheduled sweeps. */
    @Transactional
    public void sweep(UUID householdId, UUID connectionId) {
        connections
                .findByIdAndHouseholdIdForUpdate(connectionId, householdId)
                .ifPresent(this::enforce);
    }

    /** Removal and demotion suspend at once, so giving the role back does not lift it. */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void on(MembershipChanged change) {
        // Ids only: an entity loaded before the lock would be written back stale.
        for (UUID id : connections.findIdsCreatedBy(change.householdId(), change.userId())) {
            connections
                    .findByIdAndHouseholdIdForUpdate(id, change.householdId())
                    .ifPresent(this::enforce);
        }
    }

    private boolean ownerStillStands(BankConnection connection) {
        return members.findByHouseholdIdAndUserId(connection.householdId(), connection.createdBy())
                .filter(member -> member.role() == HouseholdRole.OWNER)
                .map(HouseholdMember::user)
                .map(user -> user.isActive())
                .orElse(false);
    }
}
