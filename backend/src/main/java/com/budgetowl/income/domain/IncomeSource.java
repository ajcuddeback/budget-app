package com.budgetowl.income.domain;

import com.budgetowl.common.HouseholdOwned;
import com.budgetowl.common.Money;
import com.budgetowl.common.schedule.Recurrence;
import com.budgetowl.common.schedule.ScheduleKind;
import com.budgetowl.household.domain.Household;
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
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.Currency;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

/**
 * Money arriving on a schedule.
 *
 * <p><b>It projects paychecks</b> (ADR-0044): one per date its schedule implies, within its start
 * date and, once retired, its end date. What each pays is its {@link IncomeTerms} in effect on the
 * date, and a paycheck marked received counts what arrived instead. A fortnightly wage is worth
 * more in a three-payday month, and that is not a rounding error to be smoothed away.
 *
 * <p>{@code amount} is the plan paycheck under the latest terms, kept for a client that reads
 * nothing else. Nothing here computes a period from it.
 */
@Entity
@Table(name = "income_sources")
public class IncomeSource implements HouseholdOwned {

    public static final int NAME_MAX_LENGTH = 60;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "household_id", nullable = false, updatable = false)
    private UUID householdId;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "amount", nullable = false)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "schedule", nullable = false)
    private ScheduleKind schedule;

    /**
     * {@code smallint} in the database, {@code Integer} here.
     *
     * <p>The JDBC type is spelled out because Hibernate's schema validation compares them and
     * refuses a mismatch at start-up — which is the right behaviour and caught this. A day of the
     * month does not need four bytes, and the alternative (a {@code Short} field) would push the
     * narrower type through {@code Recurrence} and every caller for no gain.
     */
    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "day_of_month")
    private Integer dayOfMonth;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "schedule_month")
    private Integer scheduleMonth;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "day_of_week")
    private Integer dayOfWeek;

    @Column(name = "anchor_date")
    private LocalDate anchorDate;

    /** 2–11 for {@code EVERY_N_MONTHS}, null otherwise ({@code V102}, #210). */
    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "every_months")
    private Integer everyMonths;

    @Column(name = "account_id")
    private UUID accountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_of_truth", nullable = false)
    private SourceOfTruth sourceOfTruth = SourceOfTruth.MANUAL_ESTIMATE;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "start_date")
    private LocalDate startDate;

    /** Null on a retired source means it counts in no period. */
    @Column(name = "end_date")
    private LocalDate endDate;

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
    protected IncomeSource() {
        // Hibernate, and of().
    }

    public static IncomeSource of(
            Household household,
            String name,
            Money amount,
            Recurrence recurrence,
            Currency baseCurrency) {
        Objects.requireNonNull(household, "household");
        IncomeSource source = new IncomeSource();
        source.householdId = household.id();
        source.rename(name);
        source.expect(amount, baseCurrency);
        source.rescheduleTo(recurrence);
        return source;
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

    public Recurrence recurrence() {
        return new Recurrence(
                schedule,
                dayOfMonth,
                scheduleMonth,
                dayOfWeek == null ? null : DayOfWeek.of(dayOfWeek),
                anchorDate,
                everyMonths);
    }

    /** Which account it lands in. Optional: a household may track income it cannot attribute. */
    public Optional<UUID> accountId() {
        return Optional.ofNullable(accountId);
    }

    public SourceOfTruth sourceOfTruth() {
        return sourceOfTruth;
    }

    public boolean isActive() {
        return active;
    }

    /** The first day a paycheck can fall on; empty when it has always been paid. */
    public Optional<LocalDate> startDate() {
        return Optional.ofNullable(startDate);
    }

    /** The last day a paycheck of a retired source can fall on. */
    public Optional<LocalDate> endDate() {
        return Optional.ofNullable(endDate);
    }

    private boolean ignoresStart() {
        return schedule == ScheduleKind.ONE_TIME;
    }

    /**
     * The paychecks the schedule puts in {@code period}, within the start and end dates. A source
     * retired with no end date projects none.
     */
    public List<LocalDate> payDatesIn(YearMonth period) {
        if (!active && endDate == null) {
            return List.of();
        }
        return recurrence().datesIn(period).stream()
                .filter(date -> ignoresStart() || startDate == null || !date.isBefore(startDate))
                .filter(date -> endDate == null || !date.isAfter(endDate))
                .toList();
    }

    /**
     * Whether a paycheck may be received on {@code date}: one the schedule puts there, or, for an
     * {@code IRREGULAR} source, which projects nothing by definition, any date within the start and
     * end dates (0.10.2). Receiving it brings that paycheck into being, as recording an irregular
     * bill's payment does (ADR-0032); before, an irregular source could never be received at all.
     */
    public boolean takesReceiptOn(LocalDate date) {
        if (schedule == ScheduleKind.IRREGULAR) {
            if (!active && endDate == null) {
                return false;
            }
            return (startDate == null || !date.isBefore(startDate))
                    && (endDate == null || !date.isAfter(endDate));
        }
        return payDatesIn(YearMonth.from(date)).contains(date);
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
                    "an income source name must be 1–" + NAME_MAX_LENGTH + " characters");
        }
        this.name = trimmed;
    }

    public void expect(Money newAmount, Currency baseCurrency) {
        Objects.requireNonNull(newAmount, "amount");
        if (!newAmount.currency().equals(baseCurrency)) {
            throw new IllegalArgumentException(
                    "income is denominated in the household's base currency");
        }
        if (newAmount.isNegative()) {
            throw new IllegalArgumentException("an income amount cannot be negative");
        }
        this.amount = newAmount.amount();
    }

    public void rescheduleTo(Recurrence recurrence) {
        Objects.requireNonNull(recurrence, "recurrence");
        this.schedule = recurrence.kind();
        this.dayOfMonth = recurrence.dayOfMonth();
        this.scheduleMonth = recurrence.month();
        this.dayOfWeek = recurrence.dayOfWeek() == null ? null : recurrence.dayOfWeek().getValue();
        this.anchorDate = recurrence.anchorDate();
        this.everyMonths = recurrence.everyMonths();
    }

    public void landsIn(UUID newAccountId) {
        this.accountId = newAccountId;
    }

    /**
     * @param newStartDate null for "always paid"
     */
    public void startsOn(LocalDate newStartDate) {
        // A one-time source's date is its own start; keeping another would only contradict it.
        LocalDate start = schedule == ScheduleKind.ONE_TIME ? null : newStartDate;
        requireOrdered(start, endDate);
        this.startDate = start;
    }

    /** Retired: paychecks on or before {@code lastDay} still count. */
    public void retire(LocalDate lastDay) {
        Objects.requireNonNull(lastDay, "endDate");
        requireOrdered(startDate, lastDay);
        this.active = false;
        this.endDate = lastDay;
    }

    /**
     * Marks the source changed, so its version moves although only its terms rows were written.
     * Strictly later than before by the microsecond PostgreSQL stores, so the row is dirty even
     * under a coarse clock; {@code @UpdateTimestamp} then writes the real time.
     */
    public void touch() {
        this.updatedAt = updatedAt == null ? Instant.EPOCH : updatedAt.plus(1, ChronoUnit.MICROS);
    }

    /** Restored: it pays on its schedule again, with no end. */
    public void activate() {
        this.active = true;
        this.endDate = null;
    }

    private static void requireOrdered(LocalDate start, LocalDate end) {
        if (start != null && end != null && end.isBefore(start)) {
            throw new IllegalArgumentException("an end date cannot be before the start date");
        }
    }
}
