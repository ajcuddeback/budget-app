package com.budgetowl.instance.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.instance.domain.Metal;
import com.budgetowl.instance.domain.MetalPrice;
import com.budgetowl.instance.service.MetalPriceService;
import com.budgetowl.instance.service.MetalPriceService.PricesView;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The stored spot prices and whether live prices are on (ADR-0049). Any member may read it: it
 * holds no household data, and the add-asset form uses it to say what a live price would be.
 * Switching live prices on is {@code PATCH /api/admin/settings}, the administrator's alone.
 */
@RestController
public class MetalPriceController {

    private final MetalPriceService prices;

    public MetalPriceController(MetalPriceService prices) {
        this.prices = prices;
    }

    @GetMapping("/api/metal-prices")
    MetalPricesResponse prices(TransportAuthentication caller) {
        return MetalPricesResponse.of(prices.view(caller.userId()));
    }

    /** One metal's latest stored price per troy ounce. */
    public record MetalPriceResponse(
            Metal metal, String symbol, BigDecimal price, String currency, Instant takenAt) {}

    /**
     * @param source the host the server asks, so a screen can say where prices come from
     * @param prices one per metal that has ever been fetched, in the enum's order
     */
    public record MetalPricesResponse(
            boolean enabled, String source, List<MetalPriceResponse> prices) {

        static MetalPricesResponse of(PricesView view) {
            List<MetalPriceResponse> rows = new ArrayList<>();
            for (Metal metal : Metal.values()) {
                MetalPrice price = view.latest().get(metal);
                if (price != null) {
                    rows.add(
                            new MetalPriceResponse(
                                    metal,
                                    metal.symbol(),
                                    price.price(),
                                    price.currency(),
                                    price.takenAt()));
                }
            }
            return new MetalPricesResponse(view.enabled(), view.source(), List.copyOf(rows));
        }
    }
}
