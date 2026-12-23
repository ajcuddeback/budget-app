package com.budgetowl.bank.persistence;

import com.budgetowl.bank.domain.BankConnection;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Connections. Every method names the household (ADR-0017). */
public interface BankConnectionRepository extends Repository<BankConnection, UUID> {

    BankConnection saveAndFlush(BankConnection connection);

    void delete(BankConnection connection);

    Optional<BankConnection> findByIdAndHouseholdId(UUID id, UUID householdId);

    /**
     * The row lock a sync's write shares with every action that changes what it writes to (rule
     * 16).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from BankConnection c where c.id = :id and c.householdId = :householdId")
    Optional<BankConnection> findByIdAndHouseholdIdForUpdate(
            @Param("id") UUID id, @Param("householdId") UUID householdId);

    @Query(
            """
            select c.id from BankConnection c
            where c.householdId = :householdId and c.createdBy = :createdBy
            order by c.id asc
            """)
    List<UUID> findIdsCreatedBy(
            @Param("householdId") UUID householdId, @Param("createdBy") UUID createdBy);

    @Query(
            """
            select c from BankConnection c
            where c.householdId = :householdId
            order by c.createdAt asc, c.id asc
            """)
    List<BankConnection> findAllByHouseholdId(@Param("householdId") UUID householdId);
}
