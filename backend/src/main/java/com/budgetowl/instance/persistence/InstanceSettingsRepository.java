package com.budgetowl.instance.persistence;

import com.budgetowl.instance.domain.InstanceSettings;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** The one row of {@link InstanceSettings}, created by migration {@code V6}. */
public interface InstanceSettingsRepository extends Repository<InstanceSettings, Short> {

    /**
     * Writes the row and flushes, so {@code @Version} and {@code updated_at} are the post-write
     * values by the time a caller builds a response from the returned instance.
     *
     * <p>Not {@code save}, deliberately, and this is the one row where it matters most. A plain
     * {@code save} on a managed entity defers the version increment to commit, which is after the
     * response has been assembled — so the admin console would be handed back the version it
     * already had, and its next {@code PATCH} would be refused as stale. V16 added the version
     * column for the read-modify-write loop that console performs; returning a stale one makes the
     * control useless in the only flow it was added for. {@code AccountService} documents the same
     * trap.
     *
     * <p>Flushing early also means a write the database rejects throws <em>here</em>, before the
     * audit line is logged, rather than at commit afterwards.
     */
    InstanceSettings saveAndFlush(InstanceSettings settings);

    @Query("select s from InstanceSettings s where s.id = 1")
    Optional<InstanceSettings> findCurrent();

    /**
     * The row, locked {@code FOR UPDATE}, for the administrator's change: a calendar link being
     * made at the same moment waits for it (ADR-0075).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from InstanceSettings s where s.id = 1")
    Optional<InstanceSettings> findCurrentForUpdate();

    /** The row, locked {@code FOR SHARE}: making a calendar link reads the switch this way. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select s from InstanceSettings s where s.id = 1")
    Optional<InstanceSettings> findCurrentForShare();

    /** The live metal prices switch, read on its own by the background check (ADR-0050). */
    @Query("select s.metalPricesEnabled from InstanceSettings s where s.id = 1")
    Optional<Boolean> findMetalPricesEnabled();

    /** The investment prices switch, read on its own by the background check (ADR-0071). */
    @Query("select s.securityPricesEnabled from InstanceSettings s where s.id = 1")
    Optional<Boolean> findSecurityPricesEnabled();

    /** The house price index switch, read on its own by the background check (ADR-0072). */
    @Query("select s.housePriceIndexEnabled from InstanceSettings s where s.id = 1")
    Optional<Boolean> findHousePriceIndexEnabled();

    /** The VIN lookup switch, read on its own before a decode (ADR-0073). */
    @Query("select s.vinLookupEnabled from InstanceSettings s where s.id = 1")
    Optional<Boolean> findVinLookupEnabled();

    /** The bank connections switch, read before anything talks to the bank (ADR-0077). */
    @Query("select s.bankConnectionsEnabled from InstanceSettings s where s.id = 1")
    Optional<Boolean> findBankConnectionsEnabled();

    /** The calendar links switch, read on every feed fetch (ADR-0075). */
    @Query("select s.calendarFeedsEnabled from InstanceSettings s where s.id = 1")
    Optional<Boolean> findCalendarFeedsEnabled();

    /**
     * Claims first-run setup, once, for the whole life of the instance.
     *
     * <p>This is the database-level means the threat model asks for against <em>"an attacker finds
     * an internet-facing fresh-looking instance and POSTs {@code /api/setup/first-user} to become
     * its administrator"</em>. Reading "are there any users yet?" and then inserting cannot be safe
     * however carefully it is written: between the read and the insert, a second caller can do the
     * same.
     *
     * <p>A conditional UPDATE of a single row cannot race. The second caller blocks on the row
     * lock; when the first commits, PostgreSQL re-evaluates {@code setup_completed_at is null}
     * against the newly committed tuple, matches nothing, and returns 0. Call this <em>first</em>,
     * in the same transaction as the insert, and treat 0 as "setup is already done" — do not create
     * a user, a household or a session.
     *
     * <p>Two further schema-level backstops make a second administrator impossible even if a future
     * caller forgets this method: {@code uq_households_singleton} permits one household ever, and
     * {@code uq_users_single_instance_admin} permits one instance administrator ever.
     *
     * <p><b>{@code clearAutomatically}.</b> This is a bulk JPQL update: it goes straight to the
     * database and the persistence context never hears about it. An {@link InstanceSettings} loaded
     * earlier in the same transaction would keep a snapshot saying {@code setupCompletedAt = null},
     * and any later dirty-check flush of that instance would write the null back — re-opening
     * {@code POST /api/setup/first-user} to whoever finds the instance next. The javadoc above
     * tells callers to take this claim first, in the transaction that does the insert, which is
     * exactly the ordering that would set that trap. A caller that needs to write settings
     * afterwards must re-read them; {@code save()} on the instance it held before the claim would
     * merge the pre-claim snapshot back over the row.
     *
     * @return 1 for the single caller that won, 0 for everyone else
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
            """
            update InstanceSettings s
               set s.setupCompletedAt = :completedAt
             where s.id = 1
               and s.setupCompletedAt is null
            """)
    int claimFirstUserSetup(@Param("completedAt") Instant completedAt);
}
