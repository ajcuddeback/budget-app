package com.budgetowl.networth.web;

import com.budgetowl.asset.service.AssetViews.Part;
import com.budgetowl.networth.service.NetWorthHistoryView;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * The wire shapes of {@code GET /api/net-worth/history}. Amounts are {@code BigDecimal}, which the
 * application's JSON module writes as strings (ADR-0006); days are ISO dates. Never an entity.
 */
public final class NetWorthHistoryResponses {

    private NetWorthHistoryResponses() {}

    /**
     * @param startsOn the first day every part could be rebuilt, or null
     * @param startsWith the item whose first record sets it, or null
     * @param points oldest first; a day before the start is absent, not zero
     * @param parts the breakdown by type, of the last point only
     */
    public record NetWorthHistoryResponse(
            String currency,
            LocalDate startsOn,
            StartsWithResponse startsWith,
            List<PointResponse> points,
            List<PartResponse> parts) {

        public static NetWorthHistoryResponse of(NetWorthHistoryView view) {
            return new NetWorthHistoryResponse(
                    view.currency(),
                    view.startsOn(),
                    view.startsWith() == null
                            ? null
                            : new StartsWithResponse(
                                    view.startsWith().part(), view.startsWith().name()),
                    view.points().stream()
                            .map(
                                    point ->
                                            new PointResponse(
                                                    point.day(),
                                                    point.netWorth(),
                                                    point.assets(),
                                                    point.accounts(),
                                                    point.debts()))
                            .toList(),
                    view.parts().stream()
                            .map(part -> new PartResponse(part.part(), part.type(), part.amount()))
                            .toList());
        }

        @Override
        public String toString() {
            return "NetWorthHistoryResponse[points=" + points.size() + "]";
        }
    }

    /** {@code part} is {@code ASSET}, {@code ACCOUNT} or {@code DEBT}. */
    public record StartsWithResponse(Part part, String name) {

        @Override
        public String toString() {
            return "StartsWithResponse[part=" + part + "]";
        }
    }

    public record PointResponse(
            LocalDate day,
            BigDecimal netWorth,
            BigDecimal assets,
            BigDecimal accounts,
            BigDecimal debts) {

        @Override
        public String toString() {
            return "PointResponse[day=" + day + "]";
        }
    }

    /** {@code type} is an asset kind, an account type or a debt type, by {@code part}. */
    public record PartResponse(Part part, String type, BigDecimal amount) {

        @Override
        public String toString() {
            return "PartResponse[part=" + part + ", type=" + type + "]";
        }
    }
}
