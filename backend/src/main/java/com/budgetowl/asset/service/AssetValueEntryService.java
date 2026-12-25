package com.budgetowl.asset.service;

import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.domain.AssetValue;
import com.budgetowl.asset.domain.AssetValueSource;
import com.budgetowl.asset.persistence.AssetRepository;
import com.budgetowl.asset.persistence.AssetValueRepository;
import com.budgetowl.common.CalendarRange;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.HouseholdDay;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.web.PageResponse;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The dated value entries of a non-metal asset (#102, docs/features/assets.md): list, add a past
 * value, delete one.
 *
 * <p>An asset's value is its latest entry by date, then by when it was created. It always keeps at
 * least one. A metal holding is valued by its quantity, so every route here refuses one ({@code
 * asset-value-entries-not-for-metals}).
 *
 * <p>Scoping and roles work as in {@link AssetService}: the household comes from the caller's
 * verified membership, an id in a path is a lookup key and another household's is a {@code 404},
 * and a write checks the role before anything is looked up. A write takes the asset's row lock, so
 * two writes racing cannot both pass the cap or the keep-one rule. <b>Nothing here logs an amount
 * or a date</b>; audit lines carry ids.
 */
@Service
public class AssetValueEntryService {

    private static final Logger log = LoggerFactory.getLogger(AssetValueEntryService.class);

    private final MembershipService memberships;
    private final AssetRepository assets;
    private final AssetValueRepository values;
    private final AssetValuer valuer;
    private final VehicleEstimates estimates;
    private final HomeIndexService homeIndex;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public AssetValueEntryService(
            MembershipService memberships,
            AssetRepository assets,
            AssetValueRepository values,
            AssetValuer valuer,
            VehicleEstimates estimates,
            HomeIndexService homeIndex,
            Clock clock,
            ApplicationEventPublisher events) {
        this.memberships = memberships;
        this.assets = assets;
        this.values = values;
        this.valuer = valuer;
        this.estimates = estimates;
        this.homeIndex = homeIndex;
        this.clock = clock;
        this.events = events;
    }

    /** What a caller asks to be recorded. The value is the wire's string. */
    public record NewEntry(String value, LocalDate date) {

        @Override
        public String toString() {
            return "NewEntry[]";
        }
    }

    /** One entry as a surface sees it. */
    public record EntryView(
            UUID id, Money value, LocalDate date, AssetValueSource source, Instant createdAt) {

        @Override
        public String toString() {
            return "EntryView[id=" + id + "]";
        }
    }

    // ------------------------------------------------------------------------------------ reads

    /** An asset's entries, newest first. A {@code VIEWER} may read. */
    @Transactional(readOnly = true)
    public AssetViews.Page<EntryView> list(UUID actorId, UUID assetId, int page, int size) {
        Household household = memberships.requireMembership(actorId).household();
        Asset asset = requireValued(assetId, household.id(), false);
        Page<AssetValue> found =
                values.findHistory(household.id(), asset.id(), PageResponse.request(page, size));
        List<EntryView> content = new ArrayList<>(found.getNumberOfElements());
        for (AssetValue row : found.getContent()) {
            content.add(view(asset, row));
        }
        return new AssetViews.Page<>(
                content,
                found.getNumber(),
                found.getSize(),
                found.getTotalElements(),
                found.getTotalPages());
    }

    // ----------------------------------------------------------------------------------- writes

    /**
     * Adds a value for a day, or replaces the household's own value for that day.
     *
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException if the asset is not this household's
     * @throws InvalidRequestException {@code validation-failed} naming the field, or {@code
     *     asset-value-entries-not-for-metals}
     * @throws ConflictException {@code asset-limit-reached} past {@link
     *     AssetService#MAXIMUM_VALUES_PER_ASSET}
     */
    @Transactional
    public EntryView add(UUID actorId, UUID assetId, NewEntry requested) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Asset asset = requireValued(assetId, household.id(), true);
        LocalDate date = requireDate(requested.date());
        Money value =
                AssetService.amount(
                        required(requested.value(), "value"), asset.currency(), "value");
        // Typing a value that differs from the current one stops an estimate (#63); one that does
        // not is still a typed value for its day, which the curve then leaves alone.
        boolean differs =
                asset.estimate().isPresent() && !valuer.isWorth(household.id(), asset, value);

        AssetValue entry = values.findManualOnDay(household.id(), asset.id(), date).orElse(null);
        if (entry != null) {
            // The household's second value for a day replaces its first, as the edit form always
            // has.
            entry.revalue(asset, value);
        } else {
            if (values.countByHouseholdIdAndAssetId(household.id(), asset.id())
                    >= AssetService.MAXIMUM_VALUES_PER_ASSET) {
                throw new ConflictException(
                        ErrorCode.ASSET_LIMIT_REACHED,
                        "an asset is limited to "
                                + AssetService.MAXIMUM_VALUES_PER_ASSET
                                + " values");
            }
            entry = AssetValue.of(asset, value, date);
        }
        AssetValue saved = values.saveAndFlush(entry);
        events.publishEvent(new AssetValuesChanged(household.id(), asset.id()));
        // A home's newest typed value wins over the index's estimates (#63, ADR-0072).
        homeIndex.typed(asset, date);
        // A car's typed value that differs from the current one stops its curve (#63); one that
        // does not is still a typed value for its day, which the curve then leaves alone.
        if (differs) {
            estimates.typedValue(asset, date);
        } else {
            estimates.reconcile(asset);
        }
        bump(asset);
        log.info(
                "asset value entry added householdId={} assetId={} entryId={} byUserId={}",
                household.id(),
                asset.id(),
                saved.id(),
                actorId);
        return view(asset, saved);
    }

    /**
     * @throws NotFoundException for an entry that is not this asset's in this household
     * @throws ConflictException {@code asset-value-last} for the asset's only entry
     */
    @Transactional
    public void delete(UUID actorId, UUID assetId, UUID entryId) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Asset asset = requireValued(assetId, household.id(), true);
        AssetValue entry =
                values.findByIdAndHouseholdIdAndAssetId(entryId, household.id(), asset.id())
                        .orElseThrow(() -> new NotFoundException("no such value entry"));
        // Deleting a home's starting value stops its estimate and takes the estimates made from it.
        List<AssetValue> alongside = homeIndex.deleting(asset, entry);
        if (values.countByHouseholdIdAndAssetId(household.id(), asset.id())
                <= 1 + alongside.size()) {
            throw new ConflictException(
                    ErrorCode.ASSET_VALUE_LAST, "an asset keeps at least one value");
        }
        alongside.forEach(values::delete);
        values.delete(entry);
        events.publishEvent(new AssetValuesChanged(household.id(), asset.id()));
        // A day freed of its typed value takes the curve's point again, while an estimate is on.
        estimates.reconcile(asset);
        bump(asset);
        log.info(
                "asset value entry deleted householdId={} assetId={} entryId={} byUserId={}",
                household.id(),
                asset.id(),
                entryId,
                actorId);
    }

    // ------------------------------------------------------------------------------- internals

    /**
     * The asset's own columns do not change, but its value may, and the version is what a client
     * holds to say which value it read (as on the edit path).
     */
    private void bump(Asset asset) {
        asset.touch(clock.instant());
        assets.saveAndFlush(asset);
    }

    private Asset requireValued(UUID assetId, UUID householdId, boolean forUpdate) {
        Asset asset =
                (forUpdate
                                ? assets.findByIdAndHouseholdIdForUpdate(assetId, householdId)
                                : assets.findByIdAndHouseholdId(assetId, householdId))
                        .orElseThrow(() -> new NotFoundException("no such asset"));
        if (asset.kind() == AssetKind.PRECIOUS_METAL) {
            throw metalRefused();
        }
        return asset;
    }

    static InvalidRequestException metalRefused() {
        return new InvalidRequestException(
                ErrorCode.ASSET_VALUE_ENTRIES_NOT_FOR_METALS,
                "a metal holding is valued by its quantity, not by value entries",
                Map.of());
    }

    /**
     * A value is a record of something known: dated no later than today <b>somewhere on Earth</b>,
     * the way every other day a household's write records is (there is no household time zone;
     * {@link HouseholdDay}), and not before 1900.
     */
    private LocalDate requireDate(LocalDate date) {
        required(date, "date");
        if (date.isAfter(HouseholdDay.latestToday(clock.instant()))) {
            throw invalid("a value cannot be dated in the future", "date");
        }
        return CalendarRange.within(date, "date");
    }

    private static EntryView view(Asset asset, AssetValue row) {
        return new EntryView(
                row.id(),
                Money.of(row.value(), asset.currency()),
                row.valueAsOf(),
                row.source(),
                row.createdAt());
    }

    private static <T> T required(T value, String field) {
        if (value == null) {
            throw invalid(field + " is required", field);
        }
        return value;
    }

    private static InvalidRequestException invalid(String detail, String field) {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED, detail, Map.of("field", field));
    }
}
