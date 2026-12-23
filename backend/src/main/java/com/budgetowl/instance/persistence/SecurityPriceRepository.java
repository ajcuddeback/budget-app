package com.budgetowl.instance.persistence;

import com.budgetowl.instance.domain.SecurityPrice;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Stored closing prices. Instance data with no household, so nothing here takes one. */
public interface SecurityPriceRepository extends Repository<SecurityPrice, SecurityPrice.Key> {

    SecurityPrice save(SecurityPrice price);

    Optional<SecurityPrice> findByKey(SecurityPrice.Key key);

    /** The most recent stored price for one ticker. */
    Optional<SecurityPrice> findFirstByKeySymbolOrderByKeyDayDesc(String symbol);

    /**
     * Every stored price of these tickers, oldest first: the history their holdings are valued by.
     */
    @Query(
            """
            select p from SecurityPrice p
            where p.key.symbol in :symbols
            order by p.key.symbol asc, p.key.day asc
            """)
    List<SecurityPrice> findAllForSymbols(@Param("symbols") Collection<String> symbols);

    /** One ticker's stored prices dated {@code since} or later: the band a new one is judged by. */
    @Query(
            """
            select p from SecurityPrice p
            where p.key.symbol = :symbol and p.key.day >= :since
            """)
    List<SecurityPrice> findSince(@Param("symbol") String symbol, @Param("since") LocalDate since);
}
