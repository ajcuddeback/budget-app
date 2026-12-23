package com.budgetowl.asset.web;

import com.budgetowl.asset.service.AssetViews.Page;
import com.budgetowl.asset.service.InvestmentService;
import com.budgetowl.asset.service.InvestmentService.EntryView;
import com.budgetowl.asset.service.InvestmentService.NewPosition;
import com.budgetowl.asset.service.InvestmentService.PositionView;
import com.budgetowl.asset.service.InvestmentService.Recorded;
import com.budgetowl.asset.service.MetalHistoryRange;
import com.budgetowl.asset.web.InvestmentRequests.CreateInvestmentEntryRequest;
import com.budgetowl.asset.web.InvestmentRequests.CreatePositionRequest;
import com.budgetowl.asset.web.InvestmentRequests.CreatePriceRequest;
import com.budgetowl.asset.web.InvestmentRequests.UpdatePositionRequest;
import com.budgetowl.asset.web.InvestmentResponses.HoldingsResponse;
import com.budgetowl.asset.web.InvestmentResponses.InvestmentEntryResponse;
import com.budgetowl.asset.web.InvestmentResponses.PositionResponse;
import com.budgetowl.asset.web.InvestmentResponses.RecordedInvestmentEntryResponse;
import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.common.web.PageResponse;
import com.budgetowl.idempotency.web.Idempotent;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * An investment's holdings: positions, their Bought and Sold entries and their typed prices (#99,
 * docs/features/assets.md "Investments").
 *
 * <p>No household in any path or query (ADR-0026); it comes from the caller's verified membership
 * in the service. An id in a path is a lookup key: another household's is a {@code 404}. Roles are
 * enforced in the service, before anything is looked up.
 */
@RestController
@RequestMapping("/api/assets/{id}/positions")
public class InvestmentController {

    private final InvestmentService investments;

    InvestmentController(InvestmentService investments) {
        this.investments = investments;
    }

    /**
     * Any member. {@code range} is {@code 1w}, {@code 1m} (default), {@code 3m}, {@code 1y}, {@code
     * all}.
     */
    @GetMapping
    HoldingsResponse holdings(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @RequestParam(defaultValue = MetalHistoryRange.DEFAULT) String range) {
        return HoldingsResponse.of(investments.holdings(caller.userId(), id, range));
    }

    @PostMapping
    @Idempotent
    ResponseEntity<PositionResponse> add(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody CreatePositionRequest body) {
        PositionView added =
                investments.addPosition(
                        caller.userId(),
                        id,
                        new NewPosition(
                                body.symbol(),
                                body.name(),
                                body.type(),
                                body.quantity(),
                                body.date(),
                                body.price()));
        return ResponseEntity.created(URI.create("/api/assets/" + id + "/positions/" + added.id()))
                .body(PositionResponse.of(added));
    }

    @PatchMapping("/{positionId}")
    PositionResponse change(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @PathVariable UUID positionId,
            @Valid @RequestBody UpdatePositionRequest body) {
        return PositionResponse.of(
                investments.changePosition(
                        caller.userId(),
                        id,
                        positionId,
                        body.nameChange(),
                        body.type(),
                        body.version()));
    }

    @DeleteMapping("/{positionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(
            TransportAuthentication caller, @PathVariable UUID id, @PathVariable UUID positionId) {
        investments.deletePosition(caller.userId(), id, positionId);
    }

    /** Newest first. Any member. */
    @GetMapping("/{positionId}/entries")
    PageResponse<InvestmentEntryResponse> entries(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @PathVariable UUID positionId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        Page<EntryView> found = investments.entries(caller.userId(), id, positionId, page, size);
        return new PageResponse<>(
                found.content().stream().map(InvestmentEntryResponse::of).toList(),
                found.page(),
                found.size(),
                found.totalElements(),
                found.totalPages());
    }

    @PostMapping("/{positionId}/entries")
    @Idempotent
    ResponseEntity<RecordedInvestmentEntryResponse> addEntry(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @PathVariable UUID positionId,
            @Valid @RequestBody CreateInvestmentEntryRequest body) {
        Recorded recorded =
                investments.addEntry(
                        caller.userId(), id, positionId, body.kind(), body.date(), body.quantity());
        return ResponseEntity.created(
                        URI.create(
                                "/api/assets/"
                                        + id
                                        + "/positions/"
                                        + positionId
                                        + "/entries/"
                                        + recorded.entry().id()))
                .body(RecordedInvestmentEntryResponse.of(recorded));
    }

    @DeleteMapping("/{positionId}/entries/{entryId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteEntry(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @PathVariable UUID positionId,
            @PathVariable UUID entryId) {
        investments.deleteEntry(caller.userId(), id, positionId, entryId);
    }

    @PostMapping("/{positionId}/prices")
    @ResponseStatus(HttpStatus.CREATED)
    PositionResponse addPrice(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @PathVariable UUID positionId,
            @Valid @RequestBody CreatePriceRequest body) {
        return PositionResponse.of(
                investments.addPrice(caller.userId(), id, positionId, body.date(), body.price()));
    }
}
