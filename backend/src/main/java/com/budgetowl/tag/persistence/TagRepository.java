package com.budgetowl.tag.persistence;

import com.budgetowl.tag.domain.Tag;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Tags and which transactions carry them. Every method takes the household. */
public interface TagRepository extends Repository<Tag, UUID> {

    Tag saveAndFlush(Tag tag);

    void delete(Tag tag);

    Optional<Tag> findByIdAndHouseholdId(UUID id, UUID householdId);

    /**
     * Holds the household's tag list until the transaction ends, so two requests creating tags at
     * once cannot both pass the per-household cap. Only taken when a request creates a tag.
     */
    @Query(
            value =
                    "select 1 from (select pg_advisory_xact_lock(hashtext('tags'),"
                            + " hashtext(cast(:householdId as text)))) held",
            nativeQuery = true)
    int lockTagList(@Param("householdId") UUID householdId);

    long countByHouseholdId(UUID householdId);

    /**
     * The household's tags with these names, compared case-insensitively. PostgreSQL lowers both
     * sides, so the comparison is the unique index's own, never Java's (which lowers a final sigma
     * differently).
     */
    @Query(
            value =
                    """
                    select * from tags
                    where household_id = :householdId
                      and lower(name) in (select lower(n) from unnest(cast(:names as text[])) n)
                    """,
            nativeQuery = true)
    List<Tag> findByNames(@Param("householdId") UUID householdId, @Param("names") String[] names);

    /**
     * Creates the tag unless the household already has one of that name, in any case.
     *
     * <p>Native, because {@code on conflict do nothing} has no JPQL form, and it is what lets two
     * members tagging with the same new name at once both succeed: a caught unique violation would
     * abort the caller's whole database transaction on PostgreSQL.
     */
    @Modifying
    @Query(
            value =
                    """
                    insert into tags (id, household_id, name)
                    values (gen_random_uuid(), :householdId, :name)
                    on conflict (household_id, lower(name)) do nothing
                    """,
            nativeQuery = true)
    void insertIfAbsent(@Param("householdId") UUID householdId, @Param("name") String name);

    @Query(
            value =
                    """
                    select new com.budgetowl.tag.persistence.TagUse(t.id, t.name, count(x.transactionId))
                    from Tag t
                    left join TransactionTag x
                           on x.tagId = t.id and x.householdId = :householdId
                    where t.householdId = :householdId
                    group by t.id, t.name
                    order by lower(t.name), t.id
                    """,
            countQuery = "select count(t) from Tag t where t.householdId = :householdId")
    Page<TagUse> findUses(@Param("householdId") UUID householdId, Pageable pageable);

    @Query(
            "select count(x.transactionId) from TransactionTag x"
                    + " where x.householdId = :householdId and x.tagId = :tagId")
    long countUses(@Param("householdId") UUID householdId, @Param("tagId") UUID tagId);

    /** The tags on each of these transactions, by name. */
    @Query(
            """
            select new com.budgetowl.tag.persistence.TransactionTagName(x.transactionId, t.id, t.name)
            from TransactionTag x
            join Tag t on t.id = x.tagId
            where x.householdId = :householdId
              and t.householdId = :householdId
              and x.transactionId in :transactionIds
            order by lower(t.name), t.id
            """)
    List<TransactionTagName> namesFor(
            @Param("householdId") UUID householdId,
            @Param("transactionIds") Collection<UUID> transactionIds);

    @Modifying
    @Query(
            "delete from TransactionTag x"
                    + " where x.householdId = :householdId and x.transactionId = :transactionId")
    void untagAll(
            @Param("householdId") UUID householdId, @Param("transactionId") UUID transactionId);

    /** The transactions that carry this tag, for locking before a merge or a delete. */
    @Query(
            "select x.transactionId from TransactionTag x"
                    + " where x.householdId = :householdId and x.tagId = :tagId")
    List<UUID> transactionIdsWith(
            @Param("householdId") UUID householdId, @Param("tagId") UUID tagId);

    /**
     * Moves every transaction from {@code fromId} to {@code intoId}, skipping one that already
     * carries {@code intoId}. Native, for {@code on conflict}; both tags are the caller's
     * household's, checked before this runs, and the household is bound here too.
     */
    @Modifying
    @Query(
            value =
                    """
                    insert into transaction_tags (transaction_id, tag_id, household_id)
                    select x.transaction_id, :intoId, x.household_id
                    from transaction_tags x
                    where x.household_id = :householdId and x.tag_id = :fromId
                    on conflict do nothing
                    """,
            nativeQuery = true)
    void copyTransactions(
            @Param("householdId") UUID householdId,
            @Param("fromId") UUID fromId,
            @Param("intoId") UUID intoId);
}
