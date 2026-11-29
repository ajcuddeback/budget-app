package com.budgetowl.household.service;

import com.budgetowl.auth.service.Device;
import com.budgetowl.household.domain.HouseholdRole;
import java.util.List;
import java.util.UUID;

/**
 * One member of the household and where they are signed in, for the owner's household devices list.
 * Carries the member's name and role and nothing else about them: the devices are {@link Device}
 * handles, never credentials.
 */
public record MemberDevices(
        UUID memberId, String displayName, HouseholdRole role, List<Device> devices) {

    public MemberDevices {
        devices = List.copyOf(devices);
    }
}
