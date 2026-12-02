package com.budgetowl.networth.service;

import com.budgetowl.asset.service.AssetViews.Part;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * What the history endpoint reports (docs/features/net-worth-history.md): net worth by day, and
 * where it starts. Amounts are in the household's base currency.
 *
 * @param startsOn the first day every part could be rebuilt, or null when none can
 * @param startsWith the item that sets it, or null
 * @param points oldest first, the last being today, computed live
 * @param parts the breakdown of the last point by type
 */
public record NetWorthHistoryView(
        String currency,
        LocalDate startsOn,
        StartsWith startsWith,
        List<Point> points,
        List<PartTotal> parts) {

    public NetWorthHistoryView {
        points = List.copyOf(points);
        parts = List.copyOf(parts);
    }

    /** One day. */
    public record Point(
            LocalDate day,
            BigDecimal netWorth,
            BigDecimal assets,
            BigDecimal accounts,
            BigDecimal debts) {}

    /** The item whose first known day sets the start. The name is the household's own text. */
    public record StartsWith(Part part, String name) {}

    /** One slice of the breakdown: an asset kind, an account type or a debt type. */
    public record PartTotal(Part part, String type, BigDecimal amount) {}

    /** Names and amounts are the household's and are never logged. */
    @Override
    public String toString() {
        return "NetWorthHistoryView[points=" + points.size() + "]";
    }
}
