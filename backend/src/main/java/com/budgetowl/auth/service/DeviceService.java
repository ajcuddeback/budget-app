package com.budgetowl.auth.service;

import com.budgetowl.auth.domain.AuthToken;
import com.budgetowl.auth.domain.AuthTokenSummary;
import com.budgetowl.auth.domain.CredentialTransport;
import com.budgetowl.auth.persistence.AuthTokenRepository;
import com.budgetowl.calendar.persistence.CalendarFeedRepository;
import com.budgetowl.common.AuditLog;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.OpaqueToken;
import com.budgetowl.household.persistence.HouseholdRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * "Where am I signed in?", and the answer to a lost phone.
 *
 * <p>Both transports in one list (ADR-0018), each entry individually revocable, and revocation
 * immediate: sessions and tokens are both server-side, which is the reason bearer tokens are opaque
 * rather than self-contained.
 *
 * <p>Sessions are found through Spring Session's principal-name index, which holds the user's id
 * because {@code AuthenticatedUser.getName()} returns it — an index of email addresses would be a
 * member directory sitting in a table.
 */
@Service
public class DeviceService {

    /** The user's own words for the device, set at login; see {@code AuthController}. */
    public static final String LABEL_ATTRIBUTE = "budgetowl.deviceLabel";

    private static final String SESSION_PREFIX = "s-";
    private static final String TOKEN_PREFIX = "t-";
    private static final String UNLABELLED = "Web browser";

    private static final Logger log = LoggerFactory.getLogger(DeviceService.class);

    private final AuthTokenRepository tokens;
    private final FindByIndexNameSessionRepository<? extends Session> sessions;
    private final CalendarFeedRepository calendarFeeds;
    private final HouseholdRepository households;
    private final Clock clock;

    public DeviceService(
            AuthTokenRepository tokens,
            FindByIndexNameSessionRepository<? extends Session> sessions,
            CalendarFeedRepository calendarFeeds,
            HouseholdRepository households,
            Clock clock) {
        this.tokens = tokens;
        this.sessions = sessions;
        this.calendarFeeds = calendarFeeds;
        this.households = households;
        this.clock = clock;
    }

    /**
     * @param currentSessionId the caller's own session id, so the list can mark it — hashed here
     *     and never returned
     */
    @Transactional(readOnly = true)
    public List<Device> devicesOf(UUID userId, String currentSessionId, UUID currentTokenId) {
        Instant now = clock.instant();
        List<Device> devices = new ArrayList<>();

        String currentSessionHandle = currentSessionId == null ? null : handleFor(currentSessionId);
        for (Session session : sessionsOf(userId)) {
            String handle = handleFor(session.getId());
            devices.add(
                    new Device(
                            handle,
                            CredentialTransport.SESSION,
                            labelOf(session),
                            session.getCreationTime(),
                            session.getLastAccessedTime(),
                            session.getLastAccessedTime().plus(session.getMaxInactiveInterval()),
                            handle.equals(currentSessionHandle)));
        }

        for (AuthTokenSummary token : tokens.findSummariesByUserId(userId)) {
            if (token.revokedAt() != null || token.expiresAt().isBefore(now)) {
                continue;
            }
            devices.add(
                    new Device(
                            TOKEN_PREFIX + token.id(),
                            CredentialTransport.BEARER,
                            token.deviceLabel(),
                            token.createdAt(),
                            token.lastUsedAt(),
                            token.expiresAt(),
                            token.id().equals(currentTokenId)));
        }

        devices.sort(Comparator.comparing(Device::createdAt).reversed());
        return List.copyOf(devices);
    }

    /**
     * Revokes one device of the calling user.
     *
     * <p>Scoped to {@code userId} on both branches, so a caller cannot revoke somebody else's
     * session by guessing a handle — and an unknown handle is a {@code 404} whether it never
     * existed or belongs to another user, which is the same rule as everywhere else (ADR-0008). A
     * token that is already revoked or expired is unknown too, as a session that has ended is.
     */
    @Transactional
    public void revoke(UUID userId, String deviceId) {
        if (revokeIfHeldBy(userId, deviceId).isEmpty()) {
            throw new NotFoundException("no such device");
        }
    }

