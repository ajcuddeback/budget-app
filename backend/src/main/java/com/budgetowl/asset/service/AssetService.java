package com.budgetowl.asset.service;

import com.budgetowl.asset.domain.Asset;
import com.budgetowl.asset.domain.AssetEstimate;
import com.budgetowl.asset.domain.AssetKind;
import com.budgetowl.asset.domain.AssetStatus;
import com.budgetowl.asset.domain.AssetValuation;
import com.budgetowl.asset.domain.AssetValue;
import com.budgetowl.asset.domain.AssetValueSource;
import com.budgetowl.asset.domain.EstimateStart;
import com.budgetowl.asset.domain.MassUnit;
import com.budgetowl.asset.domain.VehicleDepreciation;
import com.budgetowl.asset.persistence.AssetRepository;
import com.budgetowl.asset.persistence.AssetValueRepository;
import com.budgetowl.asset.persistence.InvestmentLinkLookup;
import com.budgetowl.asset.persistence.InvestmentPositionRepository;
import com.budgetowl.asset.service.AssetCommands.AssetChanges;
import com.budgetowl.asset.service.AssetCommands.NewAsset;
import com.budgetowl.asset.service.AssetCommands.VehicleChanges;
import com.budgetowl.asset.service.AssetValuer.Valued;
import com.budgetowl.asset.service.AssetViews.AssetView;
import com.budgetowl.asset.service.AssetViews.EquityReason;
import com.budgetowl.asset.service.AssetViews.HomeIndexView;
import com.budgetowl.asset.service.AssetViews.Page;
import com.budgetowl.asset.service.AssetViews.ValueView;
import com.budgetowl.asset.service.AssetViews.VehicleView;
import com.budgetowl.common.AmountText;
import com.budgetowl.common.BankCheck;
import com.budgetowl.common.CalendarRange;
import com.budgetowl.common.Change;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.HouseholdDay;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.common.web.PageResponse;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.persistence.DebtRepository;
import com.budgetowl.debt.service.DebtBalanceService;
import com.budgetowl.debt.service.DebtFacts;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.instance.domain.HousePriceArea;
import com.budgetowl.instance.domain.IndexQuarter;
import com.budgetowl.instance.domain.Metal;
import com.budgetowl.instance.service.MetalPriceService;
import com.budgetowl.transaction.service.TransactionService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Assets: what a household owns that is not an account, and the equity in the ones a debt secures
 * (docs/features/assets.md).
 *
 * <p>Scoping and roles work as everywhere else. Membership is resolved first and every repository
 * call is given that household's id; another household's asset or debt is a {@code 404}. <b>On
 * every write the role is checked before the asset is looked up</b>, so a {@code VIEWER} learns
 * nothing about which ids exist. {@code fk_assets_debt} is composite on {@code (debt_id,
 * household_id)}, so the database refuses a cross-household link too.
 *
 * <p><b>Nothing here logs a name, a value, a quantity or a note.</b> Audit lines carry ids.
 */
@Service
public class AssetService {

    /** A cost control: net worth and its trend read every asset. */
    public static final int MAXIMUM_PER_HOUSEHOLD = 100;

    /** Bounds the history the trend reads. */
    public static final int MAXIMUM_VALUES_PER_ASSET = 1_000;

    private static final Logger log = LoggerFactory.getLogger(AssetService.class);

    private final MembershipService memberships;
    private final AssetRepository assets;
    private final AssetValueRepository values;
    private final AssetValuer valuer;
    private final DebtRepository debts;
    private final DebtBalanceService debtBalances;
    private final MetalPriceService metalPrices;
    private final MetalEntryService metalEntries;
    private final TransactionService ledger;
    private final InvestmentPositionRepository investmentPositions;
    private final InvestmentLinkLookup investmentLinks;
    private final InvestmentBankFeed bankFeed;
    private final VehicleEstimates estimates;
    private final HomeIndexService homeIndex;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public AssetService(
            MembershipService memberships,
            AssetRepository assets,
            AssetValueRepository values,
            AssetValuer valuer,
            DebtRepository debts,
            DebtBalanceService debtBalances,
            MetalPriceService metalPrices,
            MetalEntryService metalEntries,
            TransactionService ledger,
            InvestmentPositionRepository investmentPositions,
            InvestmentLinkLookup investmentLinks,
            InvestmentBankFeed bankFeed,
            VehicleEstimates estimates,
            HomeIndexService homeIndex,
            Clock clock,
            ApplicationEventPublisher events) {
        this.memberships = memberships;
        this.assets = assets;
        this.values = values;
        this.valuer = valuer;
        this.debts = debts;
        this.debtBalances = debtBalances;
        this.metalPrices = metalPrices;
        this.metalEntries = metalEntries;
        this.ledger = ledger;
        this.investmentPositions = investmentPositions;
        this.investmentLinks = investmentLinks;
        this.bankFeed = bankFeed;
        this.estimates = estimates;
        this.homeIndex = homeIndex;
        this.clock = clock;
        this.events = events;
    }

