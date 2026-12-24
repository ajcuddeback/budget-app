package com.budgetowl.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.budgetowl.common.jobs.BackgroundJobs;
import com.budgetowl.instance.service.MetalPriceCompression;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayNameGeneration;
import org.junit.jupiter.api.DisplayNameGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Compression of old spot readings (#80): every reading is kept for a year, then each day is
 * reduced to its last reading, which is the day's row in {@code metal_prices} and is kept for good.
 * The job must be idempotent. The suite's clock is in UTC, so days here are UTC days.
 */
@DisplayNameGeneration(DisplayNameGenerator.ReplaceUnderscores.class)
class MetalPriceCompressionIT extends ApiTestBase {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);

    @Autowired private MetalPriceCompression compression;
    @Autowired private com.budgetowl.instance.persistence.MetalPriceRepository prices;
    @Autowired private com.budgetowl.instance.persistence.MetalPriceReadingRepository readingRepo;
    @Autowired private org.springframework.transaction.PlatformTransactionManager transactions;

    private void reading(String metal, String at, String price) {
        jdbc.update(
                "INSERT INTO metal_price_readings (metal, taken_at, price, currency, fetched_at)"
                        + " VALUES (?, ?::timestamptz, ?::numeric, 'USD', ?::timestamptz)",
                metal,
                at,
                price,
                at);
    }

    private void dailyRow(String metal, String day, String at, String price) {
        jdbc.update(
                "INSERT INTO metal_prices (metal, price_day, price, currency, taken_at, fetched_at)"
                        + " VALUES (?, ?::date, ?::numeric, 'USD', ?::timestamptz, ?::timestamptz)",
                metal,
                day,
                price,
                at,
                at);
    }

    private long readings() {
        return jdbc.queryForObject("SELECT count(*) FROM metal_price_readings", Long.class);
    }

    private List<Map<String, Object>> dailyRows() {
        return jdbc.queryForList(
                "SELECT metal, price_day, price, taken_at FROM metal_prices"
                        + " ORDER BY metal, price_day");
    }

    @Test
    void a_day_older_than_a_year_becomes_its_last_reading_and_the_rest_are_deleted() {
        reading("GOLD", "2025-11-30T02:00:00Z", "2000.00");
        reading("GOLD", "2025-11-30T10:00:00Z", "2010.00");
        reading("GOLD", "2025-11-30T22:00:00Z", "2020.00");
        // The daily row is the last fetched reading of its day, as the refresh keeps it.
        dailyRow("GOLD", "2025-11-30", "2025-11-30T22:00:00Z", "2020.00");

        int removed = compression.compress(TODAY);

        assertThat(removed).isEqualTo(3);
        assertThat(readings()).isZero();
        assertThat(dailyRows()).hasSize(1);
        assertThat(dailyRows().getFirst().get("price").toString()).isEqualTo("2020.0000");
    }

    @Test
    void a_missing_or_earlier_daily_row_is_made_the_days_last_reading() {
        reading("SILVER", "2025-11-29T01:00:00Z", "28.00");
        reading("SILVER", "2025-11-29T21:00:00Z", "29.50");
        // No row for the 29th, and an earlier-than-last row for the 28th.
        reading("SILVER", "2025-11-28T08:00:00Z", "27.00");
        reading("SILVER", "2025-11-28T20:00:00Z", "27.40");
        dailyRow("SILVER", "2025-11-28", "2025-11-28T08:00:00Z", "27.00");

        compression.compress(TODAY);

        assertThat(dailyRows())
                .extracting(row -> row.get("price_day") + "=" + row.get("price"))
                .containsExactly("2025-11-28=27.4000", "2025-11-29=29.5000");
    }

    @Test
    void a_row_already_later_than_every_reading_is_left_alone() {
        reading("GOLD", "2025-11-30T02:00:00Z", "2000.00");
        dailyRow("GOLD", "2025-11-30", "2025-11-30T23:00:00Z", "2030.00");

        compression.compress(TODAY);

        assertThat(dailyRows().getFirst().get("price").toString()).isEqualTo("2030.0000");
        assertThat(readings()).isZero();
    }

    @Test
    void everything_inside_the_last_year_keeps_its_full_detail() {
        // The cutoff is the start of 2025-12-04: that whole day, and everything after, is kept.
        reading("GOLD", "2025-12-03T23:59:00Z", "1.00");
        reading("GOLD", "2025-12-04T00:00:00Z", "2.00");
        reading("GOLD", "2026-11-30T10:00:00Z", "3.00");
        reading("GOLD", "2026-11-30T14:00:00Z", "4.00");

        int removed = compression.compress(TODAY);

        assertThat(removed).isEqualTo(1);
        assertThat(readings()).isEqualTo(3);
    }

    @Test
    void metals_are_compressed_separately() {
        reading("GOLD", "2025-11-30T02:00:00Z", "2000.00");
        reading("GOLD", "2025-11-30T22:00:00Z", "2020.00");
        reading("PLATINUM", "2025-11-30T05:00:00Z", "950.00");
        reading("PLATINUM", "2025-11-30T13:00:00Z", "960.00");

        compression.compress(TODAY);

        assertThat(dailyRows())
                .extracting(row -> row.get("metal") + "=" + row.get("price"))
                .containsExactly("GOLD=2020.0000", "PLATINUM=960.0000");
    }

    @Test
    void running_it_again_changes_nothing() {
        reading("GOLD", "2025-11-30T02:00:00Z", "2000.00");
        reading("GOLD", "2025-11-30T22:00:00Z", "2020.00");
        reading("SILVER", "2025-11-30T22:00:00Z", "28.00");
        reading("GOLD", "2026-11-30T10:00:00Z", "3000.00");
        compression.compress(TODAY);
        List<Map<String, Object>> rowsAfterOnce = dailyRows();
        long readingsAfterOnce = readings();

        int removedAgain = compression.compress(TODAY);

        assertThat(removedAgain).isZero();
        assertThat(dailyRows()).isEqualTo(rowsAfterOnce);
        assertThat(readings()).isEqualTo(readingsAfterOnce).isEqualTo(1);
    }

    @Test
    void a_run_that_finds_nothing_old_does_nothing() {
        reading("GOLD", "2026-11-30T10:00:00Z", "3000.00");

        assertThat(compression.compress(TODAY)).isZero();
        assertThat(readings()).isEqualTo(1);
        assertThat(dailyRows()).isEmpty();
    }

    @Test
    void many_old_days_are_all_compressed_in_one_run() {
        for (int day = 0; day < 30; day++) {
            LocalDate date = LocalDate.of(2024, 1, 1).plusDays(day);
            reading("GOLD", date + "T03:00:00Z", "1000.00");
            reading("GOLD", date + "T19:00:00Z", String.valueOf(1000 + day) + ".00");
        }

        assertThat(compression.compress(TODAY)).isEqualTo(60);

        assertThat(dailyRows()).hasSize(30);
        assertThat(readings()).isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT price FROM metal_prices WHERE price_day = '2024-01-30'",
                                java.math.BigDecimal.class))
                .isEqualByComparingTo("1029.00");
    }

    @Test
    void the_scheduled_entry_point_reads_today_from_the_clock() {
        reading("GOLD", Instant.now().atOffset(ZoneOffset.UTC).minusYears(2).toString(), "1.00");

        assertThat(compression.compress()).isEqualTo(1);
    }

    @Test
    void after_a_time_zone_change_a_reading_stays_on_the_day_of_the_row_that_holds_it() {
        // Filed under UTC: the 23:30Z reading is the 30th's last, and its row says the 30th.
        reading("GOLD", "2025-11-30T01:00:00Z", "2000.00");
        reading("GOLD", "2025-11-30T23:30:00Z", "2020.00");
        dailyRow("GOLD", "2025-11-30", "2025-11-30T23:30:00Z", "2020.00");
        // The instance is now in Auckland (UTC+13), where 23:30Z is already 1 December.
        java.time.Clock auckland = java.time.Clock.system(java.time.ZoneId.of("Pacific/Auckland"));
        MetalPriceCompression elsewhere =
                new MetalPriceCompression(
                        prices, readingRepo, transactions, auckland, new BackgroundJobs(auckland));

        elsewhere.compress(TODAY);
        int again = elsewhere.compress(TODAY);

        assertThat(again).isZero();
        assertThat(readings()).isZero();
        assertThat(dailyRows())
                .extracting(row -> row.get("price_day") + "=" + row.get("price"))
                .containsExactly("2025-11-30=2020.0000");
    }
}
