package com.budgetowl.asset.service;

import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.VinLookupUnavailableException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.RateLimitedException;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.instance.persistence.InstanceSettingsRepository;
import com.budgetowl.instance.service.VinDecoder;
import com.budgetowl.instance.service.VinDecoder.Decoded;
import java.util.Map;
import java.util.UUID;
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
 * ask {@link VinLookupRateLimiter#PERMITTED_PER_WINDOW} times an hour. <b>The VIN is never
 * logged.</b>
 */
@Service
public class VinLookupService {

    private static final Logger log = LoggerFactory.getLogger(VinLookupService.class);

    private final MembershipService memberships;
    private final InstanceSettingsRepository settings;
    private final VinDecoder decoder;
    private final VinLookupRateLimiter limiter;

    public VinLookupService(
            MembershipService memberships,
            InstanceSettingsRepository settings,
            VinDecoder decoder,
            VinLookupRateLimiter limiter) {
        this.memberships = memberships;
        this.settings = settings;
        this.decoder = decoder;
        this.limiter = limiter;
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
     * @throws RateLimitedException past {@link VinLookupRateLimiter#PERMITTED_PER_WINDOW} an hour
     * @throws VinLookupUnavailableException {@code vin-lookup-unavailable} for any failure to ask
     */
    public Decoded lookup(UUID actorId, String typed) {
        memberships.requireWriteAccess(actorId);
        String vin = Asset.normalizeVin(typed);
        if (!Asset.isVin(vin)) {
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
        limiter.requireAllowed(actorId);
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

    private boolean isEnabled() {
        return settings.findVinLookupEnabled().orElse(false);
    }
}
