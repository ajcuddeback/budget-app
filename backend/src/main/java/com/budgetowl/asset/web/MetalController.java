package com.budgetowl.asset.web;

import com.budgetowl.asset.service.AssetViews.Page;
import com.budgetowl.asset.service.MetalEntryService;
import com.budgetowl.asset.service.MetalEntryService.EntryView;
import com.budgetowl.asset.service.MetalEntryService.NewEntry;
import com.budgetowl.asset.service.MetalEntryService.Recorded;
import com.budgetowl.asset.service.MetalHistoryRange;
import com.budgetowl.asset.service.MetalHistoryService;
import com.budgetowl.asset.web.MetalRequests.CreateMetalEntryRequest;
import com.budgetowl.asset.web.MetalRequests.PriceOpeningEntryRequest;
import com.budgetowl.asset.web.MetalResponses.MetalEntryResponse;
import com.budgetowl.asset.web.MetalResponses.MetalHistoryResponse;
import com.budgetowl.asset.web.MetalResponses.RecordedEntryResponse;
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
 * A metal holding's Bought and Sold entries, and the value history of the household's metals (#80,
 * docs/features/assets.md).
 *
 * <p>No household in any path or query (ADR-0026); it is resolved from the caller's verified
 * membership in the services. An id in a path is a lookup key: another household's is a {@code
 * 404}. Roles are enforced in the services, before anything is looked up. Not {@code @Validated} —
 * see {@code ArchitectureTest.nothing_is_validated_at_class_level}.
 */
@RestController
@RequestMapping("/api/assets")
public class MetalController {

    private final MetalEntryService entries;
    private final MetalHistoryService history;

    MetalController(MetalEntryService entries, MetalHistoryService history) {
        this.entries = entries;
        this.history = history;
    }

    /**
     * {@code range} is {@code 1w}, {@code 1m} (the default), {@code 3m}, {@code 1y} or {@code all}.
     */
    @GetMapping("/metals/history")
    MetalHistoryResponse history(
            TransportAuthentication caller,
            @RequestParam(defaultValue = MetalHistoryRange.DEFAULT) String range) {
        return MetalHistoryResponse.of(history.history(caller.userId(), range));
    }

    /** Newest first. Any member may read. */
    @GetMapping("/{id}/metal-entries")
    PageResponse<MetalEntryResponse> list(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        Page<EntryView> found = entries.list(caller.userId(), id, page, size);
        return new PageResponse<>(
                found.content().stream().map(MetalEntryResponse::of).toList(),
                found.page(),
                found.size(),
                found.totalElements(),
                found.totalPages());
    }

    /** {@code OWNER} or {@code MEMBER}. {@code Location} names the ids, never a quantity. */
    @PostMapping("/{id}/metal-entries")
    @Idempotent
    ResponseEntity<RecordedEntryResponse> add(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody CreateMetalEntryRequest body) {
        Recorded recorded =
                entries.add(
                        caller.userId(),
                        id,
                        new NewEntry(
                                body.kind(),
                                body.date(),
                                body.quantity(),
                                body.amount(),
                                body.fromAccountId()));
        return ResponseEntity.created(
                        URI.create("/api/assets/" + id + "/metal-entries/" + recorded.entry().id()))
                .body(RecordedEntryResponse.of(recorded));
    }

    /**
     * Says what was paid for the opening entry, after the fact. Any other entry is a {@code 400}.
     */
    @PatchMapping("/{id}/metal-entries/{entryId}")
    MetalEntryResponse priceOpening(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @PathVariable UUID entryId,
            @Valid @RequestBody PriceOpeningEntryRequest body) {
        return MetalEntryResponse.of(
                entries.priceOpening(caller.userId(), id, entryId, body.amount()));
    }

    @DeleteMapping("/{id}/metal-entries/{entryId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(TransportAuthentication caller, @PathVariable UUID id, @PathVariable UUID entryId) {
        entries.delete(caller.userId(), id, entryId);
    }
}
