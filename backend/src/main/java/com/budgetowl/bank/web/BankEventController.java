package com.budgetowl.bank.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.bank.service.BankEventService;
import com.budgetowl.bank.web.BankResponses.EventResponse;
import com.budgetowl.common.web.PageResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Connection events in the admin console. The instance administrator only, in the service. */
@RestController
@RequestMapping("/api/admin/bank-connections")
public class BankEventController {

    private final BankEventService events;

    public BankEventController(BankEventService events) {
        this.events = events;
    }

    @GetMapping("/events")
    PageResponse<EventResponse> events(
            TransportAuthentication caller,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        BankEventService.Events found = events.events(caller.userId(), page, size);
        return new PageResponse<>(
                found.content().stream().map(EventResponse::of).toList(),
                found.page(),
                found.size(),
                found.totalElements(),
                found.totalPages());
    }
}