    // ------------------------------------------------------------------------------------ reads

    /**
     * The household's assets: kind, then name, then id. A {@code VIEWER} may read.
     *
     * @param debtId narrows the list to the asset securing this debt; an unknown or foreign debt
     *     gives an empty page, never another household's asset
     */
    @Transactional(readOnly = true)
    public Page<AssetView> list(UUID actorId, UUID debtId, int page, int size) {
        return list(actorId, debtId, AssetStatus.ALL, page, size);
    }

    /**
     * As above.
     *
     * @param status {@code ALL} (what the list always returned), {@code ACTIVE} or {@code SOLD}
     *     (#103); a {@code debtId} narrows it to the one asset whatever the status
     */
    @Transactional(readOnly = true)
    public Page<AssetView> list(UUID actorId, UUID debtId, AssetStatus status, int page, int size) {
        Household household = memberships.requireMembership(actorId).household();
        if (debtId != null) {
            List<Asset> found =
                    assets.findByHouseholdIdAndDebtId(household.id(), debtId)
                            .map(List::of)
                            .orElse(List.of());
            return new Page<>(views(household.id(), found), 0, 1, found.size(), found.size());
        }
        Pageable pageable = pageable(page, size);
        org.springframework.data.domain.Page<Asset> found =
                switch (status == null ? AssetStatus.ALL : status) {
                    case ALL -> assets.findForHousehold(household.id(), pageable);
                    case ACTIVE -> assets.findActiveForHousehold(household.id(), pageable);
                    case SOLD -> assets.findSoldForHousehold(household.id(), pageable);
                };
        return new Page<>(
                views(household.id(), found.getContent()),
                found.getNumber(),
                found.getSize(),
                found.getTotalElements(),
                found.getTotalPages());
    }

    @Transactional(readOnly = true)
    public AssetView get(UUID actorId, UUID assetId) {
        Household household = memberships.requireMembership(actorId).household();
        return view(household.id(), require(assetId, household.id()));
    }

    /** The values typed for one asset, newest first. A {@code VIEWER} may read. */
    @Transactional(readOnly = true)
    public Page<ValueView> history(UUID actorId, UUID assetId, int page, int size) {
        Household household = memberships.requireMembership(actorId).household();
        Asset asset = require(assetId, household.id());
        org.springframework.data.domain.Page<AssetValue> found =
                values.findHistory(household.id(), asset.id(), pageable(page, size));
        List<ValueView> content = new ArrayList<>(found.getNumberOfElements());
        for (AssetValue row : found.getContent()) {
            content.add(
                    new ValueView(
                            Money.of(row.value(), asset.currency()),
                            row.valueAsOf(),
                            row.createdAt()));
        }
        return new Page<>(
                content,
                found.getNumber(),
                found.getSize(),
                found.getTotalElements(),
                found.getTotalPages());
    }

    // ----------------------------------------------------------------------------------- writes

    /**
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws ConflictException {@code asset-limit-reached}, {@code asset-debt-taken}
     * @throws NotFoundException if the debt is not this household's
     * @throws InvalidRequestException {@code validation-failed} naming the field, or {@code
     *     metal-prices-off}
     */
    @Transactional
    public AssetView create(UUID actorId, NewAsset requested) {
        Household household = memberships.requireWriteAccess(actorId).household();
        if (assets.countByHouseholdId(household.id()) >= MAXIMUM_PER_HOUSEHOLD) {
            throw new ConflictException(
                    ErrorCode.ASSET_LIMIT_REACHED,
                    "a household is limited to " + MAXIMUM_PER_HOUSEHOLD + " assets");
        }
        AssetKind kind = required(requested.kind(), "kind");
        AssetValuation valuation = required(requested.valuation(), "valuation");
        Currency currency = currencyFor(requested, household, valuation);

        Asset asset;
        try {
            asset = Asset.of(household, required(requested.name(), "name"), kind, currency);
            asset.annotate(requested.note());
        } catch (IllegalArgumentException refused) {
            throw invalid(refused.getMessage(), "name");
        }
        if (kind == AssetKind.PRECIOUS_METAL) {
            hold(
                    asset,
                    requested.metal(),
                    requested.quantity(),
                    requested.unit(),
                    requested.purity());
        } else if (requested.metal() != null
                || requested.quantity() != null
                || requested.unit() != null
                || requested.purity() != null) {
            throw invalid("only a metal holding has a metal, quantity, unit or purity", "metal");
        } else if (requested.paid() != null || requested.paidFromAccountId() != null) {
            throw invalid("only a metal holding records what was paid", "paid");
        }
        applyValuation(asset, valuation);
        if (requested.debtId() != null) {
            asset.secures(requireFreeDebt(requested.debtId(), household.id(), null));
        }

        Money value = null;
        LocalDate asOf = null;
        if (valuation == AssetValuation.MANUAL) {
            value = amount(required(requested.value(), "value"), asset.currency(), "value");
            asOf = requireDate(requested.valueAsOf());
        } else if (valuation == AssetValuation.HOLDINGS) {
            // A new investment valued from its holdings is worth nothing known until one is
            // added; a value typed with it is the value it had before them (#99).
            if (requested.value() != null || requested.valueAsOf() != null) {
                value = amount(required(requested.value(), "value"), asset.currency(), "value");
                asOf = requireDate(requested.valueAsOf());
            }
        } else if (requested.value() != null || requested.valueAsOf() != null) {
            throw invalid("a live-priced holding takes its value from the spot price", "value");
        }

        Asset saved = save(asset);
        if (value != null) {
            values.saveAndFlush(AssetValue.of(saved, value, asOf));
        }
        if (kind == AssetKind.PRECIOUS_METAL) {
            // A metal holding starts with one Bought entry of its quantity, dated today (#80).
            metalEntries.recordOpening(
                    household, saved, requested.paid(), requested.paidFromAccountId());
        }
        log.info(
                "asset created householdId={} assetId={} byUserId={}",
                household.id(),
                saved.id(),
                actorId);
        return view(household.id(), saved);
    }

