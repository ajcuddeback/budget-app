package com.budgetowl.instance.web;

import com.budgetowl.auth.service.TransportAuthentication;
import com.budgetowl.instance.domain.HousePriceArea;
import com.budgetowl.instance.domain.HousePricePlace;
import com.budgetowl.instance.service.HousePriceIndexService;
import com.budgetowl.instance.service.HousePriceIndexService.IndexView;
import java.time.Instant;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Whether the house price index is on, and the areas a home may follow (ADR-0072). Any member may
 * read it: it is public statistics, and the edit form lists the areas from it. Switching the index
 * on is {@code PATCH /api/admin/settings}, the administrator's alone.
 */
@RestController
public class HousePriceIndexController {

    private final HousePriceIndexService index;

    public HousePriceIndexController(HousePriceIndexService index) {
        this.index = index;
    }

    @GetMapping("/api/house-price-index")
    HousePriceIndexResponse view(TransportAuthentication caller) {
        return HousePriceIndexResponse.of(index.view(caller.userId()));
    }

    /** A state or metro area the stored index covers. */
    public record PlaceResponse(String placeId, String name) {}

    /**
     * @param source the host the file comes from
     * @param loadedAt when the index was last stored; null before the first download
     * @param latest the most recent quarter stored, {@code 2026-Q3}; null before the first download
     * @param states each state and DC, by name
     * @param metros each metro area, by name
     */
    public record HousePriceIndexResponse(
            boolean enabled,
            String source,
            Instant loadedAt,
            String latest,
            List<PlaceResponse> states,
            List<PlaceResponse> metros) {

        static HousePriceIndexResponse of(IndexView view) {
            return new HousePriceIndexResponse(
                    view.enabled(),
                    view.source(),
                    view.loadedAt(),
                    view.latest() == null ? null : view.latest().toString(),
                    places(view.places(), HousePriceArea.STATE),
                    places(view.places(), HousePriceArea.METRO));
        }

        private static List<PlaceResponse> places(List<HousePricePlace> all, HousePriceArea area) {
            return all.stream()
                    .filter(place -> place.area() == area)
                    .map(place -> new PlaceResponse(place.placeId(), place.name()))
                    .toList();
        }
    }
}
