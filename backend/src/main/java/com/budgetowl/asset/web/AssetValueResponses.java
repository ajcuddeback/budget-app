package com.budgetowl.asset.web;

import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.domain.AssetValueSource;
import com.budgetowl.asset.service.AssetValueEntryService.EntryView;
import com.budgetowl.asset.service.AssetValueHistoryService.AssetSeries;
import com.budgetowl.asset.service.AssetValueHistoryService.KindHistory;
import com.budgetowl.asset.service.AssetValueHistoryService.Point;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Response bodies for an asset's value entries and value history (#102). Entities are never
 * response bodies. Amounts are strings on the wire (ADR-0006); every {@code toString} is redacted.
 */
public final class AssetValueResponses {

    private AssetValueResponses() {}

    /** One entry. {@code currency} is the asset's own. */
    public record ValueEntryResponse(
            UUID id,
            BigDecimal value,
            String currency,
            LocalDate date,
            AssetValueSource source,
            Instant createdAt) {

        static ValueEntryResponse of(EntryView view) {
            return new ValueEntryResponse(
                    view.id(),
                    view.value().amount(),
                    view.value().currency().getCurrencyCode(),
                    view.date(),
                    view.source(),
                    view.createdAt());
        }

        @Override
        public String toString() {
            return "ValueEntryResponse[id=" + id + "]";
        }
    }

    public record ValuePointResponse(LocalDate day, BigDecimal value) {

        static ValuePointResponse of(Point point) {
            return new ValuePointResponse(point.day(), point.value());
        }

        @Override
        public String toString() {
            return "ValuePointResponse[day=" + day + "]";
        }
    }

    /** One asset's line, in its own currency. */
    public record AssetValueSeriesResponse(
            UUID assetId,
            String name,
            AssetKind kind,
            String currency,
            List<ValuePointResponse> points) {

        static AssetValueSeriesResponse of(AssetSeries series) {
            return new AssetValueSeriesResponse(
                    series.assetId(),
                    series.name(),
                    series.kind(),
                    series.currency(),
                    series.points().stream().map(ValuePointResponse::of).toList());
        }

        @Override
        public String toString() {
            return "AssetValueSeriesResponse[assetId=" + assetId + "]";
        }
    }

    /**
     * A kind's lines.
     *
     * @param currency the household's base currency, which {@code total} is in
     * @param total the sum of the kind's assets in that currency
     */
    public record KindValueHistoryResponse(
            AssetKind kind,
            String currency,
            List<ValuePointResponse> total,
            List<AssetValueSeriesResponse> series) {

        static KindValueHistoryResponse of(KindHistory history) {
            return new KindValueHistoryResponse(
                    history.kind(),
                    history.currency(),
                    history.total().stream().map(ValuePointResponse::of).toList(),
                    history.series().stream().map(AssetValueSeriesResponse::of).toList());
        }

        @Override
        public String toString() {
            return "KindValueHistoryResponse[kind=" + kind + "]";
        }
    }
}