    /**
     * A partial update. The kind and currency never change.
     *
     * @throws ConflictException {@code stale-version}, {@code asset-debt-taken}, {@code
     *     asset-limit-reached} past the history cap
     */
    @Transactional
    public AssetView update(UUID actorId, UUID assetId, AssetChanges changes) {
        Household household = memberships.requireWriteAccess(actorId).household();
        // A metal fact can write entries, and a value writes one: both take the same row lock as
        // the entry routes (#80, #102), so an edit, an add and a delete racing serialize and cannot
        // each pass the cap or the keep-one rule against what another is changing.
        boolean locks =
                changes.metal() != null
                        || changes.quantity() != null
                        || changes.unit() != null
                        || changes.purity() != null
                        || changes.value() != null
                        || changes.valueAsOf() != null
                        || !(changes.estimate() instanceof Change.Unchanged<AssetEstimate>);
        Asset asset =
                locks
                        ? assets.findByIdAndHouseholdIdForUpdate(assetId, household.id())
                                .orElseThrow(() -> new NotFoundException("no such asset"))
                        : require(assetId, household.id());
        if (asset.version() != changes.version()) {
            throw new ConflictException(
                    ErrorCode.STALE_VERSION, "the asset changed since it was read");
        }

        if (changes.name() != null) {
            try {
                asset.rename(changes.name());
            } catch (IllegalArgumentException refused) {
                throw invalid(refused.getMessage(), "name");
            }
        }
        switch (changes.note()) {
            case Change.Unchanged<String> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<String> ignored -> asset.annotate(null);
            case Change.SetTo<String> given -> {
                try {
                    asset.annotate(given.value());
                } catch (IllegalArgumentException refused) {
                    throw invalid(refused.getMessage(), "note");
                }
            }
        }
        if (changes.metal() != null
                || changes.quantity() != null
                || changes.unit() != null
                || changes.purity() != null) {
            if (asset.kind() != AssetKind.PRECIOUS_METAL) {
                throw invalid(
                        "only a metal holding has a metal, quantity, unit or purity", "metal");
            }
            BigDecimal quantityBefore = asset.quantity().orElse(null);
            hold(
                    asset,
                    changes.metal() == null ? asset.metal().orElse(null) : changes.metal(),
                    changes.quantity() == null
                            ? asset.quantity().map(BigDecimal::toPlainString).orElse(null)
                            : changes.quantity(),
                    changes.unit() == null ? asset.unit().orElse(null) : changes.unit(),
                    changes.purity() == null
                            ? asset.purity().map(BigDecimal::toPlainString).orElse(null)
                            : changes.purity());
            if (quantityBefore == null
                    || asset.quantity().orElseThrow().compareTo(quantityBefore) != 0) {
                // The older edit path: the quantity was typed, not entered as a purchase or a
                // sale. Record the difference as Bought or Sold today so the entries agree (#80).
                metalEntries.recordDifference(asset);
            }
        }
        // A phone a release behind knows no HOLDINGS and sends MANUAL with a rename, without a
        // value
        // (#99). Leaving holdings for a typed value takes that value in the same request, so such
        // an edit renames and keeps the investment valued from what it holds.
        boolean leavesHoldingsUnvalued =
                asset.isValuedFromHoldings()
                        && changes.valuation() == AssetValuation.MANUAL
                        && changes.value() == null;
        if (changes.valuation() != null
                && changes.valuation() != asset.valuation()
                && !leavesHoldingsUnvalued) {
            if (changes.valuation() == AssetValuation.HOLDINGS
                    && investmentLinks.isLinked(household.id(), asset.id())) {
                throw new ConflictException(
                        ErrorCode.INVESTMENT_BANK_VALUED, "a bank values this investment");
            }
            applyValuation(asset, changes.valuation());
        }
        switch (changes.debtId()) {
            case Change.Unchanged<UUID> ignored -> {
                // Not mentioned.
            }
            case Change.Cleared<UUID> ignored -> asset.secures(null);
            case Change.SetTo<UUID> linked ->
                    asset.secures(requireFreeDebt(linked.value(), household.id(), asset.id()));
        }

        boolean starts = changes.estimate() instanceof Change.SetTo<AssetEstimate>;
        if ((changes.value() != null || changes.valueAsOf() != null)
                && !echoesEstimate(household.id(), asset, changes)) {
            if (asset.isLivePriced()) {
                throw invalid("a live-priced holding takes its value from the spot price", "value");
            }
            LocalDate asOf = requireDate(changes.valueAsOf());
            Money typed = amount(required(changes.value(), "value"), asset.currency(), "value");
            if (starts) {
                requireNewestTyped(asset, asOf);
            }
            // Only a value that differs from the current one stops a car's curve (#63). The same
            // value, as an older client sends back with a rename, is a typed value for its day,
            // which the curve leaves alone, as the value-entry route has it.
            boolean differs =
                    asset.estimate().isPresent() && !valuer.isWorth(household.id(), asset, typed);
            recordValue(asset, typed, asOf);
            homeIndex.typed(asset, asOf);
            if (differs) {
                estimates.typedValue(asset, asOf);
            } else {
                estimates.reconcile(asset);
            }
        } else if (asset.valuation() == AssetValuation.MANUAL
                && values.countByHouseholdIdAndAssetId(household.id(), asset.id()) == 0) {
            throw invalid("a manual asset needs a value", "value");
        }

        switch (changes.estimate()) {
            case Change.Unchanged<AssetEstimate> ignored -> {
                // Not mentioned: an older client, or nothing to change.
            }
            case Change.Cleared<AssetEstimate> ignored -> asset.stopEstimating();
            case Change.SetTo<AssetEstimate> given -> {
                if (given.value() == AssetEstimate.HOUSE_PRICE_INDEX) {
                    homeIndex.follow(asset, changes.indexArea(), changes.indexPlaceId());
                    asset.touch(clock.instant());
                } else {
                    estimate(asset, given.value(), null, null);
                }
            }
        }

        Asset saved = save(asset);
        log.info(
                "asset updated householdId={} assetId={} byUserId={}",
                household.id(),
                assetId,
                actorId);
        return view(household.id(), saved);
    }

