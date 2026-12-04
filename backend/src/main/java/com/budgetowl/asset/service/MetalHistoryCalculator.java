package com.budgetowl.asset.service;

import com.budgetowl.asset.domain.MassUnit;
import com.budgetowl.asset.domain.MetalMovements.Timeline;
import com.budgetowl.instance.service.MetalPriceService.SpotReading;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The two pure halves of the metal value history (#80): which readings to draw at each resolution,
 * and what a household's holdings of one metal were worth at a reading. No database, no clock.
 */
final class MetalHistoryCalculator {

    /** A month at the densest the provider may be asked (every 4 hours): six readings a day. */
    static final int DENSEST_MONTH = 30 * 6;

    /** Spot prices are in the provider's currency, USD: two minor digits. */
    private static final int MINOR_DIGITS = 2;

    private static final long FOUR_HOURS_SECONDS = 4 * 60 * 60;

    private MetalHistoryCalculator() {}

    /** One holding as the history sees it: its facts and its quantity over time. */
    record Holding(MassUnit unit, BigDecimal purity, Timeline quantity) {}

    /**
     * The resolution a range is drawn at.
     *
     * <p>With live prices off the stored daily prices are all the history uses, so the detail
     * resolutions fall back to daily. {@code ALL} is weekly, or monthly once more than two years
     * are covered.
     *
     * @param densestReadings the most readings any one metal has in the range
     * @param earliest the day of the oldest reading, for {@code ALL}; null when there is none
     */
    static MetalHistoryResolution resolutionFor(
            MetalHistoryRange range,
            boolean livePrices,
            int densestReadings,
            LocalDate earliest,
            LocalDate today) {
        return switch (range) {
            case ONE_WEEK -> livePrices ? MetalHistoryResolution.READINGS : daily();
            case ONE_MONTH ->
                    !livePrices
                            ? daily()
                            : densestReadings > DENSEST_MONTH
                                    ? MetalHistoryResolution.FOUR_HOURLY
                                    : MetalHistoryResolution.READINGS;
            case THREE_MONTHS, ONE_YEAR -> daily();
            case ALL ->
                    earliest != null && earliest.plusYears(2).isBefore(today)
                            ? MetalHistoryResolution.MONTHLY
                            : MetalHistoryResolution.WEEKLY;
        };
    }

    private static MetalHistoryResolution daily() {
        return MetalHistoryResolution.DAILY;
    }

    /**
     * The readings to draw: the last one in each bucket of the resolution, oldest first. Days,
     * weeks (ISO) and months are those of {@code zone}, the instance's time zone; four-hour buckets
     * are aligned to UTC.
     *
     * @param ascending one metal's readings, oldest first
     */
    static List<SpotReading> thin(
            List<SpotReading> ascending, MetalHistoryResolution resolution, ZoneId zone) {
        if (resolution == MetalHistoryResolution.READINGS) {
            return ascending;
        }
        Map<Object, SpotReading> lastInBucket = new LinkedHashMap<>();
        for (SpotReading reading : ascending) {
            Object bucket = bucket(reading, resolution, zone);
            // Re-inserting moves nothing in a LinkedHashMap, and readings are ascending, so the
            // value left under a key is the bucket's last.
            lastInBucket.put(bucket, reading);
        }
        return new ArrayList<>(lastInBucket.values());
    }

    private static Object bucket(
            SpotReading reading, MetalHistoryResolution resolution, ZoneId zone) {
        LocalDate day = LocalDate.ofInstant(reading.at(), zone);
        return switch (resolution) {
            case FOUR_HOURLY -> Math.floorDiv(reading.at().getEpochSecond(), FOUR_HOURS_SECONDS);
            case DAILY -> day;
            case WEEKLY ->
                    day.get(IsoFields.WEEK_BASED_YEAR) * 100
                            + day.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
            case MONTHLY -> day.getYear() * 100 + day.getMonthValue();
            case READINGS -> reading.at();
        };
    }

    /**
     * What these holdings of one metal were worth at a spot price per troy ounce, on {@code day}:
     * each holding's quantity on that day × purity × spot, in troy ounces, rounded half-even to
     * cents once per holding (as the Assets page rounds), then added.
     */
    static BigDecimal valueOf(List<Holding> holdings, LocalDate day, BigDecimal spot) {
        BigDecimal total = BigDecimal.ZERO;
        for (Holding holding : holdings) {
            BigDecimal quantity = holding.quantity().on(day);
            if (quantity.signum() <= 0) {
                continue;
            }
            total =
                    total.add(
                            quantity.multiply(holding.purity())
                                    .multiply(spot)
                                    .divide(
                                            holding.unit().perTroyOunce(),
                                            MINOR_DIGITS,
                                            RoundingMode.HALF_EVEN));
        }
        return total.setScale(MINOR_DIGITS, RoundingMode.HALF_EVEN);
    }
}
