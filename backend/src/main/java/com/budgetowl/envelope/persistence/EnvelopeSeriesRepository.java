package com.budgetowl.envelope.persistence;

import com.budgetowl.envelope.domain.EnvelopeSeries;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Repeating envelopes (ADR-0051). Every method takes a {@code householdId} or the entity itself.
 *
 * <p>{@link #lockToFill}, {@link #fill} and {@link #filledTo} are one operation, in that order, and
 * {@link #unfilledInto} is the same rule read without writing. A change to one is a change to the
 * other: {@code EnvelopeRepeatIT} holds them together.
 */
public interface EnvelopeSeriesRepository extends Repository<EnvelopeSeries, UUID> {

    EnvelopeSeries saveAndFlush(EnvelopeSeries series);

    Optional<EnvelopeSeries> findByIdAndHouseholdId(UUID id, UUID householdId);

    /**
     * The series, held for the rest of the transaction: a fill takes the same lock, so a change to
     * later months and a fill of them queue, and neither works from the other's half-made picture.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from EnvelopeSeries s where s.id = :id and s.householdId = :householdId")
    Optional<EnvelopeSeries> lock(@Param("id") UUID id, @Param("householdId") UUID householdId);

    List<EnvelopeSeries> findAllByHouseholdIdAndIdIn(UUID householdId, Collection<UUID> ids);

    /**
     * The household's row, held for the rest of the transaction, so two requests starting a repeat
     * count and insert one after the other. {@code FOR NO KEY UPDATE}, not {@code FOR UPDATE}: a
     * fill inserting envelopes takes a key-share lock on this row, and must not wait on it.
     */
    @Query(
            value = "select h.id from households h where h.id = :householdId for no key update",
            nativeQuery = true)
    UUID lockHousehold(@Param("householdId") UUID householdId);

    /**
     * How many still copy into {@code currentMonth} or a later one, for the cap: one stopped from a
     * later month goes on filling until then, so it counts until then.
     */
    @Query(
            """
            select count(s) from EnvelopeSeries s
            where s.householdId = :householdId
              and (s.lastPeriod is null or s.lastPeriod >= :currentMonth)
            """)
    long countRepeating(
            @Param("householdId") UUID householdId, @Param("currentMonth") LocalDate currentMonth);

    /**
     * The series that still have months to copy up to {@code through}, held in id order so two
     * fills of one household queue rather than deadlock. A series a concurrent fill has just
     * advanced is re-checked after the wait and left out.
     */
    @Query(
            value =
                    """
                    select s.id from envelope_series s
                    where s.household_id = :householdId
                      and s.filled_through < :through
                    order by s.id
                    for update
                    """,
            nativeQuery = true)
    List<UUID> lockToFill(
            @Param("householdId") UUID householdId, @Param("through") LocalDate through);

    /**
     * Copies each of these series into every month after its {@code filled_through} up to {@code
     * through} and no later than its last month. A month that already has the copy, or an envelope
     * of the same name, is left as it is ({@code ON CONFLICT DO NOTHING}: the series index or the
     * name index).
     */
    @Modifying
    @Query(
            value =
                    """
                    insert into envelopes
                        (id, household_id, name, category_id, period, amount, series_id)
                    select gen_random_uuid(), s.household_id, s.name, s.category_id,
                           cast(m.month as date), s.amount, s.id
                    from envelope_series s
                    cross join lateral generate_series(
                        cast(s.filled_through + interval '1 month' as timestamp),
                        cast(least(cast(:through as date),
                                   coalesce(s.last_period, cast(:through as date))) as timestamp),
                        interval '1 month') as m(month)
                    where s.household_id = :householdId
                      and s.id in (:seriesIds)
                    order by s.id, m.month
                    on conflict do nothing
                    """,
            nativeQuery = true)
    int fill(
            @Param("householdId") UUID householdId,
            @Param("seriesIds") Collection<UUID> seriesIds,
            @Param("through") LocalDate through);

    @Modifying
    @Query(
            value =
                    """
                    update envelope_series set filled_through = :through
                    where household_id = :householdId
                      and id in (:seriesIds)
                      and filled_through < :through
                    """,
            nativeQuery = true)
    int filledTo(
            @Param("householdId") UUID householdId,
            @Param("seriesIds") Collection<UUID> seriesIds,
            @Param("through") LocalDate through);

    /**
     * The series {@link #fill} would copy into {@code period} and has not: what a month counts
     * before it has been filled, read without writing.
     */
    @Query(
            """
            select s from EnvelopeSeries s
            where s.householdId = :householdId
              and s.filledThrough < :period
              and s.firstPeriod <= :period
              and (s.lastPeriod is null or s.lastPeriod >= :period)
              and not exists (
                  select 1 from Envelope e
                  where e.householdId = s.householdId
                    and e.period = :period
                    and (e.seriesId = s.id or lower(e.name) = lower(s.name)))
            order by lower(s.name) asc, s.id asc
            """)
    List<EnvelopeSeries> unfilledInto(
            @Param("householdId") UUID householdId, @Param("period") LocalDate period);

    /** Repeats that have not begun by {@code period} and will: why a month before them is empty. */
    @Query(
            """
            select s from EnvelopeSeries s
            where s.householdId = :householdId
              and s.firstPeriod > :period
              and (s.lastPeriod is null or s.lastPeriod >= s.firstPeriod)
            order by s.firstPeriod asc, lower(s.name) asc, s.id asc
            """)
    List<EnvelopeSeries> startingAfter(
            @Param("householdId") UUID householdId, @Param("period") LocalDate period);
}
