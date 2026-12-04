package com.budgetowl.instance.persistence;

import com.budgetowl.instance.domain.Metal;
import com.budgetowl.instance.domain.MetalPrice;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Stored spot prices. Instance data with no household, so nothing here takes one. */
public interface MetalPriceRepository extends Repository<MetalPrice, MetalPrice.Key> {

    MetalPrice save(MetalPrice price);

    Optional<MetalPrice> findByKey(MetalPrice.Key key);

    /** The most recent stored price for one metal. */
    Optional<MetalPrice> findFirstByKeyMetalOrderByKeyDayDesc(Metal metal);

    /** The daily row that holds the reading taken at exactly this moment, if one does. */
    Optional<MetalPrice> findByKeyMetalAndTakenAt(Metal metal, Instant takenAt);

    /** Every daily row whose price was taken at or after {@code from}, oldest first. */
    List<MetalPrice> findByTakenAtGreaterThanEqualOrderByTakenAtAsc(Instant from);

    /** The latest row for each metal that has any. Four rows at most. */
    @Query(
            """
            select p from MetalPrice p
            where p.key.day = (select max(q.key.day) from MetalPrice q
                               where q.key.metal = p.key.metal)
            """)
    List<MetalPrice> findLatestPerMetal();

    /**
     * The rows the trend reads: every row from {@code from} on, plus each metal's latest row before
     * it, oldest first. Bounded by four rows a day.
     */
    @Query(
            """
            select p from MetalPrice p
            where p.key.day >= :from
               or p.key.day = (select max(q.key.day) from MetalPrice q
                               where q.key.metal = p.key.metal and q.key.day < :from)
            order by p.key.metal asc, p.key.day asc
            """)
    List<MetalPrice> findHistoryFrom(@Param("from") LocalDate from);
}
