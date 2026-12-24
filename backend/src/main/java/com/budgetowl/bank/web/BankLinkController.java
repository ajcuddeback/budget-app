package com.budgetowl.bank.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.bank.service.BankLinkService;
import com.budgetowl.bank.web.BankRequests.ChangeLinkRequest;
import com.budgetowl.bank.web.BankResponses.ConnectionResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** One account link: change its sync-from date, unlink it, put away its unreadable rows. */
@RestController
@RequestMapping("/api/bank-account-links")
public class BankLinkController {

    private final BankLinkService links;

    public BankLinkController(BankLinkService links) {
        this.links = links;
    }

    @PatchMapping("/{id}")
    ConnectionResponse change(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody ChangeLinkRequest body) {
        return ConnectionResponse.of(links.changeSyncFrom(caller.userId(), id, body.syncFrom()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unlink(TransportAuthentication caller, @PathVariable UUID id) {
        links.unlink(caller.userId(), id);
    }

    @DeleteMapping("/{id}/unreadable-rows")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void dismissUnreadable(TransportAuthentication caller, @PathVariable UUID id) {
        links.dismissUnreadable(caller.userId(), id);
    }
}
