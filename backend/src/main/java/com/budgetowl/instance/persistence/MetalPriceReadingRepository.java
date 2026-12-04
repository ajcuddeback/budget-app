package com.budgetowl.instance.persistence;

import com.budgetowl.instance.domain.MetalPriceReading;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Every stored spot reading. Instance data with no household, so nothing here takes one. */
public interface MetalPriceReadingRepository
        extends Repository<MetalPriceReading, MetalPriceReading.Key> {

    MetalPriceReading save(MetalPriceReading reading);

    boolean existsByKey(MetalPriceReading.Key key);

    long count();

    /** Every reading taken at or after {@code from}, oldest first. */
    List<MetalPriceReading> findByKeyTakenAtGreaterThanEqualOrderByKeyTakenAtAsc(Instant from);

    /** The oldest reading taken before {@code before}, if any: where compression picks up. */
    Optional<MetalPriceReading> findFirstByKeyTakenAtLessThanOrderByKeyTakenAtAsc(Instant before);

    /** The readings in {@code [from, to)}, every metal, oldest first. */
    @Query(
            """
            select r from MetalPriceReading r
            where r.key.takenAt >= :from and r.key.takenAt < :to
            order by r.key.takenAt asc, r.key.metal asc
            """)
    List<MetalPriceReading> findBetween(@Param("from") Instant from, @Param("to") Instant to);

    /** Removes the readings in {@code [from, to)}; returns how many. */
    @Modifying
    @Query("delete from MetalPriceReading r where r.key.takenAt >= :from and r.key.takenAt < :to")
    int deleteBetween(@Param("from") Instant from, @Param("to") Instant to);
}