    /**
     * Revokes {@code deviceId} only if {@code userId} holds it.
     *
     * @return the kind of credential revoked, or empty when this user holds no such device
     */
    @Transactional
    public Optional<CredentialTransport> revokeIfHeldBy(UUID userId, String deviceId) {
        if (deviceId.startsWith(TOKEN_PREFIX)) {
            return revokeToken(userId, deviceId.substring(TOKEN_PREFIX.length()));
        }
        if (deviceId.startsWith(SESSION_PREFIX)) {
            return revokeSession(userId, deviceId);
        }
        return Optional.empty();
    }

    /**
     * Everything this user holds, in one go: used when they are removed from the household and when
     * they change their password. Removal has to invalidate access immediately, or a removed member
     * keeps reading the household's finances from a phone nobody can see.
     *
     * <p>Their calendar link goes too (ADR-0075): it is a credential like the others, and a member
     * changing a password they fear leaked expects nothing to keep working on the old one.
     */
    @Transactional
    public void revokeEverythingFor(UUID userId) {
        tokens.revokeAllForUser(userId, clock.instant());
        households
                .findCurrent()
                .ifPresent(household -> calendarFeeds.deleteByMember(household.id(), userId));
        for (Session session : sessionsOf(userId)) {
            sessions.deleteById(session.getId());
        }
        log.info("all credentials revoked userId={}", userId);
    }

    /**
     * Only a live token counts as held. A revoked or expired one is not in anybody's list, so a
     * replayed sign-out of it is a {@code 404} like any other unknown handle — and, because the
     * caller logs on success, writes no audit line claiming a revocation that did not happen.
     *
     * <p>The log line carries the user and the kind, never the handle: a token's handle is its row
     * id, and the audit trail does not need it to say who lost which kind of device.
     */
    private Optional<CredentialTransport> revokeToken(UUID userId, String rawId) {
        Instant now = clock.instant();
        Optional<AuthToken> held =
                parseUuid(rawId)
                        .flatMap(id -> tokens.findByIdAndUserId(id, userId))
                        .filter(token -> token.isLiveAt(now));
        if (held.isEmpty()) {
            return Optional.empty();
        }
        held.get().revokeAt(now);
        AuditLog.LOG.info("device revoked userId={} kind={}", userId, CredentialTransport.BEARER);
        return Optional.of(CredentialTransport.BEARER);
    }

    private Optional<CredentialTransport> revokeSession(UUID userId, String handle) {
        Optional<? extends Session> match =
                sessionsOf(userId).stream()
                        .filter(session -> handle.equals(handleFor(session.getId())))
                        .findFirst();
        if (match.isEmpty()) {
            return Optional.empty();
        }
        sessions.deleteById(match.get().getId());
        AuditLog.LOG.info("device revoked userId={} kind={}", userId, CredentialTransport.SESSION);
        return Optional.of(CredentialTransport.SESSION);
    }

    private List<? extends Session> sessionsOf(UUID userId) {
        Map<String, ? extends Session> found = sessions.findByPrincipalName(userId.toString());
        return List.copyOf(found.values());
    }

    private static String handleFor(String sessionId) {
        return SESSION_PREFIX + OpaqueToken.sha256Hex(sessionId);
    }

    private static String labelOf(Session session) {
        return Optional.ofNullable(session.<String>getAttribute(LABEL_ATTRIBUTE))
                .filter(label -> !label.isBlank())
                .orElse(UNLABELLED);
    }

    private static Optional<UUID> parseUuid(String raw) {
        try {
            return Optional.of(UUID.fromString(raw));
        } catch (IllegalArgumentException notAUuid) {
            return Optional.empty();
        }
    }
}
