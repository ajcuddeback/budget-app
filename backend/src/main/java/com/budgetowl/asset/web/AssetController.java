package com.budgetowl.asset.web;

import com.budgetowl.asset.domain.AssetStatus;
import com.budgetowl.asset.service.AssetCommands.AssetChanges;
import com.budgetowl.asset.service.AssetCommands.NewAsset;
import com.budgetowl.asset.service.AssetSaleService;
import com.budgetowl.asset.service.AssetSaleService.NewSale;
import com.budgetowl.asset.service.AssetService;
import com.budgetowl.asset.service.AssetViews.AssetView;
import com.budgetowl.asset.service.AssetViews.Page;
import com.budgetowl.asset.service.AssetViews.ValueView;
import com.budgetowl.asset.service.NetWorthService;
import com.budgetowl.asset.web.AssetRequests.CreateAssetRequest;
import com.budgetowl.asset.web.AssetRequests.SellAssetRequest;
import com.budgetowl.asset.web.AssetRequests.UpdateAssetRequest;
import com.budgetowl.asset.web.AssetResponses.AssetResponse;
import com.budgetowl.asset.web.AssetResponses.NetWorthResponse;
import com.budgetowl.asset.web.AssetResponses.SaleResponse;
import com.budgetowl.asset.web.AssetResponses.ValueResponse;
import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.common.web.PageResponse;
import com.budgetowl.idempotency.web.Idempotent;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import java.util.function.Function;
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
 * The household's assets and its net worth (docs/features/assets.md).
 *
 * <p>No household in any path (ADR-0026); it is resolved from the caller's verified membership in
 * the services. An id in a path is a lookup key: another household's is a {@code 404}. Roles are
 * enforced in the service, before the asset is looked up. Not {@code @Validated} — see {@code
 * ArchitectureTest.nothing_is_validated_at_class_level}.
 */
@RestController
@RequestMapping("/api")
public class AssetController {

    private final AssetService assets;
    private final AssetSaleService sales;
    private final NetWorthService netWorth;

    public AssetController(AssetService assets, AssetSaleService sales, NetWorthService netWorth) {
        this.assets = assets;
        this.sales = sales;
        this.netWorth = netWorth;
    }

    /**
     * Kind, then name, then id. {@code debtId} narrows to the asset securing that debt. {@code
     * status} is {@code ALL} (the default, which is what the list always returned), {@code ACTIVE}
     * or {@code SOLD} (#103).
     */
    @GetMapping("/assets")
    PageResponse<AssetResponse> list(
            TransportAuthentication caller,
            @RequestParam(required = false) UUID debtId,
            @RequestParam(defaultValue = "ALL") AssetStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return page(assets.list(caller.userId(), debtId, status, page, size), AssetResponse::of);
    }

    /** {@code OWNER} or {@code MEMBER}. {@code Location} names the id, never the name. */
    @PostMapping("/assets")
    @Idempotent
    ResponseEntity<AssetResponse> create(
            TransportAuthentication caller, @Valid @RequestBody CreateAssetRequest body) {
        AssetView created =
                assets.create(
                        caller.userId(),
                        new NewAsset(
                                body.name(),
                                body.kind(),
                                body.valuation(),
                                body.value(),
                                body.valueAsOf(),
                                body.currency(),
                                body.metal(),
                                body.quantity(),
                                body.unit(),
                                body.purity(),
                                body.debtId(),
                                body.note(),
                                body.paid(),
                                body.paidFromAccountId()));
        return ResponseEntity.created(URI.create("/api/assets/" + created.id()))
                .body(AssetResponse.of(created));
    }

    @GetMapping("/assets/{id}")
    AssetResponse one(TransportAuthentication caller, @PathVariable UUID id) {
        return AssetResponse.of(assets.get(caller.userId(), id));
    }

    @PatchMapping("/assets/{id}")
    AssetResponse update(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody UpdateAssetRequest body) {
        return AssetResponse.of(
                assets.update(
                        caller.userId(),
                        id,
                        new AssetChanges(
                                body.name(),
                                body.valuation(),
                                body.value(),
                                body.valueAsOf(),
                                body.metal(),
                                body.quantity(),
                                body.unit(),
                                body.purity(),
                                body.debtIdChange(),
                                body.noteChange(),
                                body.version(),
                                body.estimateChange(),
                                body.indexArea(),
                                body.indexPlaceId())));
    }

    /**
     * Sells the asset: a metal holding by quantity (part or all), anything else whole. With {@code
     * intoAccountId} the money-in transaction is recorded in the same save (ADR-0045). {@code
     * OWNER} or {@code MEMBER}.
     */
    @PostMapping("/assets/{id}/sale")
    @Idempotent
    SaleResponse sell(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody SellAssetRequest body) {
        return SaleResponse.of(
                sales.sell(
                        caller.userId(),
                        id,
                        new NewSale(
                                body.date(),
                                body.quantity(),
                                body.amount(),
                                body.intoAccountId())));
    }

    /**
     * Undoes the whole sale of a home, vehicle or other asset, deleting only the transaction the
     * sale recorded. A metal sale is undone by deleting its entry.
     */
    @DeleteMapping("/assets/{id}/sale")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void undoSale(TransportAuthentication caller, @PathVariable UUID id) {
        sales.undoSale(caller.userId(), id);
    }

    /** Takes the asset's value history with it. The debt it secured is untouched. */
    @DeleteMapping("/assets/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(TransportAuthentication caller, @PathVariable UUID id) {
        assets.delete(caller.userId(), id);
    }

    /** The values typed for one asset, newest first. */
    @GetMapping("/assets/{id}/values")
    PageResponse<ValueResponse> values(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        Page<ValueView> found = assets.history(caller.userId(), id, page, size);
        return page(found, ValueResponse::of);
    }

    /** Assets plus accounts minus debts, each counted once, in the base currency. */
    @GetMapping("/net-worth")
    NetWorthResponse netWorth(TransportAuthentication caller) {
        return NetWorthResponse.of(netWorth.netWorth(caller.userId()));
    }

    private static <T, R> PageResponse<R> page(Page<T> found, Function<T, R> mapper) {
        return new PageResponse<>(
                found.content().stream().map(mapper).toList(),
                found.page(),
                found.size(),
                found.totalElements(),
                found.totalPages());
    }
}