    /**
     * Saves what a vehicle is and how its value is estimated (#151), in one request. The details
     * replace what is stored; the VIN, the yearly rate, the start and the estimate are kept when
     * absent. Turning the estimate on, or saving while it is on, brings the curve's value entries
     * up to date at once.
     *
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException if the asset is not this household's
     * @throws InvalidRequestException {@code validation-failed} naming the field
     * @throws ConflictException {@code stale-version}, or {@code asset-limit-reached} if the curve
     *     would pass the cap on values
     */
    @Transactional
    public AssetView updateVehicle(UUID actorId, UUID assetId, VehicleChanges changes) {
        Household household = memberships.requireWriteAccess(actorId).household();
        // The same row lock as every value write, so the curve and a typed value serialize.
        Asset asset =
                assets.findByIdAndHouseholdIdForUpdate(assetId, household.id())
                        .orElseThrow(() -> new NotFoundException("no such asset"));
        if (asset.version() != changes.version()) {
            throw new ConflictException(
                    ErrorCode.STALE_VERSION, "the asset changed since it was read");
        }
        if (asset.kind() != AssetKind.VEHICLE) {
            throw invalid("only a vehicle has vehicle details", "kind");
        }
        try {
            asset.describeVehicle(
                    changes.modelYear(), changes.make(), changes.model(), changes.trim());
        } catch (IllegalArgumentException refused) {
            throw invalid(refused.getMessage(), "modelYear");
        }
        switch (changes.vin()) {
            case Change.Unchanged<String> ignored -> {
                // The client holds only the last six characters; absent keeps the VIN.
            }
            case Change.Cleared<String> ignored -> asset.identify(null);
            case Change.SetTo<String> given -> {
                try {
                    asset.identify(Asset.normalizeVin(given.value()));
                } catch (IllegalArgumentException refused) {
                    throw invalid(refused.getMessage(), "vin");
                }
            }
        }
        Money price =
                changes.purchasePrice() == null
                        ? null
                        : amount(changes.purchasePrice(), asset.currency(), "purchasePrice");
        LocalDate purchased =
                changes.purchaseDate() == null
                        ? null
                        : notInFuture(changes.purchaseDate(), "purchaseDate");
        asset.purchased(price == null ? null : price.amount(), purchased, changes.boughtNew());
        BigDecimal rate = changes.yearlyRate() == null ? null : yearlyRate(changes.yearlyRate());

        switch (changes.estimate()) {
            case Change.Unchanged<AssetEstimate> ignored -> {
                if (asset.estimate().orElse(null) == AssetEstimate.DEPRECIATION) {
                    estimate(asset, AssetEstimate.DEPRECIATION, rate, changes.startFrom());
                } else if (rate != null) {
                    asset.rememberRate(rate);
                }
            }
            case Change.Cleared<AssetEstimate> ignored -> {
                asset.stopEstimating();
                if (rate != null) {
                    asset.rememberRate(rate);
                }
            }
            case Change.SetTo<AssetEstimate> given ->
                    estimate(asset, given.value(), rate, changes.startFrom());
        }
        asset.touch(clock.instant());
        Asset saved = save(asset);
        log.info(
                "vehicle details updated householdId={} assetId={} byUserId={} estimate={}",
                household.id(),
                assetId,
                actorId,
                saved.estimate().map(Enum::name).orElse("none"));
        return view(household.id(), saved);
    }

