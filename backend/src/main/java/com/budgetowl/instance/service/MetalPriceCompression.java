package com.budgetowl.instance.service;

import com.budgetowl.common.jobs.BackgroundJobs;
import com.budgetowl.common.jobs.JobRecorder;
import com.budgetowl.common.jobs.JobResult;
import com.budgetowl.instance.domain.Metal;
import com.budgetowl.instance.domain.MetalPrice;
import com.budgetowl.instance.domain.MetalPriceReading;
import com.budgetowl.instance.persistence.MetalPriceReadingRepository;
import com.budgetowl.instance.persistence.MetalPriceRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Compresses old spot readings (#80). Every reading is kept in full detail for a year; a day older
 * than that is reduced to its <b>last</b> reading, which is the day's {@link MetalPrice} row and is
 * kept for good. The readings of the day are then deleted.
 *
 * <p>Idempotent: a run finds the oldest day still holding readings before the cutoff and settles
 * it, so a second run finds nothing, and a run that was interrupted resumes where it stopped. Each
 * day is its own short transaction, so no run holds a long lock, and at most {@link
 * #MAXIMUM_DAYS_PER_RUN} days are settled per run so a very old backlog is worked off over several.
 *
 * <p>Makes no outbound call, takes no input from any request, and logs counts only.
 */
@Service
public class MetalPriceCompression {

    /** Readings are kept in full detail this long, then compressed to the day's last. */
    public static final Period DETAIL_KEPT = Period.ofYears(1);

    static final int MAXIMUM_DAYS_PER_RUN = 400;

    private static final Logger log = LoggerFactory.getLogger(MetalPriceCompression.class);

    private final MetalPriceRepository prices;
    private final MetalPriceReadingRepository readings;
    private final TransactionTemplate transactions;
    private final Clock clock;

    /** The run record System health reads (ADR-0070). */
    private final JobRecorder job;

    /** This job's key on the wire. */
    public static final String JOB_KEY = "METAL_PRICE_COMPRESSION";

    /** How often the scheduler runs it: housekeeping, and idempotent. */
    public static final Duration EVERY = Duration.ofHours(6);

    public MetalPriceCompression(
            MetalPriceRepository prices,
            MetalPriceReadingRepository readings,
            PlatformTransactionManager transactionManager,
            Clock clock,
            BackgroundJobs jobs) {
        this.prices = prices;
        this.readings = readings;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
        this.job = jobs.register(JOB_KEY, EVERY);
    }

    /** The scheduled entry point: compresses as of today in the instance's time zone. */
    public int compress() {
        return job.run(() -> compress(LocalDate.now(clock)), removed -> JobResult.SUCCEEDED);
    }

    /**
     * @param today the day "a year ago" is counted from; whole days before it are compressed
     * @return how many readings were removed
     */
    public int compress(LocalDate today) {
        ZoneId zone = clock.getZone();
        // A whole-day boundary, so a day is never compressed while it can still gain a reading.
        Instant cutoff = today.minus(DETAIL_KEPT).atStartOfDay(zone).toInstant();
        int removed = 0;
        for (int day = 0; day < MAXIMUM_DAYS_PER_RUN; day++) {
            Integer settled = transactions.execute(status -> settleOldestDay(cutoff, zone));
            if (settled == null || settled == 0) {
                break;
            }
            removed += settled;
        }
        if (removed > 0) {
            log.info("metal price readings compressed removed={}", removed);
        }
        return removed;
    }

    private record Filing(Metal metal, LocalDate day) {}

    private int settleOldestDay(Instant cutoff, ZoneId zone) {
        Optional<MetalPriceReading> oldest =
                readings.findFirstByKeyTakenAtLessThanOrderByKeyTakenAtAsc(cutoff);
        if (oldest.isEmpty()) {
            return 0;
        }
        LocalDate day = LocalDate.ofInstant(oldest.get().takenAt(), zone);
        Instant from = day.atStartOfDay(zone).toInstant();
        Instant to = day.plusDays(1).atStartOfDay(zone).toInstant();
        List<MetalPriceReading> window = readings.findBetween(from, to);

        // A reading is filed on the day of the daily row that already holds it, if one does: the
        // instance's time zone may have been changed since, and that row's day was read in the
        // zone of its time. Any other reading is filed on its day in the current zone.
        Map<Filing, MetalPriceReading> last = new HashMap<>();
        for (MetalPriceReading reading : window) {
            Filing filing =
                    new Filing(
                            reading.metal(),
                            prices.findByKeyMetalAndTakenAt(reading.metal(), reading.takenAt())
                                    .map(MetalPrice::day)
                                    .orElseGet(() -> LocalDate.ofInstant(reading.takenAt(), zone)));
            last.merge(
                    filing,
                    reading,
                    (kept, next) -> next.takenAt().isAfter(kept.takenAt()) ? next : kept);
        }
        for (Map.Entry<Filing, MetalPriceReading> filed : last.entrySet()) {
            keepAsTheDaysPrice(filed.getValue(), filed.getKey().day());
        }
        return readings.deleteBetween(from, to);
    }

    /** The day's row holds the day's last reading: written if missing, replaced if older. */
    private void keepAsTheDaysPrice(MetalPriceReading reading, LocalDate day) {
        Optional<MetalPrice> row = prices.findByKey(new MetalPrice.Key(reading.metal(), day));
        if (row.isEmpty()) {
            prices.save(
                    MetalPrice.of(
                            reading.metal(),
                            day,
                            reading.price(),
                            reading.takenAt(),
                            reading.fetchedAt()));
        } else if (reading.takenAt().isAfter(row.get().takenAt())) {
            row.get().replaceWith(reading.price(), reading.takenAt(), reading.fetchedAt());
        }
    }
}
