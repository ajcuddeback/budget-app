package com.budgetowl.asset.domain;

import com.budgetowl.common.HouseholdOwned;
import com.budgetowl.common.Money;
import com.budgetowl.household.domain.Household;
import com.budgetowl.instance.domain.HousePriceArea;
import com.budgetowl.instance.domain.HousePriceSeries;
import com.budgetowl.instance.domain.Metal;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Currency;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * Something a household owns that is not an account (docs/features/assets.md).
 *
 * <p><b>There is no value column.</b> A manual value is the latest {@link AssetValue}, so the
 * figure and its history cannot disagree; a live-priced holding is valued on read from the stored
 * spot price by {@link #valueAt}.
 *
 * <p>The kind is fixed at creation. A metal holding carries its metal, quantity, unit and purity,
 * and nothing else carries any of them — {@code ck_assets_metal_facts}.
 */
@Entity
@Table(name = "assets")
public class Asset implements HouseholdOwned {

    /** 1–60 characters after trimming, matching {@code ck_assets_name_length}. */
    public static final int NAME_MAX_LENGTH = 60;

    public static final int NOTE_MAX_LENGTH = 500;

    /** The provider's currency. A live-priced holding is in it (ADR-0050). */
    public static final Currency LIVE_PRICE_CURRENCY = Currency.getInstance("USD");

    /** A vehicle's make, model and trim: 1–60 characters each ({@code ck_assets_vehicle_text}). */
    public static final int VEHICLE_TEXT_MAX_LENGTH = 60;

    /** 17 characters, digits and capitals without I, O or Q ({@code ck_assets_vehicle_vin}). */
    public static final Pattern VIN = Pattern.compile("^[A-HJ-NPR-Z0-9]{17}$");

    /** How much of a VIN is ever shown or returned. */
    public static final int VIN_SHOWN = 6;

    /**
     * How a typed VIN is read: surrounding space dropped, letters upper-cased, nothing else.
     *
     * @return the VIN in its stored form, or {@code null} for {@code null}
     */
    public static String normalizeVin(String typed) {
        return typed == null ? null : typed.strip().toUpperCase(Locale.ROOT);
    }

    /** A normalized VIN: 17 characters, digits and capitals without I, O or Q. */
    public static boolean isVin(String normalized) {
        return normalized != null && VIN.matcher(normalized).matches();
    }

    /** Below the {@code quantity < 1000000000} CHECK. */
    public static final BigDecimal MAXIMUM_QUANTITY = new BigDecimal("1000000000");

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "name", nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, updatable = false)
    private AssetKind kind;

    @Column(name = "currency", nullable = false)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "valuation", nullable = false)
    private AssetValuation valuation;

    @Enumerated(EnumType.STRING)
    @Column(name = "metal")
    private Metal metal;

    @Column(name = "quantity")
    private BigDecimal quantity;

    @Enumerated(EnumType.STRING)
    @Column(name = "unit")
    private MassUnit unit;

    @Column(name = "purity")
    private BigDecimal purity;

    @Column(name = "debt_id")
    private UUID debtId;

    @Column(name = "note")
    private String note;

    @Column(name = "sold_on")
    private LocalDate soldOn;

    @Column(name = "sold_amount")
    private BigDecimal soldAmount;

    @Column(name = "sold_transaction_id")
    private UUID soldTransactionId;

    /** Which estimate keeps the value, if any (V77, V78). */
    @Enumerated(EnumType.STRING)
    @Column(name = "estimate")
    private AssetEstimate estimate;

    @Enumerated(EnumType.STRING)
    @Column(name = "index_area")
    private HousePriceArea indexArea;

    @Column(name = "index_place_id")
    private String indexPlaceId;

    @Enumerated(EnumType.STRING)
    @Column(name = "index_series")
    private HousePriceSeries indexSeries;

    @Column(name = "index_held_back", nullable = false)
    private boolean indexHeldBack;

    @Column(name = "model_year")
    private Integer modelYear;

    @Column(name = "vehicle_make")
    private String vehicleMake;

    @Column(name = "vehicle_model")
    private String vehicleModel;

    @Column(name = "vehicle_trim")
    private String vehicleTrim;

    /** Household data: never logged, and returned only as its last {@link #VIN_SHOWN}. */
    @Column(name = "vehicle_vin")
    private String vehicleVin;

    @Column(name = "purchase_price")
    private BigDecimal purchasePrice;

    @Column(name = "purchase_date")
    private LocalDate purchaseDate;

    @Column(name = "bought_new")
    private Boolean boughtNew;

    /** A percentage a year. Kept when the estimate is turned off, so turning it on remembers. */
    @Column(name = "estimate_rate")
    private BigDecimal estimateRate;

    @Enumerated(EnumType.STRING)
    @Column(name = "estimate_from")
    private EstimateStart estimateFrom;

    @Column(name = "estimate_start_value")
    private BigDecimal estimateStartValue;

    @Column(name = "estimate_start_date")
    private LocalDate estimateStartDate;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /** For Hibernate and the factory. */
    protected Asset() {
        // Hibernate, and of().
    }

    /**
     * A manually valued asset. A metal holding is given its facts with {@link #holding} before it
     * is saved.
     *
     * @param household the owner, never an id a caller supplied
     */
    public static Asset of(Household household, String name, AssetKind kind, Currency currency) {
        Objects.requireNonNull(household, "household");
        Asset asset = new Asset();
        asset.householdId = household.id();
        asset.kind = Objects.requireNonNull(kind, "kind");
        asset.currency = Objects.requireNonNull(currency, "currency").getCurrencyCode();
        asset.valuation = AssetValuation.MANUAL;
        asset.rename(name);
        return asset;
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public String name() {
        return name;
    }

    public AssetKind kind() {
        return kind;
    }

    public Currency currency() {
        return Currency.getInstance(currency);
    }

    public AssetValuation valuation() {
        return valuation;
    }

    public boolean isLivePriced() {
        return valuation == AssetValuation.LIVE_PRICE;
    }

    public Optional<Metal> metal() {
        return Optional.ofNullable(metal);
    }

    public Optional<BigDecimal> quantity() {
        return Optional.ofNullable(quantity);
    }

    public Optional<MassUnit> unit() {
        return Optional.ofNullable(unit);
    }

    public Optional<BigDecimal> purity() {
        return Optional.ofNullable(purity);
    }

    public Optional<UUID> debtId() {
        return Optional.ofNullable(debtId);
    }

    public Optional<String> note() {
        return Optional.ofNullable(note);
    }

    /** The day it was sold, if it has been (V59). It stops counting from that day. */
    public Optional<LocalDate> soldOn() {
        return Optional.ofNullable(soldOn);
    }

    /** What a whole sale of a non-metal asset was for. Empty for a metal, whose entries say. */
    public Optional<BigDecimal> soldAmount() {
        return Optional.ofNullable(soldAmount);
    }

    /** The money-in transaction a whole sale recorded, while it still exists. */
    public Optional<UUID> soldTransactionId() {
        return Optional.ofNullable(soldTransactionId);
    }

    /**
     * Whether the asset has been sold: a sale is on record, or it is a metal holding with nothing
     * left (which 0.6.0 already allowed).
     */
    public boolean isSold() {
        return soldOn != null
                || (kind == AssetKind.PRECIOUS_METAL && quantity != null && quantity.signum() == 0);
    }

    /** The automatic estimate adding value entries to it, if any (V77). */
    public Optional<AssetEstimate> estimate() {
        return Optional.ofNullable(estimate);
    }

    public boolean followsHousePriceIndex() {
        return estimate == AssetEstimate.HOUSE_PRICE_INDEX;
    }

    /**
     * The area a home follows, or last followed: kept when it stops, so starting again offers the
     * same one. Empty for a home that never has.
     */
    public Optional<HousePriceArea> indexArea() {
        return Optional.ofNullable(indexArea);
    }

    public Optional<String> indexPlaceId() {
        return Optional.ofNullable(indexPlaceId);
    }

    public Optional<HousePriceSeries> indexSeries() {
        return Optional.ofNullable(indexSeries);
    }

    /** The last refresh moved further than the sanity bound, so the earlier estimates were kept. */
    public boolean isIndexHeldBack() {
        return indexHeldBack;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    public long version() {
        return version;
    }

    public void rename(String newName) {
        String trimmed = Objects.requireNonNull(newName, "name").strip();
        if (trimmed.isEmpty() || trimmed.length() > NAME_MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "an asset name must be 1–" + NAME_MAX_LENGTH + " characters");
        }
        this.name = trimmed;
    }

    /** {@code null} or blank removes the note. */
    public void annotate(String newNote) {
        if (newNote == null || newNote.isBlank()) {
            this.note = null;
            return;
        }
        String trimmed = newNote.strip();
        if (trimmed.length() > NOTE_MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "a note is at most " + NOTE_MAX_LENGTH + " characters");
        }
        this.note = trimmed;
    }

    /**
     * What a metal holding holds.
     *
     * @throws IllegalArgumentException on anything that is not a metal, or a quantity or purity out
     *     of range
     */
    public void holding(
            Metal newMetal, BigDecimal newQuantity, MassUnit newUnit, BigDecimal newPurity) {
        if (kind != AssetKind.PRECIOUS_METAL) {
            throw new IllegalArgumentException("only a metal holding has a metal");
        }
        Objects.requireNonNull(newMetal, "metal");
        Objects.requireNonNull(newUnit, "unit");
        // A holding sold down to nothing (#80) keeps a quantity of zero, and may be renamed or have
        // its purity edited while it does; but nobody can type a zero in.
        boolean stillNothing =
                newQuantity != null
                        && newQuantity.signum() == 0
                        && quantity != null
                        && quantity.signum() == 0;
        if (newQuantity == null
                || (newQuantity.signum() <= 0 && !stillNothing)
                || newQuantity.compareTo(MAXIMUM_QUANTITY) >= 0
                || newQuantity.stripTrailingZeros().scale() > 6) {
            throw new IllegalArgumentException("a quantity is above zero, with at most 6 decimals");
        }
        if (newPurity == null
                || newPurity.signum() <= 0
                || newPurity.compareTo(BigDecimal.ONE) > 0
                || newPurity.stripTrailingZeros().scale() > 4) {
            throw new IllegalArgumentException(
                    "a purity is above 0 and at most 1, with 4 decimals");
        }
        this.metal = newMetal;
        this.quantity = newQuantity;
        this.unit = newUnit;
        this.purity = newPurity;
    }

    /**
     * Keeps the current quantity in step with the sum of the holding's entries (#80). Unlike {@link
     * #holding}, zero is allowed: a holding can be sold down to nothing.
     *
     * @throws IllegalArgumentException if the total is negative, too large or too precise
     * @throws IllegalStateException for anything that is not a metal holding
     */
    public void followEntries(BigDecimal total) {
        if (kind != AssetKind.PRECIOUS_METAL || metal == null) {
            throw new IllegalStateException("only a metal holding has entries");
        }
        if (total == null
                || total.signum() < 0
                || total.compareTo(MAXIMUM_QUANTITY) >= 0
                || total.stripTrailingZeros().scale() > 6) {
            throw new IllegalArgumentException(
                    "a quantity is zero or more, with at most 6 decimals");
        }
        this.quantity = total.setScale(6, RoundingMode.UNNECESSARY);
        if (total.signum() > 0) {
            // Whatever put something back (a purchase, or undoing the sale) ends the sold state.
            this.soldOn = null;
        }
    }

    /**
     * A whole sale of a home, vehicle or other asset (#103).
     *
     * @param amount what it sold for, not negative
     * @param transactionId the money-in transaction the sale recorded, or null for none
     * @throws IllegalStateException for a metal holding (sold by quantity) or one already sold
     */
    public void sellWhole(LocalDate on, BigDecimal amount, UUID transactionId) {
        if (kind == AssetKind.PRECIOUS_METAL) {
            throw new IllegalStateException("a metal holding is sold by quantity");
        }
        if (soldOn != null) {
            throw new IllegalStateException("already sold");
        }
        this.soldOn = Objects.requireNonNull(on, "date");
        this.soldAmount = Objects.requireNonNull(amount, "amount");
        this.soldTransactionId = transactionId;
    }

    /** The sale that took a metal holding to nothing. Its price is on its entry. */
    public void soldOut(LocalDate on) {
        if (kind != AssetKind.PRECIOUS_METAL) {
            throw new IllegalStateException("only a metal holding is sold out");
        }
        this.soldOn = Objects.requireNonNull(on, "date");
    }

    /** Undoes a whole sale: the asset counts again from its own history. */
    public void unsell() {
        this.soldOn = null;
        this.soldAmount = null;
        this.soldTransactionId = null;
    }

    /** Valued by what the household types. */
    public void valueManually() {
        this.valuation = AssetValuation.MANUAL;
    }

    /**
     * Valued from its positions (#99). Before its first entry it is still worth its value entry in
     * effect then.
     *
     * @throws IllegalStateException for anything that is not an investment
     */
    public void valueFromHoldings() {
        if (kind != AssetKind.INVESTMENT) {
            throw new IllegalStateException("only an investment is valued from its holdings");
        }
        this.valuation = AssetValuation.HOLDINGS;
    }

    public boolean isValuedFromHoldings() {
        return valuation == AssetValuation.HOLDINGS;
    }

    /**
     * Valued at the spot price, in the provider's currency. Whether live prices are switched on is
     * the service's question; whether this asset can follow one is this class's.
     *
     * @throws IllegalStateException for anything that is not a metal holding
     */
    public void followSpotPrice() {
        if (kind != AssetKind.PRECIOUS_METAL || metal == null) {
            throw new IllegalStateException("only a metal holding follows a spot price");
        }
        this.valuation = AssetValuation.LIVE_PRICE;
        this.currency = LIVE_PRICE_CURRENCY.getCurrencyCode();
    }

    /**
     * Follows the house price index for a place, under the series chosen for its starting value
     * (ADR-0072). Whether the index is switched on and covers the place is the service's question;
     * whether this asset can follow one is this class's.
     *
     * @throws IllegalStateException for anything but a home valued by its entries, or a sold one
     * @throws IllegalArgumentException for a place id that is not the area's shape
     */
    public void followHousePriceIndex(
            HousePriceArea area, String placeId, HousePriceSeries series) {
        if (kind != AssetKind.PROPERTY || valuation != AssetValuation.MANUAL) {
            throw new IllegalStateException("only a home follows the house price index");
        }
        if (soldOn != null) {
            throw new IllegalStateException("a sold home does not follow the house price index");
        }
        Objects.requireNonNull(area, "area");
        if (!area.isPlaceId(placeId)) {
            throw new IllegalArgumentException("not a place id for " + area);
        }
        this.estimate = AssetEstimate.HOUSE_PRICE_INDEX;
        this.indexArea = area;
        this.indexPlaceId = placeId;
        this.indexSeries = Objects.requireNonNull(series, "series");
        this.indexHeldBack = false;
    }

    /**
     * Stops any estimate. The estimates already recorded stay as history, and the area (or a
     * vehicle's curve settings) is kept so that starting again offers it.
     */
    public void stopEstimating() {
        this.estimate = null;
        this.indexHeldBack = false;
    }

    /** Whether the last refresh was held back by the sanity bound (ADR-0072). */
    public void holdBackIndex(boolean heldBack) {
        this.indexHeldBack = heldBack;
    }

    /**
     * The debt this asset secures, or {@code null} for none. The caller has resolved it through the
     * household; this entity holds an id and cannot.
     */
    public void secures(UUID newDebtId) {
        this.debtId = newDebtId;
    }

    /**
     * Marks the asset changed although none of its own columns did: a new value is a change to the
     * asset, and the version is what a client holds to say which value it read. Strictly later by a
     * microsecond, so a stopped clock still dirties the row (docs/memory/gotchas.md).
     */
    public void touch(Instant now) {
        Objects.requireNonNull(now, "now");
        Instant floor = updatedAt == null ? now : updatedAt.plus(1, ChronoUnit.MICROS);
        this.updatedAt = now.isAfter(floor) ? now : floor;
    }

    /**
     * What this holding is worth at a spot price per troy ounce: troy ounces × purity × spot,
     * rounded half-even to the currency's minor unit once, at the end.
     *
     * <p>Grams are divided by 31.1034768 in the same step, so no intermediate figure is rounded.
     */
    public Money valueAt(BigDecimal spotPerTroyOunce) {
        return valueAt(spotPerTroyOunce, quantity);
    }

    /** The same for a quantity other than today's: what the holding held on some past day. */
    public Money valueAt(BigDecimal spotPerTroyOunce, BigDecimal heldQuantity) {
        if (metal == null) {
            throw new IllegalStateException("only a metal holding has a spot value");
        }
        int minor = Math.max(currency().getDefaultFractionDigits(), 0);
        BigDecimal value =
                heldQuantity
                        .multiply(purity)
                        .multiply(spotPerTroyOunce)
                        .divide(unit.perTroyOunce(), minor, RoundingMode.HALF_EVEN);
        return Money.of(value, currency());
    }

    // ------------------------------------------------------------------------- vehicle (#151)

    public Optional<Integer> modelYear() {
        return Optional.ofNullable(modelYear);
    }

    public Optional<String> vehicleMake() {
        return Optional.ofNullable(vehicleMake);
    }

    public Optional<String> vehicleModel() {
        return Optional.ofNullable(vehicleModel);
    }

    public Optional<String> vehicleTrim() {
        return Optional.ofNullable(vehicleTrim);
    }

    /** The last {@link #VIN_SHOWN} characters of the saved VIN: all that ever leaves the server. */
    public Optional<String> vinEnding() {
        return Optional.ofNullable(vehicleVin).map(vin -> vin.substring(vin.length() - VIN_SHOWN));
    }

    public Optional<BigDecimal> purchasePrice() {
        return Optional.ofNullable(purchasePrice);
    }

    public Optional<LocalDate> purchaseDate() {
        return Optional.ofNullable(purchaseDate);
    }

    /** What the household said; empty when it did not say. */
    public Optional<Boolean> boughtNew() {
        return Optional.ofNullable(boughtNew);
    }

    public Optional<BigDecimal> estimateRate() {
        return Optional.ofNullable(estimateRate);
    }

    public Optional<EstimateStart> estimateFrom() {
        return Optional.ofNullable(estimateFrom);
    }

    public Optional<BigDecimal> estimateStartValue() {
        return Optional.ofNullable(estimateStartValue);
    }

    public Optional<LocalDate> estimateStartDate() {
        return Optional.ofNullable(estimateStartDate);
    }

    /**
     * What the vehicle is. Blank text is none.
     *
     * @throws IllegalArgumentException for anything that is not a vehicle, a model year outside
     *     1900–2100, or text over {@link #VEHICLE_TEXT_MAX_LENGTH}
     */
    public void describeVehicle(Integer year, String make, String model, String trim) {
        requireVehicle();
        if (year != null && (year < 1900 || year > 2100)) {
            throw new IllegalArgumentException("a model year is from 1900 to 2100");
        }
        this.modelYear = year;
        this.vehicleMake = vehicleText(make, "make");
        this.vehicleModel = vehicleText(model, "model");
        this.vehicleTrim = vehicleText(trim, "trim");
    }

    /**
     * Saves the VIN, or forgets it with {@code null}.
     *
     * @throws IllegalArgumentException for anything that is not a vehicle or not a VIN
     */
    public void identify(String vin) {
        requireVehicle();
        if (vin != null && !isVin(vin)) {
            throw new IllegalArgumentException("a VIN is 17 letters and digits, without I, O or Q");
        }
        this.vehicleVin = vin;
    }

    /**
     * What was paid for the vehicle and when; {@code null}s clear them.
     *
     * @throws IllegalArgumentException for anything that is not a vehicle, or a negative price
     */
    public void purchased(BigDecimal price, LocalDate on, Boolean bought) {
        requireVehicle();
        if (price != null && price.signum() < 0) {
            throw new IllegalArgumentException("a purchase price cannot be negative");
        }
        this.purchasePrice = price;
        this.purchaseDate = on;
        this.boughtNew = bought;
    }

    /**
     * Keeps the value on the depreciation curve from this start. The caller writes the curve's
     * points.
     *
     * @throws IllegalArgumentException for anything that is not a vehicle, an unknown purchase, or
     *     a curve {@link VehicleDepreciation} refuses
     */
    public void depreciate(
            BigDecimal ratePercent,
            EstimateStart from,
            BigDecimal startValue,
            LocalDate startDate) {
        requireVehicle();
        if (purchasePrice == null || purchaseDate == null) {
            throw new IllegalArgumentException("an estimate needs what was paid and when");
        }
        Objects.requireNonNull(from, "from");
        new VehicleDepreciation(
                Money.of(startValue, currency()), startDate, ratePercent, false, false);
        this.estimate = AssetEstimate.DEPRECIATION;
        this.estimateRate = ratePercent;
        this.estimateFrom = from;
        this.estimateStartValue = startValue;
        this.estimateStartDate = startDate;
    }

    /** Remembers the yearly rate on its own, so a later turn-on starts from it. */
    public void rememberRate(BigDecimal ratePercent) {
        requireVehicle();
        if (ratePercent != null && !VehicleDepreciation.isRateAllowed(ratePercent)) {
            throw new IllegalArgumentException("a yearly rate is from 5 to 40 percent");
        }
        this.estimateRate = ratePercent;
    }

    /** The curve the value follows, while a depreciation estimate is on. */
    public Optional<VehicleDepreciation> depreciation() {
        if (estimate != AssetEstimate.DEPRECIATION) {
            return Optional.empty();
        }
        return Optional.of(
                new VehicleDepreciation(
                        Money.of(estimateStartValue, currency()),
                        estimateStartDate,
                        estimateRate,
                        estimateFrom == EstimateStart.PURCHASE
                                && VehicleDepreciation.boughtNew(
                                        boughtNew, modelYear, purchaseDate),
                        estimateFrom == EstimateStart.PURCHASE));
    }

    private void requireVehicle() {
        if (kind != AssetKind.VEHICLE) {
            throw new IllegalArgumentException("only a vehicle has vehicle details");
        }
    }

    private static String vehicleText(String text, String what) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String trimmed = text.strip();
        // Counted as the database counts, by code point.
        if (trimmed.codePointCount(0, trimmed.length()) > VEHICLE_TEXT_MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "a " + what + " is at most " + VEHICLE_TEXT_MAX_LENGTH + " characters");
        }
        return trimmed;
    }

    /** Ids only: a name says what is in the house. */
    @Override
    public String toString() {
        return "Asset[id=" + id + ", kind=" + kind + ", version=" + version + "]";
    }
}
