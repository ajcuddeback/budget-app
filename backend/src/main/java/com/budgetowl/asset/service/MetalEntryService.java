package com.budgetowl.asset.service;

import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.domain.MetalEntry;
import com.budgetowl.asset.domain.MetalEntryKind;
import com.budgetowl.asset.domain.MetalMovements;
import com.budgetowl.asset.domain.MetalMovements.Movement;
import com.budgetowl.asset.persistence.AssetRepository;
import com.budgetowl.asset.persistence.MetalEntryRepository;
import com.budgetowl.common.CalendarRange;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.web.PageResponse;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The dated Bought and Sold entries of a metal holding (#80, docs/features/assets.md).
 *
 * <p>A holding's quantity is the sum of its entries — Bought adds, Sold subtracts — and <b>never
 * goes below zero on any date</b>. {@code assets.quantity} stays, as the current total, and this
 * service is the only thing that changes it as a consequence of an entry, in the same transaction,
 * so an older client and every existing reader keep working. {@link #recordOpening} and {@link
 * #recordDifference} are how the holding's own create and edit paths stay consistent with its
 * entries.
 *
 * <p>Scoping and roles work as in {@link AssetService}: the household comes from the caller's
 * verified membership, an id in a path is a lookup key, another household's is a {@code 404}, and a
 * write checks the role before anything is looked up. <b>Nothing here logs a quantity or a
 * date</b>; audit lines carry ids.
 */
@Service
public class MetalEntryService {

    /** A cost control: the value history reads every entry of every holding. */
    public static final int MAXIMUM_PER_ASSET = 1_000;

    private static final Logger log = LoggerFactory.getLogger(MetalEntryService.class);

    private final MembershipService memberships;
    private final AssetRepository assets;
    private final MetalEntryRepository entries;
    private final Clock clock;

    public MetalEntryService(
            MembershipService memberships,
            AssetRepository assets,
            MetalEntryRepository entries,
            Clock clock) {
        this.memberships = memberships;
        this.assets = assets;
        this.entries = entries;
        this.clock = clock;
    }

    /** What a caller asks to be recorded. The quantity is the wire's string. */
    public record NewEntry(MetalEntryKind kind, LocalDate date, String quantity) {

        @Override
        public String toString() {
            return "NewEntry[kind=" + kind + "]";
        }
    }

    /** One entry as a surface sees it. */
    public record EntryView(
            UUID id,
            MetalEntryKind kind,
            LocalDate date,
            BigDecimal quantity,
            java.time.Instant createdAt) {

        @Override
        public String toString() {
            return "EntryView[id=" + id + "]";
        }
    }

    /**
     * The entry just recorded, and the holding's quantity after it.
     *
     * @param holdingQuantity the sum of all the holding's entries, now also {@code assets.quantity}
     */
    public record Recorded(EntryView entry, BigDecimal holdingQuantity) {

        @Override
        public String toString() {
            return "Recorded[id=" + entry.id() + "]";
        }
    }

    // ------------------------------------------------------------------------------------ reads

    /** A holding's entries, newest first. A {@code VIEWER} may read. */
    @Transactional(readOnly = true)
    public AssetViews.Page<EntryView> list(UUID actorId, UUID assetId, int page, int size) {
        Household household = memberships.requireMembership(actorId).household();
        Asset asset = requireMetal(assetId, household.id(), false);
        int clamped =
                Math.clamp(
                        size <= 0 ? PageResponse.DEFAULT_SIZE : size, 1, PageResponse.MAXIMUM_SIZE);
        Page<MetalEntry> found =
                entries.findPageForAsset(
                        household.id(), asset.id(), PageRequest.of(Math.max(page, 0), clamped));
        List<EntryView> content = new ArrayList<>(found.getNumberOfElements());
        for (MetalEntry entry : found.getContent()) {
            content.add(view(entry));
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
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException if the asset is not a metal holding of this household
     * @throws InvalidRequestException {@code validation-failed} naming the field, or {@code
     *     metal-quantity-negative}
     * @throws ConflictException {@code asset-limit-reached} past {@link #MAXIMUM_PER_ASSET}
     */
    @Transactional
    public Recorded add(UUID actorId, UUID assetId, NewEntry requested) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Asset asset = requireMetal(assetId, household.id(), true);
        MetalEntryKind kind = required(requested.kind(), "kind");
        LocalDate date = requireDate(requested.date());
        BigDecimal quantity = quantity(requested.quantity());

        MetalEntry entry = record(asset, household.id(), kind, date, quantity);
        log.info(
                "metal entry added householdId={} assetId={} entryId={} byUserId={}",
                household.id(),
                asset.id(),
                entry.id(),
                actorId);
        return new Recorded(view(entry), asset.quantity().orElseThrow());
    }

    /**
     * @throws NotFoundException for an entry that is not this holding's in this household
     * @throws InvalidRequestException {@code metal-quantity-negative} if a later sale depended on
     *     it
     */
    @Transactional
    public void delete(UUID actorId, UUID assetId, UUID entryId) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Asset asset = requireMetal(assetId, household.id(), true);
        MetalEntry entry =
                entries.findByIdAndHouseholdIdAndAssetId(entryId, household.id(), asset.id())
                        .orElseThrow(() -> new NotFoundException("no such entry"));
        List<MetalEntry> remaining =
                new ArrayList<>(entries.findAllForAsset(household.id(), asset.id()));
        remaining.removeIf(other -> other.id().equals(entry.id()));
        BigDecimal total = requireNeverNegative(remaining);
        entries.delete(entry);
        follow(asset, total);
        log.info(
                "metal entry deleted householdId={} assetId={} entryId={} byUserId={}",
                household.id(),
                asset.id(),
                entryId,
                actorId);
    }

    // ----------------------------------------------------- the holding's own create and edit paths

    /**
     * A new metal holding's first entry: Bought, today, of the quantity it was created with. The
     * caller has already checked the household and the role; this runs in its transaction.
     */
    void recordOpening(Asset saved) {
        MetalEntry entry =
                MetalEntry.of(
                        saved,
                        MetalEntryKind.BOUGHT,
                        LocalDate.now(clock),
                        saved.quantity().orElseThrow());
        entries.saveAndFlush(entry);
    }

    /**
     * The quantity was edited on the holding's own edit path (an older client, which knows nothing
     * of entries): record the difference between what the entries add up to and the new quantity as
     * a Bought or a Sold <b>dated today</b>, so the entries and the quantity agree again. Nothing
     * is recorded when they already agree.
     *
     * @throws InvalidRequestException {@code metal-quantity-negative} if a sale today would take
     *     the holding below zero on a later date (an entry dated after today)
     */
    void recordDifference(Asset asset) {
        List<MetalEntry> existing = entries.findAllForAsset(asset.householdId(), asset.id());
        BigDecimal summed = MetalMovements.total(movements(existing));
        BigDecimal wanted = asset.quantity().orElseThrow();
        BigDecimal difference = wanted.subtract(summed);
        if (difference.signum() == 0) {
            return;
        }
        record(
                asset,
                asset.householdId(),
                difference.signum() > 0 ? MetalEntryKind.BOUGHT : MetalEntryKind.SOLD,
                LocalDate.now(clock),
                difference.abs());
    }

    // ------------------------------------------------------------------------------- internals

    /** Adds an entry to a locked holding and keeps its quantity in step. */
    private MetalEntry record(
            Asset asset,
            UUID householdId,
            MetalEntryKind kind,
            LocalDate date,
            BigDecimal quantity) {
        if (entries.countByHouseholdIdAndAssetId(householdId, asset.id()) >= MAXIMUM_PER_ASSET) {
            throw new ConflictException(
                    ErrorCode.ASSET_LIMIT_REACHED,
                    "a holding is limited to " + MAXIMUM_PER_ASSET + " entries");
        }
        MetalEntry entry;
        try {
            entry = MetalEntry.of(asset, kind, date, quantity);
        } catch (IllegalArgumentException refused) {
            throw invalid(refused.getMessage(), "quantity");
        }
        List<MetalEntry> all = new ArrayList<>(entries.findAllForAsset(householdId, asset.id()));
        all.add(entry);
        BigDecimal total = requireNeverNegative(all);
        MetalEntry saved = entries.saveAndFlush(entry);
        follow(asset, total);
        return saved;
    }

    /** The total of {@code all}, which must not go below zero on any date. */
    private static BigDecimal requireNeverNegative(List<MetalEntry> all) {
        List<Movement> movements = movements(all);
        MetalMovements.firstNegativeDate(movements)
                .ifPresent(
                        date -> {
                            throw new InvalidRequestException(
                                    ErrorCode.METAL_QUANTITY_NEGATIVE,
                                    "the holding would be below zero on a date",
                                    Map.of("field", "quantity", "date", date.toString()));
                        });
        return MetalMovements.total(movements);
    }

    private void follow(Asset asset, BigDecimal total) {
        try {
            asset.followEntries(total);
        } catch (IllegalArgumentException refused) {
            throw invalid(refused.getMessage(), "quantity");
        }
        // The asset's own columns may not change, but its quantity does, and the version is what a
        // client holds to say which quantity it read.
        asset.touch(clock.instant());
        assets.saveAndFlush(asset);
    }

    private static List<Movement> movements(List<MetalEntry> all) {
        return all.stream().map(MetalEntry::movement).toList();
    }

    private Asset requireMetal(UUID assetId, UUID householdId, boolean forUpdate) {
        Asset asset =
                (forUpdate
                                ? assets.findByIdAndHouseholdIdForUpdate(assetId, householdId)
                                : assets.findByIdAndHouseholdId(assetId, householdId))
                        .orElseThrow(() -> new NotFoundException("no such asset"));
        if (asset.kind() != AssetKind.PRECIOUS_METAL) {
            throw new NotFoundException("no such metal holding");
        }
        return asset;
    }

    /**
     * An entry records something that happened, so it is dated no later than tomorrow on the
     * server's clock (the day of slack is for a household east of the server), as a value is.
     */
    private LocalDate requireDate(LocalDate date) {
        required(date, "date");
        if (date.isAfter(LocalDate.now(clock).plusDays(1))) {
            throw invalid("an entry cannot be dated in the future", "date");
        }
        return CalendarRange.within(date, "date");
    }

    private static BigDecimal quantity(String text) {
        BigDecimal parsed;
        try {
            parsed = new BigDecimal(required(text, "quantity").strip());
        } catch (NumberFormatException malformed) {
            throw invalid("not a decimal number", "quantity");
        }
        if (parsed.signum() <= 0
                || parsed.compareTo(Asset.MAXIMUM_QUANTITY) >= 0
                || parsed.stripTrailingZeros().scale() > 6) {
            throw invalid("a quantity is above zero, with at most 6 decimals", "quantity");
        }
        return parsed;
    }

    private static EntryView view(MetalEntry entry) {
        return new EntryView(
                entry.id(), entry.kind(), entry.entryDate(), entry.quantity(), entry.createdAt());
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
