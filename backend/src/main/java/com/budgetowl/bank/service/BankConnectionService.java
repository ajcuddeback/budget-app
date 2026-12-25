package com.budgetowl.bank.service;

import com.budgetowl.bank.domain.BankConnection;
import com.budgetowl.bank.domain.BankLimitException;
import com.budgetowl.bank.domain.ConnectionEvent;
import com.budgetowl.bank.domain.ProviderFailure;
import com.budgetowl.bank.domain.ProviderUnavailableException;
import com.budgetowl.bank.domain.SealedSecret;
import com.budgetowl.bank.domain.Secret;
import com.budgetowl.bank.domain.SecretContext;
import com.budgetowl.bank.domain.SuspendReason;
import com.budgetowl.bank.persistence.BankConnectionRepository;
import com.budgetowl.bank.persistence.BankRecords;
import com.budgetowl.bank.persistence.PendingMatchRepository;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Acknowledging, connecting, reconnecting, resuming, disconnecting and listing
 * (docs/features/bank-connections.md rules 1 to 6 and 9 to 10).
 *
 * <p>The claim of a setup token reaches the network, so it sits between two transactions, never
 * inside one.
 */
@Service
public class BankConnectionService {

    /** Bumped when the text of rule 3 changes, so every owner is asked again. */
    public static final int ACKNOWLEDGEMENT_VERSION = 1;

    private static final Logger log = LoggerFactory.getLogger(BankConnectionService.class);

