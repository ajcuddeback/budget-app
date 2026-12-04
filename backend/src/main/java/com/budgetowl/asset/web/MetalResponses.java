package com.budgetowl.asset.web;

import com.budgetowl.asset.domain.MetalEntryKind;
import com.budgetowl.asset.service.MetalEntryService.EntryView;
import com.budgetowl.asset.service.MetalEntryService.Recorded;
import com.budgetowl.asset.service.MetalHistoryService.MetalHistoryView;
import com.budgetowl.asset.service.MetalHistoryService.Point;
import com.budgetowl.asset.service.MetalHistoryService.Series;
import com.budgetowl.instance.domain.Metal;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Response bodies for a metal holding's entries and its value history (#80). Entities are never
 * response bodies. Amounts and quantities are strings on the wire (ADR-0006); every {@code
 * toString} is redacted.
 */
public final class MetalResponses {

    private MetalResponses() {}

    public record MetalEntryResponse(
            UUID id, MetalEntryKind kind, LocalDate date, BigDecimal quantity, Instant createdAt) {

        static MetalEntryResponse of(EntryView view) {
            return new MetalEntryResponse(
                    view.id(), view.kind(), view.date(), view.quantity(), view.createdAt());
        }

        @Override
        public String toString() {
            return "MetalEntryResponse[id=" + id + "]";
        }
    }

    /**
     * The entry just recorded, with the holding's quantity after it, which is also the asset's
     * {@code quantity}: a client need not read the asset again to show it.
     */
    public record RecordedEntryResponse(
            UUID id,
            MetalEntryKind kind,
            LocalDate date,
            BigDecimal quantity,
            Instant createdAt,
            BigDecimal holdingQuantity) {

        static RecordedEntryResponse of(Recorded recorded) {
            EntryView entry = recorded.entry();
            return new RecordedEntryResponse(
                    entry.id(),
                    entry.kind(),
                    entry.date(),
                    entry.quantity(),
                    entry.createdAt(),
                    recorded.holdingQuantity());
        }

        @Override
        public String toString() {
            return "RecordedEntryResponse[id=" + id + "]";
        }
    }

    public record MetalPointResponse(Instant at, BigDecimal value) {

        static MetalPointResponse of(Point point) {
            return new MetalPointResponse(point.at(), point.value());
        }

        @Override
        public String toString() {
            return "MetalPointResponse[at=" + at + "]";
        }
    }

    public record MetalSeriesResponse(Metal metal, List<MetalPointResponse> points) {

        static MetalSeriesResponse of(Series series) {
            return new MetalSeriesResponse(
                    series.metal(), series.points().stream().map(MetalPointResponse::of).toList());
        }

        @Override
        public String toString() {
            return "MetalSeriesResponse[metal=" + metal + "]";
        }
    }

    /**
     * @param resolution {@code readings}, {@code four-hourly}, {@code daily}, {@code weekly} or
     *     {@code monthly}: how densely the points are sampled
     * @param livePrices false when the administrator has live prices off, in which case the stored
     *     daily prices are all that is used
     * @param currency the currency of every value (the spot price's)
     */
    public record MetalHistoryResponse(
            String resolution,
            boolean livePrices,
            String currency,
            List<MetalSeriesResponse> series) {

        static MetalHistoryResponse of(MetalHistoryView view) {
            return new MetalHistoryResponse(
                    view.resolution().text(),
                    view.livePrices(),
                    view.currency(),
                    view.series().stream().map(MetalSeriesResponse::of).toList());
        }

        @Override
        public String toString() {
            return "MetalHistoryResponse[resolution=" + resolution + "]";
        }
    }
}
