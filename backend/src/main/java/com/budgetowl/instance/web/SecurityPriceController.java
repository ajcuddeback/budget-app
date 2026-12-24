package com.budgetowl.instance.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.instance.service.SecurityPriceService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Whether investment prices are on, for any member (ADR-0071), so a form can say whether a price
 * will follow. It says nothing about any household, and never names the key.
 */
@RestController
public class SecurityPriceController {

    private final SecurityPriceService prices;

    public SecurityPriceController(SecurityPriceService prices) {
        this.prices = prices;
    }

    @GetMapping("/api/security-prices")
    SecurityPricesResponse prices(TransportAuthentication caller) {
        SecurityPriceService.FeedView view = prices.view(caller.userId());
        return new SecurityPricesResponse(view.enabled(), view.configured(), view.source());
    }

    /**
     * @param enabled on and with a key: holdings in a USD investment follow the feed
     * @param configured the self-hoster has set a key
     * @param source the host asked
     */
    public record SecurityPricesResponse(boolean enabled, boolean configured, String source) {}
}
