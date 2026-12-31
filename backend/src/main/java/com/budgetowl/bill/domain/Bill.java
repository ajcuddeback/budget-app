package com.budgetowl.bill.domain;

import com.budgetowl.common.HouseholdOwned;
import com.budgetowl.common.Money;
import com.budgetowl.common.PayUrls;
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
 * A named obligation that recurs.
 *
 * <p><b>A plan, never a transaction</b> (ADR-0025). Nothing here writes a ledger row: marking a
 * bill paid records what the household says happened, and only a real transaction is ever an
 * expense. This app is not the authority on whether money moved.
 *
 * <p><b>It stores no occurrences either</b> (ADR-0032). {@link #recurrence()} projects them on
 * demand, so there is no job, no clock in the write path, and nothing that decays while an instance
 * is switched off. Editing the amount or the due day instantly corrects every future period,
 * because nothing was written down to contradict it.
 */
@Entity
@Table(name = "bills")
public class Bill implements HouseholdOwned {

    public static final int NAME_MAX_LENGTH = 60;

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

    @Column(name = "expected_amount", nullable = false)
    private BigDecimal expectedAmount;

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

    @Column(name = "amount_varies", nullable = false)
    private boolean amountVaries;

    @Column(name = "tolerance")
    private BigDecimal tolerance;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "start_date")
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "paid_from_account_id")
    private UUID paidFromAccountId;

    @Column(name = "pay_url")
    private String payUrl;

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
    protected Bill() {
        // Hibernate, and of().
    }

    public static Bill of(
            Household household,
            String name,
            Money expectedAmount,
            Recurrence recurrence,
            Currency baseCurrency) {
        Objects.requireNonNull(household, "household");
        Bill bill = new Bill();
        bill.householdId = household.id();
        bill.rename(name);
        bill.expect(expectedAmount, baseCurrency);
        bill.rescheduleTo(recurrence);
        return bill;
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

    public Optional<UUID> categoryId() {
        return Optional.ofNullable(categoryId);
    }

    /**
     * What is budgeted, with no currency attached — the household's base currency denominates it.
     */
    public BigDecimal expectedAmount() {
        return expectedAmount;
    }

    /** The schedule, as the value object that knows how to project it. */
    public Recurrence recurrence() {
        return new Recurrence(
                schedule,
                dayOfMonth,
                scheduleMonth,
                dayOfWeek == null ? null : DayOfWeek.of(dayOfWeek),
                anchorDate,
                everyMonths);
    }

    /** The first day an occurrence can fall on; empty when the bill has always applied. */
    public Optional<LocalDate> startDate() {
        return Optional.ofNullable(startDate);
    }

    /**
     * The last day an occurrence can fall on (#85); empty when the bill goes on. Not retiring: the
     * bill stays active and keeps every occurrence on or before it.
     */
    public Optional<LocalDate> endDate() {
        return Optional.ofNullable(endDate);
    }

    /**
     * Whether the end date has gone by {@code today}: the bill reads as ended. Derived, never
     * stored, as overdue is (ADR-0032).
     */
    public boolean endedBy(LocalDate today) {
        return endDate != null && endDate.isBefore(today);
    }

    /** The account Mark paid preselects; empty when none is set. */
    public Optional<UUID> paidFromAccountId() {
        return Optional.ofNullable(paidFromAccountId);
    }

    /**
     * @param accountId an account the service has resolved in this household, or null
     */
    public void paidFrom(UUID accountId) {
        this.paidFromAccountId = accountId;
    }

    /** Where it is paid, a web address; empty when none is set. Never fetched. */
    public Optional<String> payUrl() {
        return Optional.ofNullable(payUrl);
    }

    /**
     * @param url null for none
     * @throws IllegalArgumentException for an address {@link PayUrls} refuses: the edge checks
     *     first, and this is the control
     */
    public void payAt(String url) {
        if (url != null && !PayUrls.isAcceptable(url)) {
            throw new IllegalArgumentException("not an address a bill may be paid at");
        }
        this.payUrl = url;
    }

    /**
     * The dates the schedule puts in {@code period}, none of them before the start date or after
     * the end date.
     */
    public List<LocalDate> datesIn(YearMonth period) {
        return datesIn(recurrence(), startDate, endDate, period);
    }

    /**
     * The dates {@code recurrence} puts in {@code period} on or after {@code startDate} and on or
     * before {@code endDate}.
     *
     * @param startDate null when there is none
     * @param endDate null when there is none
     */
    public static List<LocalDate> datesIn(
            Recurrence recurrence, LocalDate startDate, LocalDate endDate, YearMonth period) {
        if (recurrence.kind() == ScheduleKind.ONE_TIME) {
            // Its date is its own start and end (#104): neither date ever hides it.
            return recurrence.datesIn(period);
        }
        return recurrence.datesIn(period).stream()
                .filter(date -> startDate == null || !date.isBefore(startDate))
                .filter(date -> endDate == null || !date.isAfter(endDate))
                .toList();
    }

    /**
     * Sets the start date. A fortnightly bill's anchor is its first payment, and one every few
     * months its first due date (#210), so its start is never before it: the later of {@code
     * newStartDate} and the anchor.
     *
     * @param newStartDate null for none
     */
    public void startOn(LocalDate newStartDate) {
        LocalDate start = schedule == ScheduleKind.ONE_TIME ? null : newStartDate;
        if (firstDateIsStart() && (start == null || start.isBefore(anchorDate))) {
            start = anchorDate;
        }
        this.startDate = start;
    }

    /**
     * Whether the schedule's own first date is where the bill starts: a fortnightly bill's first
     * payment, and the first due date of one every few months (#210).
     */
    public boolean firstDateIsStart() {
        return schedule == ScheduleKind.FORTNIGHTLY || schedule == ScheduleKind.EVERY_N_MONTHS;
    }

    /**
     * Sets the end date (#85). A one-time bill's date is its own end, so it takes none.
     *
     * @param newEndDate null for none
     * @throws IllegalArgumentException for an end before the start: the service checks first and
     *     says which field, and this is the control
     */
    public void endOn(LocalDate newEndDate) {
        LocalDate end = schedule == ScheduleKind.ONE_TIME ? null : newEndDate;
        if (end != null && startDate != null && end.isBefore(startDate)) {
            throw new IllegalArgumentException("a bill cannot end before it starts");
        }
        this.endDate = end;
    }

    public boolean amountVaries() {
        return amountVaries;
    }

    /** How far from the expected amount is unremarkable. Present only when the amount varies. */
    public Optional<BigDecimal> tolerance() {
        return Optional.ofNullable(tolerance);
    }

    public boolean isActive() {
        return active;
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
                    "a bill name must be 1–" + NAME_MAX_LENGTH + " characters");
        }
        this.name = trimmed;
    }

    public void fileUnder(UUID newCategoryId) {
        this.categoryId = newCategoryId;
    }

    /**
     * @throws IllegalArgumentException if negative, or not in the household's base currency. Zero
     *     is allowed: a bill that is currently nothing is still a bill you want listed
     */
    public void expect(Money amount, Currency baseCurrency) {
        Objects.requireNonNull(amount, "expectedAmount");
        if (!amount.currency().equals(baseCurrency)) {
            throw new IllegalArgumentException(
                    "a bill is denominated in the household's base currency");
        }
        if (amount.isNegative()) {
            throw new IllegalArgumentException("a bill amount cannot be negative");
        }
        this.expectedAmount = amount.amount();
    }

    /** Replaces the schedule wholesale: the parameters only make sense together. */
    public void rescheduleTo(Recurrence recurrence) {
        Objects.requireNonNull(recurrence, "recurrence");
        this.schedule = recurrence.kind();
        this.dayOfMonth = recurrence.dayOfMonth();
        this.scheduleMonth = recurrence.month();
        this.dayOfWeek = recurrence.dayOfWeek() == null ? null : recurrence.dayOfWeek().getValue();
        this.anchorDate = recurrence.anchorDate();
        this.everyMonths = recurrence.everyMonths();
    }

    /**
     * @param tolerance required when the amount varies, and refused when it does not — a tolerance
     *     on a fixed bill is a number nothing would ever read
     */
    public void variesBy(boolean varies, BigDecimal newTolerance) {
        if (varies) {
            if (newTolerance == null || newTolerance.signum() < 0) {
                throw new IllegalArgumentException(
                        "a bill whose amount varies needs a tolerance of zero or more");
            }
        } else if (newTolerance != null) {
            throw new IllegalArgumentException("a bill with a fixed amount has no tolerance");
        }
        this.amountVaries = varies;
        this.tolerance = newTolerance;
    }

    /**
     * Marks the bill changed, so its version moves although only its terms rows were written (a
     * change scheduled from a future date leaves the mirrored columns as they are). Strictly later
     * than before by the microsecond PostgreSQL stores, so the row is dirty even under a coarse
     * clock; {@code @UpdateTimestamp} then writes the real time.
     */
    public void touch() {
        this.updatedAt = updatedAt == null ? Instant.EPOCH : updatedAt.plus(1, ChronoUnit.MICROS);
    }

    /** Retires the bill: it stops projecting occurrences and leaves the ones already recorded. */
    public void deactivate() {
        this.active = false;
    }

    public void activate() {
        this.active = true;
    }
}