    /** Deletes the asset and its history. The debt it secured is untouched. */
    @Transactional
    public void delete(UUID actorId, UUID assetId) {
        Household household = memberships.requireWriteAccess(actorId).household();
        Asset asset = require(assetId, household.id());
        assets.delete(asset);
        log.info(
                "asset deleted householdId={} assetId={} byUserId={}",
                household.id(),
                assetId,
                actorId);
    }

    // ------------------------------------------------------------------------------- internals

    private void recordValue(Asset asset, Money value, LocalDate asOf) {
        Optional<AssetValue> sameDay =
                values.findManualOnDay(asset.householdId(), asset.id(), asOf);
        // The asset's own row may not change, but its value does, and the version is what a client
        // holds to say which value it read.
        asset.touch(clock.instant());
        if (sameDay.isPresent()) {
            sameDay.get().revalue(asset, value);
            values.saveAndFlush(sameDay.get());
            events.publishEvent(new AssetValuesChanged(asset.householdId(), asset.id()));
            return;
        }
        if (values.countByHouseholdIdAndAssetId(asset.householdId(), asset.id())
                >= MAXIMUM_VALUES_PER_ASSET) {
            throw new ConflictException(
                    ErrorCode.ASSET_LIMIT_REACHED,
                    "an asset is limited to " + MAXIMUM_VALUES_PER_ASSET + " values");
        }
        values.saveAndFlush(AssetValue.of(asset, value, asOf));
        events.publishEvent(new AssetValuesChanged(asset.householdId(), asset.id()));
    }

    /**
     * Turns an estimate on, or restarts it with new settings. A vehicle's curve starts from the
     * purchase or from the latest typed value, and its points are written at once.
     *
     * @param rate null keeps the stored yearly rate, or the default
     * @param from null keeps the stored start, or the purchase
     */
    private void estimate(Asset asset, AssetEstimate kind, BigDecimal rate, EstimateStart from) {
        if (kind != AssetEstimate.DEPRECIATION || asset.kind() != AssetKind.VEHICLE) {
            throw invalid("this asset cannot be estimated that way", "estimate");
        }
        if (asset.valuation() != AssetValuation.MANUAL) {
            throw invalid("only a manually valued vehicle is estimated", "estimate");
        }
        // As a sold home follows no index. One sold while estimated keeps its curve up to the sale
        // (VehicleEstimates stops there), and its details can still be corrected.
        if (asset.isSold() && asset.estimate().orElse(null) != AssetEstimate.DEPRECIATION) {
            throw invalid("a sold vehicle is not estimated", "estimate");
        }
        BigDecimal paid = asset.purchasePrice().orElse(null);
        LocalDate purchased = asset.purchaseDate().orElse(null);
        if (paid == null || paid.signum() <= 0) {
            throw invalid("an estimate needs what was paid", "purchasePrice");
        }
        if (purchased == null) {
            throw invalid("an estimate needs the day it was bought", "purchaseDate");
        }
        BigDecimal yearly =
                rate != null ? rate : asset.estimateRate().orElse(VehicleDepreciation.DEFAULT_RATE);
        EstimateStart start =
                from != null ? from : asset.estimateFrom().orElse(EstimateStart.PURCHASE);
        BigDecimal startValue = paid;
        LocalDate startDate = purchased;
        if (start == EstimateStart.VALUE) {
            AssetValue typed =
                    values
                            .findManualNewestFirst(
                                    asset.householdId(), asset.id(), PageRequest.of(0, 1))
                            .stream()
                            .findFirst()
                            .filter(row -> row.value().signum() > 0)
                            .orElseThrow(
                                    () ->
                                            invalid(
                                                    "there is no typed value to start from",
                                                    "startFrom"));
            startValue = typed.value();
            startDate = typed.valueAsOf();
        }
        asset.depreciate(yearly, start, startValue, startDate);
        estimates.reconcile(asset);
    }

