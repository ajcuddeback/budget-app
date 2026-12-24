package com.budgetowl.asset.service;

import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetEstimate;
import com.budgetowl.asset.domain.AssetValue;
import com.budgetowl.asset.domain.AssetValueSource;
import com.budgetowl.asset.domain.VehicleDepreciation;
import com.budgetowl.asset.domain.VehicleDepreciation.Point;
import com.budgetowl.asset.persistence.AssetRepository;
import com.budgetowl.asset.persistence.AssetValueRepository;
import com.budgetowl.asset.persistence.EstimatedVehicles;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.Money;
import com.budgetowl.common.jobs.BackgroundJobs;
import com.budgetowl.common.jobs.JobRecorder;
import com.budgetowl.common.jobs.JobResult;
import com.budgetowl.config.VehicleValueProperties;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Keeps an estimated vehicle's value entries on its depreciation curve (#151, ADR-0073).
 *
 * <p>The curve's points are value entries of source {@code ESTIMATE}, so every reader (the asset's
 * value, its history, net worth and its history, equity) treats them as it treats a typed value,
 * and each one marks the net worth history from its own day through the usual listener. <b>The
 * curve is reconciled, not rewritten</b>: the points it should have from its start to today are
 * compared with the ones it has, and only the difference is deleted or written, so saving the same
 * settings twice, or the daily job finding nothing new, touches nothing.
 *
 * <p>A day that holds a typed value gets no point: a typed value always wins its day.
 *
 * <p>Every method here runs inside a caller's transaction, with the asset's row already locked, or
 * (the job) in one short transaction of its own per asset. The job is a System health job ({@link
 * #JOB_KEY}, ADR-0070); it is never switched off, and with nothing estimated it finds nothing to
 * do. <b>Nothing here logs an amount or a date.</b>
 */
@Component
public class VehicleEstimates {

    /** At most this many vehicles a run; a household has at most 100 assets. */
    static final int PER_RUN = 5_000;

    /** This job's key on the wire. */
    public static final String JOB_KEY = "VEHICLE_ESTIMATES";

    private static final Logger log = LoggerFactory.getLogger(VehicleEstimates.class);

    private final AssetRepository assets;
    private final AssetValueRepository values;
    private final EstimatedVehicles estimated;
    private final TransactionTemplate transactions;
    private final Clock clock;

    /** The run record System health reads (ADR-0070). */
    private final JobRecorder job;

    public VehicleEstimates(
            AssetRepository assets,
            AssetValueRepository values,
            EstimatedVehicles estimated,
            PlatformTransactionManager transactionManager,
            Clock clock,
            BackgroundJobs jobs,
            VehicleValueProperties properties) {
        this.assets = assets;
        this.values = values;
        this.estimated = estimated;
        this.transactions = new TransactionTemplate(transactionManager);
        this.clock = clock;
        this.job = jobs.register(JOB_KEY, properties.refreshEvery());
    }

    /**
     * Brings the asset's curve points up to date: writes the missing ones and deletes the ones a
     * changed curve no longer has. Points before the curve's start, from an earlier curve, are
     * history and stay.
     *
     * @return whether any entry was written or deleted
     * @throws ConflictException {@code asset-limit-reached} if the points would pass the cap on
     *     values; nothing is changed then
     */
    boolean reconcile(Asset asset) {
        VehicleDepreciation curve = asset.depreciation().orElse(null);
        if (curve == null) {
            return false;
        }
        LocalDate through = LocalDate.now(clock);
        if (asset.soldOn().isPresent() && asset.soldOn().get().isBefore(through)) {
            // It stops counting from the day it was sold; no point after it says anything.
            through = asset.soldOn().get();
        }
        UUID householdId = asset.householdId();
        Set<LocalDate> typedDays =
                new HashSet<>(
                        values.findManualDaysFrom(householdId, asset.id(), curve.startDate()));
        Map<LocalDate, Money> wanted = new HashMap<>();
        for (Point point : curve.pointsThrough(through)) {
            if (!typedDays.contains(point.date())) {
                wanted.put(point.date(), point.value());
            }
        }
        // A point on a day the curve still wants is revalued in place, never deleted and written
        // again, so a changed curve cannot collide with ux_asset_values_estimate_day.
        List<AssetValue> stale = new ArrayList<>();
        Map<AssetValue, Money> revalued = new HashMap<>();
        for (AssetValue existing :
                values.findOfSourceFrom(
                        householdId, asset.id(), AssetValueSource.ESTIMATE, curve.startDate())) {
            Money want = wanted.remove(existing.valueAsOf());
            if (want == null) {
                stale.add(existing);
            } else if (want.amount().compareTo(existing.value()) != 0) {
                revalued.put(existing, want);
            }
        }
        if (stale.isEmpty() && revalued.isEmpty() && wanted.isEmpty()) {
            return false;
        }
        long after =
                values.countByHouseholdIdAndAssetId(householdId, asset.id())
                        - stale.size()
                        + wanted.size();
        if (after > AssetService.MAXIMUM_VALUES_PER_ASSET) {
            throw new ConflictException(
                    ErrorCode.ASSET_LIMIT_REACHED,
                    "an asset is limited to " + AssetService.MAXIMUM_VALUES_PER_ASSET + " values");
        }
        stale.forEach(values::delete);
        revalued.forEach(
                (existing, want) -> {
                    existing.revalue(asset, want);
                    values.save(existing);
                });
        wanted.forEach((day, value) -> values.save(AssetValue.estimated(asset, value, day)));
        asset.touch(clock.instant());
        return true;
    }

    /**
     * A member typed a value that differs from the current one (#63): the estimate stops, and the
     * points it wrote after the typed value's day go, so the typed value holds from its day on.
     * Points on or before that day stay as the history they were.
     */
    void typedValue(Asset asset, LocalDate typedOn) {
        if (asset.estimate().orElse(null) != AssetEstimate.DEPRECIATION) {
            return;
        }
        asset.stopEstimating();
        values.findOfSourceFrom(
                        asset.householdId(),
                        asset.id(),
                        AssetValueSource.ESTIMATE,
                        typedOn.plusDays(1))
                .forEach(values::delete);
        log.info(
                "vehicle estimate stopped by a typed value householdId={} assetId={}",
                asset.householdId(),
                asset.id());
    }

    /**
     * The job's step for one vehicle. A car whose next point would pass the cap on values stops
     * being estimated, as a typed value stops it, rather than failing every run from then on; its
     * points so far stay as history.
     *
     * @return whether anything changed
     */
    private boolean refresh(Asset asset) {
        try {
            return reconcile(asset);
        } catch (ConflictException full) {
            if (full.errorCode() != ErrorCode.ASSET_LIMIT_REACHED) {
                throw full;
            }
            asset.stopEstimating();
            asset.touch(clock.instant());
            log.info(
                    "vehicle estimate stopped at the cap on values householdId={} assetId={}",
                    asset.householdId(),
                    asset.id());
            return true;
        }
    }

    /**
     * The scheduled job: every estimated vehicle, each in a short transaction of its own with its
     * row locked, so a member's edit and the job serialize. A failure on one leaves the others
     * alone. Idempotent: a second run the same day changes nothing.
     *
     * @return how many vehicles gained or lost a point
     */
    public int refreshAll() {
        return job.run(this::refreshEach, Run::result).changed();
    }

    /** One run's tally: what moved, what could not be brought up to date, out of how many. */
    private record Run(int changed, int failed, int seen) {

        JobResult result() {
            if (failed == 0) {
                return JobResult.SUCCEEDED;
            }
            return failed == seen ? JobResult.FAILED : JobResult.PARTLY_FAILED;
        }
    }

    private Run refreshEach() {
        int changed = 0;
        int failed = 0;
        List<EstimatedVehicles.Ref> due = estimated.forJob(PER_RUN);
        for (EstimatedVehicles.Ref ref : due) {
            try {
                Boolean moved =
                        transactions.execute(
                                status ->
                                        assets.findByIdAndHouseholdIdForUpdate(
                                                        ref.assetId(), ref.householdId())
                                                .map(
                                                        asset -> {
                                                            boolean any = refresh(asset);
                                                            if (any) {
                                                                assets.saveAndFlush(asset);
                                                            }
                                                            return any;
                                                        })
                                                .orElse(false));
                if (Boolean.TRUE.equals(moved)) {
                    changed++;
                }
            } catch (RuntimeException refused) {
                failed++;
                // The type only: a message could carry a value.
                log.warn(
                        "vehicle estimate not refreshed householdId={} assetId={} reason={}",
                        ref.householdId(),
                        ref.assetId(),
                        refused.getClass().getSimpleName());
            }
        }
        if (changed > 0) {
            log.info("vehicle estimates refreshed vehicles={}", changed);
        }
        return new Run(changed, failed, due.size());
    }
}
