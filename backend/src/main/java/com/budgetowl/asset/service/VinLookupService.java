package com.budgetowl.asset.service;

import com.budgetowl.asset.domain.VinLookupUnavailableException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.RateLimitedException;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.instance.persistence.InstanceSettingsRepository;
import com.budgetowl.instance.service.VinDecoder;
import com.budgetowl.instance.service.VinDecoder.Decoded;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Decodes a VIN into a year, make, model and trim through NHTSA's vPIC service (#151, ADR-0073).
 *
 * <p><b>Off by default</b>: the administrator's switch in Admin → This instance. While it is off
 * nothing is ever sent. While it is on, a decode happens only when a member asks for one (taps Look
 * up), and sends the VIN and nothing else. Nothing is stored here: the member sees what came back,
 * may change it, and saves it with the vehicle's details, or not.
 *
 * <p><b>No transaction is held</b> while the decoder is asked, and the switch is read in a short
 * query of its own. A writer only ({@code OWNER} or {@code MEMBER}): a {@code VIEWER} cannot save
 * what a decode would fill in, so it has no reason to cause an outbound request. Each member may
 * ask {@link #PER_WINDOW} times an hour, so a loop cannot turn this server into a scraper of a
 * public service. <b>The VIN is never logged.</b>
 */
@Service
public class VinLookupService {

    /** Decodes a member may ask for per {@link #WINDOW}. Someone typing cannot reach it. */
    public static final int PER_WINDOW = 20;

    public static final Duration WINDOW = Duration.ofHours(1);

    private static final int MAXIMUM_TRACKED = 10_000;

    private static final Logger log = LoggerFactory.getLogger(VinLookupService.class);

    private final MembershipService memberships;
    private final InstanceSettingsRepository settings;
    private final VinDecoder decoder;
    private final Clock clock;
    private final Map<UUID, Window> windows = new ConcurrentHashMap<>();

    public VinLookupService(
            MembershipService memberships,
            InstanceSettingsRepository settings,
            VinDecoder decoder,
            Clock clock) {
        this.memberships = memberships;
        this.settings = settings;
        this.decoder = decoder;
        this.clock = clock;
    }

    /** Whether the lookup is on, and the host a VIN would go to. */
    public record Status(boolean enabled, String source) {}

    /** Any member, so a form can say whether Look up is there and where it would send the VIN. */
    public Status status(UUID actorId) {
        memberships.requireMembership(actorId);
        return new Status(isEnabled(), decoder.host());
    }

    /**
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws InvalidRequestException {@code validation-failed} (field {@code vin}) for anything
     *     that is not a VIN, before anything is sent; {@code vin-lookup-off} while the switch is
     *     off; {@code vin-not-decoded} when the decoder knew nothing
     * @throws RateLimitedException past {@link #PER_WINDOW} an hour
     * @throws VinLookupUnavailableException {@code vin-lookup-unavailable} for any failure to ask
     */
    public Decoded lookup(UUID actorId, String typed) {
        memberships.requireWriteAccess(actorId);
        String vin = VinText.normalize(typed);
        if (!VinText.isVin(vin)) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "a VIN is 17 letters and digits, without I, O or Q",
                    Map.of("field", "vin"));
        }
        if (!isEnabled()) {
            throw new InvalidRequestException(
                    ErrorCode.VIN_LOOKUP_OFF,
                    "VIN lookup is switched off on this instance",
                    Map.of("field", "vin"));
        }
        count(actorId);
        Decoded decoded;
        try {
            decoded = decoder.decode(vin);
        } catch (VinDecoder.Unavailable failed) {
            log.warn("vin lookup failed byUserId={} reason={}", actorId, failed.getMessage());
            throw new VinLookupUnavailableException();
        }
        if (decoded.isEmpty()) {
            throw new InvalidRequestException(
                    ErrorCode.VIN_NOT_DECODED, "nothing is known about this VIN", Map.of());
        }
        log.info("vin looked up byUserId={}", actorId);
        return decoded;
    }

    /** Forgets every window. No HTTP route reaches this; the test suite does. */
    public void clearLimits() {
        windows.clear();
    }

    private boolean isEnabled() {
        return settings.findVinLookupEnabled().orElse(false);
    }

    private void count(UUID actorId) {
        Instant now = clock.instant();
        if (windows.size() >= MAXIMUM_TRACKED) {
            windows.values().removeIf(window -> !window.endsAt().isAfter(now));
        }
        Window window =
                windows.compute(
                        actorId,
                        (ignored, current) ->
                                current == null || !current.endsAt().isAfter(now)
                                        ? new Window(now.plus(WINDOW), 1)
                                        : new Window(current.endsAt(), current.calls() + 1));
        if (window.calls() > PER_WINDOW) {
            throw new RateLimitedException(Duration.between(now, window.endsAt()));
        }
    }

    private record Window(Instant endsAt, int calls) {}
}