    private final MembershipService memberships;
    private final BankConnectionRepository connections;
    private final PendingMatchRepository matches;
    private final BankRecords records;
    private final ConnectionGuard guard;
    private final ConnectionViews views;
    private final ProviderCallBudget budget;
    private final BankRules rules;
    private final SecretSealer sealer;
    private final BankDataProvider provider;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public BankConnectionService(
            MembershipService memberships,
            BankConnectionRepository connections,
            PendingMatchRepository matches,
            BankRecords records,
            ConnectionGuard guard,
            ConnectionViews views,
            ProviderCallBudget budget,
            BankRules rules,
            SecretSealer sealer,
            BankDataProvider provider,
            Clock clock,
            PlatformTransactionManager transactions) {
        this.memberships = memberships;
        this.connections = connections;
        this.matches = matches;
        this.records = records;
        this.guard = guard;
        this.views = views;
        this.budget = budget;
        this.rules = rules;
        this.sealer = sealer;
        this.provider = provider;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactions);
    }

    @Transactional(readOnly = true)
    public BankViews.Status status(UUID actorId) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        UUID householdId = membership.household().id();
        return new BankViews.Status(
                sealer.isConfigured(),
                records.acknowledged(actorId, householdId, ACKNOWLEDGEMENT_VERSION),
                ACKNOWLEDGEMENT_VERSION,
                Math.toIntExact(matches.countByHouseholdId(householdId)),
                rules.switchedOn());
    }

    @Transactional
    public BankViews.Status acknowledge(UUID actorId, int textVersion) {
        UUID householdId = memberships.requireOwnership(actorId).household().id();
        rules.requireSwitchedOn();
        if (textVersion != ACKNOWLEDGEMENT_VERSION) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "not the current notice",
                    Map.of("field", "textVersion"));
        }
        records.acknowledge(actorId, householdId, textVersion, clock.instant());
        return new BankViews.Status(
                true,
                true,
                ACKNOWLEDGEMENT_VERSION,
                Math.toIntExact(matches.countByHouseholdId(householdId)),
                true);
    }

    @Transactional
    public List<BankViews.Connection> list(UUID actorId) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        return views.all(householdId, actorId);
    }

    /** Claims the token once and keeps only the sealed access URL (rule 5). Links nothing. */
    public BankViews.Connection connect(UUID actorId, Secret setupToken) {
        UUID householdId = Objects.requireNonNull(transaction.execute(s -> admit(actorId, null)));
        Secret access = claim(setupToken, null);
        UUID connectionId = UUID.randomUUID();
        SealedSecret sealed =
                sealer.seal(access, new SecretContext(provider.id(), connectionId, householdId));
        return Objects.requireNonNull(
                transaction.execute(
                        s -> {
                            memberships.requireOwnership(actorId);
                            BankConnection saved =
                                    connections.saveAndFlush(
                                            BankConnection.open(
                                                    connectionId,
                                                    householdId,
                                                    provider.id(),
                                                    sealed,
                                                    actorId,
                                                    records.restoreMarker()));
                            event(householdId, connectionId, actorId, ConnectionEvent.CONNECTED);
                            log.info(
                                    "bank connection made householdId={} connectionId={}",
                                    householdId,
                                    connectionId);
                            return views.view(saved, actorId);
                        }));
    }

    /** A new token for the same connection; it becomes the caller's (rules 4a and 10). */
    public BankViews.Connection reconnect(UUID actorId, UUID connectionId, Secret setupToken) {
        UUID householdId =
                Objects.requireNonNull(transaction.execute(s -> admit(actorId, connectionId)));
        Secret access = claim(setupToken, connectionId);
        SealedSecret sealed =
                sealer.seal(access, new SecretContext(provider.id(), connectionId, householdId));
        return Objects.requireNonNull(
                transaction.execute(
                        s -> {
                            memberships.requireOwnership(actorId);
                            BankConnection connection = rules.lock(connectionId, householdId);
                            connection.reconnect(sealed, actorId, records.restoreMarker());
                            connection.due();
                            connections.saveAndFlush(connection);
                            event(householdId, connectionId, actorId, ConnectionEvent.RECONNECTED);
                            return views.view(connection, actorId);
                        }));
    }

    /** An owner confirms a connection after a restore (rule 4b). Never lifts a lost role (4a). */
    @Transactional
    public BankViews.Connection resume(UUID actorId, UUID connectionId) {
        UUID householdId = memberships.requireOwnership(actorId).household().id();
        BankConnection connection = rules.lock(connectionId, householdId);
        rules.requireSwitchedOn();
        Optional<SuspendReason> reason = guard.reasonToSuspend(connection);
        if (reason.isEmpty()) {
            return views.view(connection, actorId);
        }
        if (reason.get() != SuspendReason.RESTORED) {
            throw new ConflictException(
                    ErrorCode.CONNECTION_SUSPENDED,
                    "its owner lost the role; reconnect or disconnect it");
        }
        connection.resume(records.restoreMarker());
        connection.due();
        connections.saveAndFlush(connection);
        event(householdId, connectionId, actorId, ConnectionEvent.RESUMED);
        return views.view(connection, actorId);
    }

    /** Deletes the credential, links and questions; keeps every transaction. Needs no key. */
    @Transactional
    public void disconnect(UUID actorId, UUID connectionId) {
        UUID householdId = memberships.requireOwnership(actorId).household().id();
        BankConnection connection = rules.lock(connectionId, householdId);
        connections.delete(connection);
        event(householdId, connectionId, actorId, ConnectionEvent.DISCONNECTED);
        log.info(
                "bank connection removed householdId={} connectionId={}",
                householdId,
                connectionId);
    }

    private void event(UUID householdId, UUID connectionId, UUID actorId, ConnectionEvent event) {
        records.event(
                householdId, connectionId, actorId, event.name(), clock.instant(), 0, 0, 0, 0);
    }

    /** Role, key, acknowledgement and claim quota, taken before the call (controls C1 and C19). */
    private UUID admit(UUID actorId, UUID connectionId) {
        UUID householdId = memberships.requireOwnership(actorId).household().id();
        if (connectionId != null) {
            rules.require(connectionId, householdId);
        }
        rules.requireSwitchedOn();
        if (!records.acknowledged(actorId, householdId, ACKNOWLEDGEMENT_VERSION)) {
            throw new ConflictException(
                    ErrorCode.ACKNOWLEDGEMENT_REQUIRED, "the notice has not been accepted");
        }
        budget.takeClaim(householdId);
        return householdId;
    }

    /**
     * @param connectionId the connection a reconnect is for; null for a first connection
     */
    private Secret claim(Secret setupToken, UUID connectionId) {
        try {
            return provider.claim(setupToken);
        } catch (ProviderException failed) {
            // A kind, a fixed word and a status, and nothing else (control C10).
            ProviderFailures.warn(ProviderFailures.Call.CLAIM, provider.id(), connectionId, failed);
            ProviderFailure said = ProviderFailures.of(failed);
            throw switch (said) {
                case SETUP_TOKEN_REJECTED ->
                        new InvalidRequestException(
                                ErrorCode.SETUP_TOKEN_REJECTED,
                                "the setup token was not accepted",
                                Map.of("field", "setupToken"));
                case RATE_LIMITED ->
                        BankLimitException.provider(
                                clock.instant().plus(Duration.ofHours(1)), clock.instant());
                default -> new ProviderUnavailableException(said);
            };
        }
    }
}
