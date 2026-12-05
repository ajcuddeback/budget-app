package com.budgetowl.asset.web;

import com.budgetowl.asset.service.AssetValueEntryService;
import com.budgetowl.asset.service.AssetValueEntryService.EntryView;
import com.budgetowl.asset.service.AssetValueEntryService.NewEntry;
import com.budgetowl.asset.service.AssetValueHistoryService;
import com.budgetowl.asset.service.AssetViews.Page;
import com.budgetowl.asset.service.MetalHistoryRange;
import com.budgetowl.asset.web.AssetValueRequests.CreateValueEntryRequest;
import com.budgetowl.asset.web.AssetValueResponses.AssetValueSeriesResponse;
import com.budgetowl.asset.web.AssetValueResponses.KindValueHistoryResponse;
import com.budgetowl.asset.web.AssetValueResponses.ValueEntryResponse;
import com.budgetowl.auth.service.TransportAuthentication;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * A non-metal asset's dated value entries, and the value history of an asset or a kind (#102,
 * docs/features/assets.md).
 *
 * <p>No household in any path or query (ADR-0026); it is resolved from the caller's verified
 * membership in the services. An id in a path is a lookup key: another household's is a {@code
 * 404}. Roles are enforced in the services, before anything is looked up. Not {@code @Validated} -
 * see {@code ArchitectureTest.nothing_is_validated_at_class_level}.
 */
@RestController
@RequestMapping("/api/assets")
public class AssetValueController {

    private final AssetValueEntryService entries;
    private final AssetValueHistoryService history;

    AssetValueController(AssetValueEntryService entries, AssetValueHistoryService history) {
        this.entries = entries;
        this.history = history;
    }

    /**
     * {@code kind} is {@code PROPERTY}, {@code VEHICLE} or {@code OTHER}; {@code range} is {@code
     * 1w}, {@code 1m} (the default), {@code 3m}, {@code 1y} or {@code all}, as for metals.
     */
    @GetMapping("/values/history")
    KindValueHistoryResponse kindHistory(
            TransportAuthentication caller,
            @RequestParam(defaultValue = "") String kind,
            @RequestParam(defaultValue = MetalHistoryRange.DEFAULT) String range) {
        return KindValueHistoryResponse.of(history.ofKind(caller.userId(), kind, range));
    }

    @GetMapping("/{id}/value-history")
    AssetValueSeriesResponse assetHistory(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @RequestParam(defaultValue = MetalHistoryRange.DEFAULT) String range) {
        return AssetValueSeriesResponse.of(history.ofAsset(caller.userId(), id, range));
    }

    /** Newest first. Any member may read. */
    @GetMapping("/{id}/value-entries")
    PageResponse<ValueEntryResponse> list(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        Page<EntryView> found = entries.list(caller.userId(), id, page, size);
        return new PageResponse<>(
                found.content().stream().map(ValueEntryResponse::of).toList(),
                found.page(),
                found.size(),
                found.totalElements(),
                found.totalPages());
    }

    /** {@code OWNER} or {@code MEMBER}. {@code Location} names the ids, never a value. */
    @PostMapping("/{id}/value-entries")
    ResponseEntity<ValueEntryResponse> add(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody CreateValueEntryRequest body) {
        EntryView added = entries.add(caller.userId(), id, new NewEntry(body.value(), body.date()));
        return ResponseEntity.created(
                        URI.create("/api/assets/" + id + "/value-entries/" + added.id()))
                .body(ValueEntryResponse.of(added));
    }

    @DeleteMapping("/{id}/value-entries/{entryId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(TransportAuthentication caller, @PathVariable UUID id, @PathVariable UUID entryId) {
        entries.delete(caller.userId(), id, entryId);
    }
}
