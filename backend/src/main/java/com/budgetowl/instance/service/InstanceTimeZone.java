package com.budgetowl.instance.service;

import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.instance.domain.InstanceSettings;
import com.budgetowl.instance.persistence.InstanceSettingsRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;

/**
 * The instance's time zone, which is the household's (ADR-0026, ADR-0053).
 *
 * <p>The administrator sets it in the console; it is read from the database once at start-up and
 * replaced when a save commits, so asking for it never touches the database and changing it needs
 * no restart. {@link #clock()} is the application's {@code Clock}: real time, in this zone.
 */
@Component
public class InstanceTimeZone implements SmartInitializingSingleton {

    private final InstanceSettingsRepository settings;
    private volatile ZoneId zone = ZoneId.of("UTC");

    private final Clock clock =
            new Clock() {
                @Override
                public ZoneId getZone() {
                    return zone;
                }

                @Override
                public Clock withZone(ZoneId other) {
                    return system(other);
                }

                @Override
                public Instant instant() {
                    return Instant.now();
                }
            };

    public InstanceTimeZone(InstanceSettingsRepository settings) {
        this.settings = settings;
    }

    @Override
    public void afterSingletonsInstantiated() {
        settings.findCurrent().map(InstanceSettings::timeZone).ifPresent(this::use);
    }

    public Clock clock() {
        return clock;
    }

    /** Takes effect for every later read of "today". */
    public void use(String name) {
        this.zone = parse(name, "timeZone");
    }

    /**
     * Only a region from the tz database, exactly as spelled. {@code ZoneId.of} alone would also
     * take {@code +05:00}, {@code UTC+5} and {@code Z}, which are not a place and do not follow
     * daylight saving.
     *
     * @throws InvalidRequestException {@code validation-failed} for anything else
     */
    public static ZoneId parse(String name, String field) {
        if (name == null || !ZoneId.getAvailableZoneIds().contains(name)) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "not a time zone name such as America/New_York",
                    Map.of("field", field));
        }
        return ZoneId.of(name);
    }
}
