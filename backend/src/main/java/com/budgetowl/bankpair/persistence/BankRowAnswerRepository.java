package com.budgetowl.bankpair.persistence;

import com.budgetowl.bankpair.domain.BankRowAnswer;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** What the person said about a row. Every method names the household (ADR-0017). */
public interface BankRowAnswerRepository extends Repository<BankRowAnswer, UUID> {

    BankRowAnswer saveAndFlush(BankRowAnswer answer);

    Optional<BankRowAnswer> findByHouseholdIdAndTransactionId(UUID householdId, UUID transactionId);

    @Modifying(flushAutomatically = true)
    @Query(
            """
            delete from BankRowAnswer a
            where a.householdId = :householdId and a.transactionId = :transactionId
            """)
    int forget(@Param("householdId") UUID householdId, @Param("transactionId") UUID transactionId);
}
