package com.budgetowl.asset.domain;

import com.budgetowl.common.HouseholdOwned;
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
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * What an investment holds of one ticker, or its one cash line (V74, docs/features/assets.md
 * "Investments"). The quantity is the current total of its {@link InvestmentEntry entries}, kept in
 * step by the service, as a metal holding's is.
 *
 * <p>The ticker is fixed: a different ticker is a different position.
 */
@Entity
@Table(name = "investment_positions")
public class InvestmentPosition implements HouseholdOwned {

    /** Letters, digits, a dot and a dash, 1–15 characters: nothing that could change a URL. */
    public static final Pattern SYMBOL = Pattern.compile("^[A-Z0-9][A-Z0-9.\\-]{0,14}$");

    public static final int NAME_MAX_LENGTH = 100;

    /** Eight decimals: fractional shares. */
    public static final int QUANTITY_SCALE = 8;

    /** Below the {@code quantity < 1000000000} CHECK. */
    public static final BigDecimal MAXIMUM_QUANTITY = new BigDecimal("1000000000");

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "asset_id", nullable = false, updatable = false)
    private UUID assetId;

    @Column(name = "symbol", updatable = false)
    private String symbol;

    @Column(name = "name")
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "security_type", nullable = false)
    private SecurityType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false)
    private InvestmentSource source = InvestmentSource.MANUAL;

    @Column(name = "quantity", nullable = false)
    private BigDecimal quantity = BigDecimal.ZERO.setScale(QUANTITY_SCALE);

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected InvestmentPosition() {
        // Hibernate, and the factories.
    }

    /**
     * A ticker's position, holding nothing until its first entry.
     *
     * @param symbol already {@link #normalise normalised}
     * @throws IllegalArgumentException for a ticker that does not match {@link #SYMBOL}, or the
     *     cash type
     */
    public static InvestmentPosition of(Asset investment, String symbol, SecurityType type) {
        Objects.requireNonNull(type, "type");
        if (type == SecurityType.CASH) {
            throw new IllegalArgumentException("cash has no ticker");
        }
        if (symbol == null || !SYMBOL.matcher(symbol).matches()) {
            throw new IllegalArgumentException("a ticker is 1-15 letters, digits, dots or dashes");
        }
        InvestmentPosition position = create(investment, type);
        position.symbol = symbol;
        return position;
    }

    /** The investment's cash line. */
    public static InvestmentPosition cash(Asset investment) {
        return create(investment, SecurityType.CASH);
    }

    private static InvestmentPosition create(Asset investment, SecurityType type) {
        Objects.requireNonNull(investment, "investment");
        if (investment.kind() != AssetKind.INVESTMENT) {
            throw new IllegalArgumentException("only an investment holds positions");
        }
        InvestmentPosition position = new InvestmentPosition();
        position.householdId = investment.householdId();
        position.assetId = Objects.requireNonNull(investment.id(), "a saved investment");
        position.type = type;
        return position;
    }

    /**
     * A ticker as a household or a bank writes it, made comparable: trimmed and upper-cased. It is
     * then checked against {@link #SYMBOL} as it is, never cut or cleaned into something else.
     */
    public static Optional<String> normalise(String text) {
        if (text == null) {
            return Optional.empty();
        }
        String upper = text.strip().toUpperCase(Locale.ROOT);
        return SYMBOL.matcher(upper).matches() ? Optional.of(upper) : Optional.empty();
    }

    public UUID id() {
        return id;
    }

    @Override
    public UUID householdId() {
        return householdId;
    }

    public UUID assetId() {
        return assetId;
    }

    /** Empty for the cash line. */
    public Optional<String> symbol() {
        return Optional.ofNullable(symbol);
    }

    public Optional<String> name() {
        return Optional.ofNullable(name);
    }

    public SecurityType type() {
        return type;
    }

    public boolean isCash() {
        return type == SecurityType.CASH;
    }

    public InvestmentSource source() {
        return source;
    }

    public BigDecimal quantity() {
        return quantity;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public long version() {
        return version;
    }

    /**
     * A name cut to fit: stripped, at most {@link #NAME_MAX_LENGTH} code points, never splitting
     * one. {@code null} or blank gives {@code null}. For names from outside, such as a bank's.
     */
    public static String fittedName(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        String trimmed = name.strip();
        if (trimmed.codePointCount(0, trimmed.length()) <= NAME_MAX_LENGTH) {
            return trimmed;
        }
        String cut = trimmed.substring(0, trimmed.offsetByCodePoints(0, NAME_MAX_LENGTH)).strip();
        return cut.isEmpty() ? null : cut;
    }

    /** {@code null} or blank removes the name. */
    public void rename(String newName) {
        if (newName == null || newName.isBlank()) {
            this.name = null;
            return;
        }
        String trimmed = newName.strip();
        // Characters as the database counts them (code points), not UTF-16 units: an emoji is one.
        if (trimmed.codePointCount(0, trimmed.length()) > NAME_MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "a name is at most " + NAME_MAX_LENGTH + " characters");
        }
        this.name = trimmed;
    }

    /**
     * @throws IllegalArgumentException to or from cash: the cash line is its own position
     */
    public void retype(SecurityType newType) {
        Objects.requireNonNull(newType, "type");
        if (newType == SecurityType.CASH != isCash()) {
            throw new IllegalArgumentException("the cash line is its own position");
        }
        this.type = newType;
    }

    /** A bank sync has set its quantity, so the household can see where it came from. */
    public void fromBank() {
        this.source = InvestmentSource.BANK;
    }

    /**
     * Keeps the quantity in step with the sum of the entries. Zero is allowed: a position can be
     * sold down to nothing and keep its history.
     */
    public void followEntries(BigDecimal total, Instant now) {
        if (total == null
                || total.signum() < 0
                || total.compareTo(MAXIMUM_QUANTITY) >= 0
                || total.stripTrailingZeros().scale() > QUANTITY_SCALE) {
            throw new IllegalArgumentException(
                    "a quantity is zero or more, with at most 8 decimals");
        }
        this.quantity = total.setScale(QUANTITY_SCALE, RoundingMode.UNNECESSARY);
        // Strictly later, so a stopped clock still dirties the row (docs/memory/gotchas.md).
        Instant floor = updatedAt == null ? now : updatedAt.plus(1, ChronoUnit.MICROS);
        this.updatedAt = now.isAfter(floor) ? now : floor;
    }

    /** Ids only: a ticker says what is held. */
    @Override
    public String toString() {
        return "InvestmentPosition[id=" + id + ", assetId=" + assetId + "]";
    }
}