    /** A percentage from 5 to 40, with at most one decimal. */
    private static BigDecimal yearlyRate(String text) {
        BigDecimal rate = decimal(text, "yearlyRate");
        if (!VehicleDepreciation.isRateAllowed(rate)) {
            throw invalid("a yearly rate is from 5 to 40 percent", "yearlyRate");
        }
        return rate.setScale(1, RoundingMode.UNNECESSARY);
    }

    /** A day that has happened somewhere on Earth, and not before 1900. */
    private LocalDate notInFuture(LocalDate date, String field) {
        if (date.isAfter(HouseholdDay.latestToday(clock.instant()))) {
            throw invalid("this cannot be dated in the future", field);
        }
        return CalendarRange.within(date, field);
    }

    /**
     * Whether a value in a {@code PATCH} only repeats an asset's current estimate: the same amount
     * on the same day, where that value is a home's {@code INDEX} entry or a vehicle's {@code
     * ESTIMATE} point. A client that knows nothing of estimates sends the value back with a rename.
     * That is not a value typed by hand, so it neither stops the estimate nor turns the estimate
     * into a typed entry.
     */
    private boolean echoesEstimate(UUID householdId, Asset asset, AssetChanges changes) {
        AssetValueSource estimated =
                switch (asset.kind()) {
                    case PROPERTY -> AssetValueSource.INDEX;
                    case VEHICLE -> AssetValueSource.ESTIMATE;
                    default -> null;
                };
        if (estimated == null || changes.value() == null || changes.valueAsOf() == null) {
            return false;
        }
        Valued current = valuer.valueAll(householdId, List.of(asset)).get(asset.id());
        if (current == null
                || current.valueSource() != estimated
                || current.value() == null
                || !changes.valueAsOf().equals(current.valueAsOf())) {
            return false;
        }
        try {
            return new BigDecimal(changes.value().strip()).compareTo(current.value().amount()) == 0;
        } catch (NumberFormatException malformed) {
            return false;
        }
    }

    /**
     * The value a home starts following the index from is its newest typed one, so a value typed
     * with the start may not be older than one already recorded (ADR-0072).
     */
    private void requireNewestTyped(Asset asset, LocalDate asOf) {
        homeIndex
                .newestTyped(asset)
                .filter(newest -> newest.valueAsOf().isAfter(asOf))
                .ifPresent(
                        newest -> {
                            throw new InvalidRequestException(
                                    ErrorCode.HOUSE_PRICE_INDEX_NOT_NEWEST,
                                    "a newer value is already recorded",
                                    Map.of(
                                            "field",
                                            "valueAsOf",
                                            "date",
                                            newest.valueAsOf().toString()));
                        });
    }

    private void applyValuation(Asset asset, AssetValuation valuation) {
        if (valuation == AssetValuation.MANUAL) {
            asset.valueManually();
            return;
        }
        if (valuation == AssetValuation.HOLDINGS) {
            if (asset.kind() != AssetKind.INVESTMENT) {
                throw invalid("only an investment is valued from its holdings", "valuation");
            }
            asset.valueFromHoldings();
            return;
        }
        if (asset.kind() != AssetKind.PRECIOUS_METAL) {
            throw invalid("only a metal holding can follow a spot price", "valuation");
        }
        if (!asset.currency().equals(Asset.LIVE_PRICE_CURRENCY)) {
            throw invalid("a live price is in USD, and this holding is not", "valuation");
        }
        if (!metalPrices.isEnabled()) {
            throw new InvalidRequestException(
                    ErrorCode.METAL_PRICES_OFF,
                    "live metal prices are switched off on this instance",
                    Map.of("field", "valuation"));
        }
        asset.followSpotPrice();
    }

    private static void hold(
            Asset asset, Metal metal, String quantity, MassUnit unit, String purity) {
        required(metal, "metal");
        required(unit, "unit");
        BigDecimal parsedQuantity = decimal(required(quantity, "quantity"), "quantity");
        BigDecimal parsedPurity = decimal(required(purity, "purity"), "purity");
        try {
            asset.holding(metal, parsedQuantity, unit, parsedPurity);
        } catch (IllegalArgumentException refused) {
            throw invalid(
                    refused.getMessage(),
                    refused.getMessage().startsWith("a purity") ? "purity" : "quantity");
        }
    }

