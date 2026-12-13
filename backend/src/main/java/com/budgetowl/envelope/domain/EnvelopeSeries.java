package com.budgetowl.envelope.domain;

import com.budgetowl.common.HouseholdOwned;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * An envelope that repeats every month (ADR-0051): what each month's copy is made from.
 *
 * <p>A copy is an ordinary {@link Envelope} with this series' id. Months are copied in when they
 * are looked at or planned, never into a month at or before {@link #filledThrough()}: a month there
 * without a copy had it deleted on purpose.
 */
@Entity
@Table(name = "envelope_series")
public class EnvelopeSeries implements HouseholdOwned {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "category_id")
    private UUID categoryId;

    @Column(name = "amount", nullable = false)
    private BigDecimal amount;

    @Column(name = "first_period", nullable = false, updatable = false)
    private LocalDate firstPeriod;

    @Column(name = "last_period")
    private LocalDate lastPeriod;

    @Column(name = "filled_through", nullable = false)
    private LocalDate filledThrough;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /** For Hibernate and the factory. Does nothing and cannot throw. */
    protected EnvelopeSeries() {
        // Hibernate, and from().
    }

    /**
     * A repeat of {@code envelope} from its own month on.
     *
     * @param filledThrough the latest month that already has what it needs: the envelope's own
     *     month, or last month when that is later, so a repeat never writes into a past month
     */
    public static EnvelopeSeries from(Envelope envelope, YearMonth filledThrough) {
        Objects.requireNonNull(envelope, "envelope");
        EnvelopeSeries series = new EnvelopeSeries();
        series.householdId = envelope.householdId();
        series.name = envelope.name();
        series.categoryId = envelope.categoryId().orElse(null);
        series.amount = envelope.amount();
        series.firstPeriod = envelope.period().atDay(1);
        YearMonth through =
                filledThrough.isAfter(envelope.period()) ? filledThrough : envelope.period();
        series.filledThrough = through.atDay(1);
        return series;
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

    public BigDecimal amount() {
        return amount;
    }

    public Optional<UUID> categoryId() {
        return Optional.ofNullable(categoryId);
    }

    public YearMonth firstPeriod() {
        return YearMonth.from(firstPeriod);
    }

    /** The last month it repeats into, or empty while it goes on. */
    public Optional<YearMonth> lastPeriod() {
        return Optional.ofNullable(lastPeriod).map(YearMonth::from);
    }

    public long version() {
        return version;
    }

    /** Later months take this name. Checked by the copy it came from, which was renamed first. */
    public void rename(String newName) {
        this.name = Objects.requireNonNull(newName, "name");
    }

    /** Later months set this aside. Checked by the copy it came from. */
    public void setAmount(BigDecimal newAmount) {
        this.amount = Objects.requireNonNull(newAmount, "amount");
    }

    public void fileUnder(UUID newCategoryId) {
        this.categoryId = newCategoryId;
    }

    /** The repeat's last month is the one before {@code from}. */
    public void stopFrom(YearMonth from) {
        this.lastPeriod = from.minusMonths(1).atDay(1);
    }

    /** Redacted: the name is the household's. */
    @Override
    public String toString() {
        return "EnvelopeSeries[id=" + id + "]";
    }
}
