package com.budgetowl.bank.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.bank.domain.Secret;
import com.budgetowl.bank.service.BankConnectionService;
import com.budgetowl.bank.service.BankLinkService;
import com.budgetowl.bank.service.BankSyncService;
import com.budgetowl.bank.service.BankViews;
import com.budgetowl.bank.web.BankRequests.AcknowledgeRequest;
import com.budgetowl.bank.web.BankRequests.ConnectRequest;
import com.budgetowl.bank.web.BankRequests.LinkChoice;
import com.budgetowl.bank.web.BankRequests.SaveLinksRequest;
import com.budgetowl.bank.web.BankResponses.ConnectionResponse;
import com.budgetowl.bank.web.BankResponses.NotMovedResponse;
import com.budgetowl.bank.web.BankResponses.ProviderListResponse;
import com.budgetowl.bank.web.BankResponses.SavedResponse;
import com.budgetowl.bank.web.BankResponses.StatusResponse;
import com.budgetowl.common.web.PageResponse;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Bank connections (docs/features/bank-connections.md). Roles and household scoping are the
 * services'; the household is never named by a request. CSRF applies to the session transport as
 * everywhere.
 */
@RestController
@RequestMapping("/api/bank-connections")
public class BankConnectionController {

    private final BankConnectionService connections;
    private final BankLinkService links;
    private final BankSyncService sync;

    public BankConnectionController(
            BankConnectionService connections, BankLinkService links, BankSyncService sync) {
        this.connections = connections;
        this.links = links;
        this.sync = sync;
    }

    @GetMapping("/status")
    StatusResponse status(TransportAuthentication caller) {
        return StatusResponse.of(connections.status(caller.userId()));
    }

    @PostMapping("/acknowledgement")
    StatusResponse acknowledge(
            TransportAuthentication caller, @Valid @RequestBody AcknowledgeRequest body) {
        return StatusResponse.of(connections.acknowledge(caller.userId(), body.textVersion()));
    }

    @GetMapping
    PageResponse<ConnectionResponse> list(
            TransportAuthentication caller,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return PageResponse.of(
                connections.list(caller.userId()).stream().map(ConnectionResponse::of).toList(),
                page,
                size);
    }

    @PostMapping
    ResponseEntity<ConnectionResponse> connect(
            TransportAuthentication caller, @Valid @RequestBody ConnectRequest body) {
        ConnectionResponse made =
                ConnectionResponse.of(
                        connections.connect(caller.userId(), Secret.of(body.setupToken())));
        return ResponseEntity.created(URI.create("/api/bank-connections/" + made.id())).body(made);
    }

    @PutMapping("/{id}/credential")
    ConnectionResponse reconnect(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody ConnectRequest body) {
        return ConnectionResponse.of(
                connections.reconnect(caller.userId(), id, Secret.of(body.setupToken())));
    }

    /** Calls the bank, so it is a {@code POST}: it spends a request from the quota. */
    @PostMapping("/{id}/provider-accounts")
    ProviderListResponse providerAccounts(
            TransportAuthentication caller,
            @PathVariable UUID id,
            // Ask SimpleFIN again even with a list from the last 15 minutes (rule 15c).
            @RequestParam(name = "refresh", defaultValue = "false") boolean refresh) {
        return ProviderListResponse.of(links.providerAccounts(caller.userId(), id, refresh));
    }

    @PutMapping("/{id}/links")
    SavedResponse save(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody SaveLinksRequest body) {
        var saved =
                links.save(
                        caller.userId(),
                        id,
                        body.links().stream().map(BankConnectionController::choice).toList());
        return new SavedResponse(
                ConnectionResponse.of(saved.connection()),
                saved.moved(),
                saved.notMoved().stream().map(BankViews.NotMoved::id).toList(),
                saved.notMoved().stream().map(NotMovedResponse::of).toList());
    }

    @PostMapping("/{id}/sync")
    ConnectionResponse syncNow(TransportAuthentication caller, @PathVariable UUID id) {
        return ConnectionResponse.of(sync.syncNow(caller.userId(), id));
    }

    @PostMapping("/{id}/resume")
    ConnectionResponse resume(TransportAuthentication caller, @PathVariable UUID id) {
        return ConnectionResponse.of(connections.resume(caller.userId(), id));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void disconnect(TransportAuthentication caller, @PathVariable UUID id) {
        connections.disconnect(caller.userId(), id);
    }

    private static BankLinkService.Choice choice(LinkChoice chosen) {
        return new BankLinkService.Choice(
                chosen.accountKey(),
                BankLinkService.Action.valueOf(chosen.action()),
                chosen.accountId(),
                chosen.syncFrom(),
                Boolean.TRUE.equals(chosen.moveSyncedRows()),
                chosen.name(),
                chosen.type(),
                chosen.lastFour(),
                chosen.openingBalance(),
                chosen.assetId(),
                chosen.debtId(),
                chosen.debtType(),
                chosen.apr(),
                chosen.minimumPayment());
    }
}
