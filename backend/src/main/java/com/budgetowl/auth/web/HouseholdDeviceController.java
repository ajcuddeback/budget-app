package com.budgetowl.auth.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.auth.web.AuthResponses.MemberDevicesResponse;
import com.budgetowl.common.web.PageResponse;
import com.budgetowl.household.service.HouseholdService;
import com.budgetowl.household.service.MemberDevices;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The owner's view of where every member of the household is signed in, and the button that ends
 * one of them. {@code OWNER} only, enforced in the service; everybody else has their own list at
 * {@code /api/auth/devices}.
 *
 * <p>The same handles as the caller's own list: a token's row id, a SHA-256 of a session's id.
 * Nothing here can return a credential.
 */
@RestController
@RequestMapping("/api/households/current/devices")
// Deliberately NOT @Validated — see DeviceController.
public class HouseholdDeviceController {

    private final HouseholdService households;

    public HouseholdDeviceController(HouseholdService households) {
        this.households = households;
    }

    @GetMapping
    PageResponse<MemberDevicesResponse> list(
            TransportAuthentication caller,
            HttpServletRequest request,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        List<MemberDevicesResponse> all =
                households
                        .devicesOfEveryMember(
                                caller.userId(),
                                DeviceController.currentSessionId(caller, request),
                                caller.tokenId().orElse(null))
                        .stream()
                        .map(HouseholdDeviceController::response)
                        .toList();
        return PageResponse.of(all, page, size);
    }

    /**
     * @param id a handle from the list, exactly as {@code DELETE /api/auth/devices/{id}} takes. The
     *     {@code @Pattern} is enforced without {@code @Validated}: Spring MVC validates constrained
     *     handler parameters itself, so a malformed handle is a {@code 400} before the service is
     *     reached.
     */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revoke(
            TransportAuthentication caller,
            @PathVariable @Pattern(regexp = "^[st]-[0-9a-fA-F-]{36,64}$") String id) {
        households.revokeMemberDevice(caller.userId(), id);
    }

    private static MemberDevicesResponse response(MemberDevices member) {
        return new MemberDevicesResponse(
                member.memberId(),
                member.displayName(),
                member.role(),
                member.devices().stream().map(DeviceController::response).toList());
    }
}