    private Currency currencyFor(
            NewAsset requested, Household household, AssetValuation valuation) {
        if (valuation == AssetValuation.LIVE_PRICE) {
            if (requested.currency() != null
                    && !Asset.LIVE_PRICE_CURRENCY
                            .getCurrencyCode()
                            .equalsIgnoreCase(requested.currency().strip())) {
                throw invalid("a live price is in USD", "currency");
            }
            return Asset.LIVE_PRICE_CURRENCY;
        }
        if (requested.currency() == null) {
            return household.baseCurrency();
        }
        try {
            return Currency.getInstance(requested.currency().strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            throw invalid("unknown currency", "currency");
        }
    }

    /**
     * The debt an asset secures, resolved through the household, and secured by no other asset. The
     * look-up is the readable answer; {@code ux_assets_debt_id} is the control.
     */
    private UUID requireFreeDebt(UUID debtId, UUID householdId, UUID self) {
        Debt debt =
                debts.findByIdAndHouseholdId(debtId, householdId)
                        .orElseThrow(() -> new NotFoundException("no such debt"));
        assets.findByHouseholdIdAndDebtId(householdId, debt.id())
                .filter(existing -> !existing.id().equals(self))
                .ifPresent(
                        existing -> {
                            throw debtTaken();
                        });
        return debt.id();
    }

    private static ConflictException debtTaken() {
        return new ConflictException(
                ErrorCode.ASSET_DEBT_TAKEN, "this debt already secures another asset");
    }

    private Asset save(Asset asset) {
        try {
            return assets.saveAndFlush(asset);
        } catch (DataIntegrityViolationException violation) {
            for (Throwable cause = violation; cause != null; cause = cause.getCause()) {
                String message = cause.getMessage();
                if (message != null && message.contains("ux_assets_debt_id")) {
                    throw debtTaken();
                }
            }
            throw violation;
        }
    }

    private AssetView view(UUID householdId, Asset asset) {
        return views(householdId, List.of(asset)).getFirst();
    }

    private List<AssetView> views(UUID householdId, List<Asset> found) {
        if (found.isEmpty()) {
            return List.of();
        }
        Map<UUID, Valued> valued = valuer.valueAll(householdId, found);
        Map<UUID, DebtFacts> secured = new HashMap<>();
        if (found.stream().anyMatch(asset -> asset.debtId().isPresent())) {
            for (DebtFacts facts : debtBalances.factsFor(householdId, true)) {
                secured.put(facts.debt().id(), facts);
            }
        }
        Map<UUID, UUID> soldAccounts = soldAccounts(householdId, found);
        Map<UUID, Integer> positionCounts = new HashMap<>();
        Map<UUID, BankCheck> bankChecks = Map.of();
        List<UUID> investments =
                found.stream()
                        .filter(asset -> asset.kind() == AssetKind.INVESTMENT)
                        .map(Asset::id)
                        .toList();
        if (!investments.isEmpty()) {
            investmentPositions
                    .findAllForAssets(householdId, investments)
                    .forEach(position -> positionCounts.merge(position.assetId(), 1, Integer::sum));
            bankChecks = bankFeed.checks(householdId);
        }
        Map<HousePriceArea, Map<String, String>> placeNames = homeIndex.placeNames(found);
        LocalDate today = LocalDate.now(clock);
        List<AssetView> views = new ArrayList<>(found.size());
        for (Asset asset : found) {
            Valued value = valued.get(asset.id());
            views.add(
                    view(
                            asset,
                            value,
                            secured,
                            soldAccounts,
                            positionCounts,
                            bankChecks.get(asset.id()),
                            homeIndexView(asset, value, placeNames),
                            today));
        }
        return List.copyOf(views);
    }

    /** The account each whole sale's transaction is in, by transaction id. One query. */
    private Map<UUID, UUID> soldAccounts(UUID householdId, List<Asset> found) {
        List<UUID> transactionIds =
                found.stream().flatMap(asset -> asset.soldTransactionId().stream()).toList();
        Map<UUID, UUID> accountOf = new HashMap<>();
        ledger.accountsOf(householdId, transactionIds)
                .forEach((id, account) -> accountOf.put(id, account.accountId()));
        return accountOf;
    }

    private static AssetView view(
            Asset asset,
            Valued valued,
            Map<UUID, DebtFacts> secured,
            Map<UUID, UUID> soldAccounts,
            Map<UUID, Integer> positionCounts,
            BankCheck bankCheck,
            HomeIndexView homeIndexView,
            LocalDate today) {
        boolean investment = asset.kind() == AssetKind.INVESTMENT;
        DebtFacts debt = asset.debtId().map(secured::get).orElse(null);
        Money equity = null;
        EquityReason reason = null;
        if (debt == null) {
            reason = EquityReason.NO_DEBT;
        } else if (valued.value() == null) {
            reason = EquityReason.NO_VALUE;
        } else if (!debt.balance().currency().equals(valued.value().currency())) {
            reason = EquityReason.CURRENCY_DIFFERS;
        } else {
            equity = valued.value().minus(debt.balance());
        }
        return new AssetView(
                asset.id(),
                asset.name(),
                asset.kind(),
                asset.currency().getCurrencyCode(),
                asset.valuation(),
                valued.value(),
                valued.valueAsOf(),
                asset.metal().orElse(null),
                asset.quantity().orElse(null),
                asset.unit().orElse(null),
                asset.purity().orElse(null),
                valued.price(),
                debt == null ? null : debt.debt().id(),
                debt == null ? null : debt.debt().name(),
                debt == null ? null : debt.balance(),
                equity,
                reason,
                asset.note().orElse(null),
                asset.createdAt(),
                asset.updatedAt(),
                asset.version(),
                asset.isSold(),
                asset.soldOn().orElse(null),
                asset.soldAmount().map(sold -> Money.of(sold, asset.currency())).orElse(null),
                asset.soldTransactionId().orElse(null),
                asset.soldTransactionId().map(soldAccounts::get).orElse(null),
                valued.valueSource(),
                investment ? positionCounts.getOrDefault(asset.id(), 0) : null,
                investment && asset.isValuedFromHoldings() ? valued.unpriced() : null,
                bankCheck != null,
                bankCheck,
                asset.estimate().orElse(null),
                homeIndexView,
                asset.kind() == AssetKind.VEHICLE ? vehicle(asset, valued, today) : null);
    }

    private static VehicleView vehicle(Asset asset, Valued valued, LocalDate today) {
        Currency currency = asset.currency();
        // Turned on beside a value typed after the curve's last point, the estimate shows from
        // its next one: up to a month on, so the card says when.
        LocalDate showsFrom =
                asset.isSold() || valued.valueSource() == AssetValueSource.ESTIMATE
                        ? null
                        : asset.depreciation()
                                .flatMap(curve -> curve.nextPointAfter(today))
                                .orElse(null);
        return new VehicleView(
                asset.modelYear().orElse(null),
                asset.vehicleMake().orElse(null),
                asset.vehicleModel().orElse(null),
                asset.vehicleTrim().orElse(null),
                asset.vinEnding().orElse(null),
                asset.purchasePrice().map(price -> Money.of(price, currency)).orElse(null),
                asset.purchaseDate().orElse(null),
                asset.boughtNew().orElse(null),
                VehicleDepreciation.boughtNew(
                        asset.boughtNew().orElse(null),
                        asset.modelYear().orElse(null),
                        asset.purchaseDate().orElse(null)),
                asset.estimateRate().orElse(null),
                asset.estimateFrom().orElse(null),
                asset.estimateStartValue().map(value -> Money.of(value, currency)).orElse(null),
                asset.estimateStartDate().orElse(null),
                showsFrom);
    }

    /** The area a home follows or followed, with the quarter its value was estimated from. */
    private static HomeIndexView homeIndexView(
            Asset asset, Valued valued, Map<HousePriceArea, Map<String, String>> placeNames) {
        if (asset.indexArea().isEmpty() || asset.indexPlaceId().isEmpty()) {
            return null;
        }
        HousePriceArea area = asset.indexArea().get();
        String placeId = asset.indexPlaceId().get();
        boolean estimated =
                valued != null
                        && valued.valueSource() == AssetValueSource.INDEX
                        && valued.valueAsOf() != null;
        return new HomeIndexView(
                area,
                placeId,
                placeNames.getOrDefault(area, Map.of()).get(placeId),
                asset.indexSeries().orElse(null),
                estimated ? IndexQuarter.of(valued.valueAsOf()) : null,
                asset.isIndexHeldBack());
    }

    private Asset require(UUID assetId, UUID householdId) {
        return assets.findByIdAndHouseholdId(assetId, householdId)
                .orElseThrow(() -> new NotFoundException("no such asset"));
    }

    /**
     * A value is a record of something known, so it is dated no later than tomorrow on the server's
     * clock — the day of slack is for a household east of the server.
     */
    private LocalDate requireDate(LocalDate date) {
        required(date, "valueAsOf");
        if (date.isAfter(LocalDate.now(clock).plusDays(1))) {
            throw invalid("a value cannot be dated in the future", "valueAsOf");
        }
        return CalendarRange.within(date, "valueAsOf");
    }

    /** Not negative, and no more precise than the currency: cents for dollars, none for yen. */
    static Money amount(String text, Currency currency, String field) {
        Money parsed = AmountText.parse(text, currency, AmountText.Sign.NOT_NEGATIVE, field);
        int digits = currency.getDefaultFractionDigits();
        int allowed = digits < 0 ? Money.SCALE : Math.min(digits, Money.SCALE);
        if (new BigDecimal(text.strip()).stripTrailingZeros().scale() > allowed) {
            throw invalid(
                    "an amount in "
                            + currency.getCurrencyCode()
                            + " has at most "
                            + allowed
                            + " decimal places",
                    field);
        }
        return parsed;
    }

    private static BigDecimal decimal(String text, String field) {
        try {
            return new BigDecimal(text.strip());
        } catch (NumberFormatException malformed) {
            throw invalid("not a decimal number", field);
        }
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

    private static Pageable pageable(int page, int size) {
        return PageResponse.request(page, size);
    }
}
