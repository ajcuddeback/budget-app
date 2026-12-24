package com.budgetowl.asset.web;

import com.budgetowl.asset.service.AssetCommands.VehicleChanges;
import com.budgetowl.asset.service.AssetService;
import com.budgetowl.asset.service.VinLookupService;
import com.budgetowl.asset.web.AssetResponses.AssetResponse;
import com.budgetowl.asset.web.VehicleRequests.UpdateVehicleRequest;
import com.budgetowl.asset.web.VehicleRequests.VinLookupRequest;
import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.instance.service.VinDecoder.Decoded;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * A vehicle's details and estimated value, and the optional VIN lookup (#151, docs/features/
 * assets.md "Vehicle value"). As every asset route: no household in any path, roles checked in the
 * service before anything is looked up, another household's id is a {@code 404}.
 */
@RestController
@RequestMapping("/api")
public class VehicleController {

    private final AssetService assets;
    private final VinLookupService vinLookup;

    public VehicleController(AssetService assets, VinLookupService vinLookup) {
        this.assets = assets;
        this.vinLookup = vinLookup;
    }

    /** {@code OWNER} or {@code MEMBER}. Returns the asset, as every asset write does. */
    @PutMapping("/assets/{id}/vehicle")
    AssetResponse updateVehicle(
            TransportAuthentication caller,
            @PathVariable UUID id,
            @Valid @RequestBody UpdateVehicleRequest body) {
        return AssetResponse.of(
                assets.updateVehicle(
                        caller.userId(),
                        id,
                        new VehicleChanges(
                                body.modelYear(),
                                body.make(),
                                body.model(),
                                body.trim(),
                                body.vinChange(),
                                body.purchasePrice(),
                                body.purchaseDate(),
                                body.boughtNew(),
                                body.yearlyRate(),
                                body.startFrom(),
                                body.estimateChange(),
                                body.version())));
    }

    /** Any member: whether Look up is offered, and the host a VIN would be sent to. */
    @GetMapping("/vin-lookup")
    VinLookupStatusResponse status(TransportAuthentication caller) {
        VinLookupService.Status status = vinLookup.status(caller.userId());
        return new VinLookupStatusResponse(status.enabled(), status.source());
    }

    /**
     * {@code OWNER} or {@code MEMBER}, while the administrator has the lookup on. Sends the VIN to
     * the decoder and returns what it said; nothing is saved.
     */
    @PostMapping("/vin-lookup")
    VinLookupResponse lookup(
            TransportAuthentication caller, @Valid @RequestBody VinLookupRequest body) {
        Decoded decoded = vinLookup.lookup(caller.userId(), body.vin());
        return new VinLookupResponse(
                decoded.modelYear(), decoded.make(), decoded.model(), decoded.trim());
    }

    /** {@code source} is the host a VIN goes to, from the environment. */
    public record VinLookupStatusResponse(boolean enabled, String source) {}

    /** What the decoder said; any part may be null. */
    public record VinLookupResponse(Integer modelYear, String make, String model, String trim) {

        @Override
        public String toString() {
            return "VinLookupResponse[redacted]";
        }
    }
}
