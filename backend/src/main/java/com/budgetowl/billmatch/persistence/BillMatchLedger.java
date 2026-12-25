package com.budgetowl.billmatch.persistence;

import com.budgetowl.period.persistence.PeriodLedgerRepository;
import com.budgetowl.transaction.domain.Transaction;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** The ledger as statement names read it. Read-only; every method names a household. */
public interface BillMatchLedger extends Repository<Transaction, UUID> {

    /** A money-out row with its payee's and account's names, for a preview or a question. */
    record Row(
            UUID transactionId,
            LocalDate date,
            BigDecimal amount,
            UUID accountId,
            String accountName,
            String payeeName) {

        @Override
        public String toString() {
            return "Row[" + transactionId + "]";
        }
    }

    /**
     * Money out with a payee, in the household's currency, owned by nothing, not a transfer or a
     * balance correction, from a date on, newest first: what a statement name could match.
     */
    @Query(
            """
            select new com.budgetowl.billmatch.persistence.BillMatchLedger$Row(
                t.id, t.date, t.amount, a.id, a.name, p.name)
            from Transaction t, Account a, Payee p
            where t.householdId = :householdId
              and a.householdId = :householdId and a.id = t.accountId
              and p.householdId = :householdId and p.id = t.payeeId
              and a.currency = :currency
              and t.amount < 0
              and t.transferGroupId is null
              and t.balanceCorrection = false
              and t.date >= :from
              and not exists (select 1 from TransactionSplit s
                              where s.householdId = :householdId and s.transactionId = t.id)
              and not\s
            """
                    + PeriodLedgerRepository.OWNED
                    + " order by t.date desc, t.id asc")
    List<Row> recentOutflows(
            @Param("householdId") UUID householdId,
            @Param("currency") String currency,
            @Param("from") LocalDate from,
            Pageable page);

    /** These rows, with their names, whatever owns them. */
    @Query(
            """
            select new com.budgetowl.billmatch.persistence.BillMatchLedger$Row(
                t.id, t.date, t.amount, a.id, a.name, p.name)
            from Transaction t, Account a, Payee p
            where t.householdId = :householdId and t.id in :ids
              and a.householdId = :householdId and a.id = t.accountId
              and p.householdId = :householdId and p.id = t.payeeId
            """)
    List<Row> rows(@Param("householdId") UUID householdId, @Param("ids") Collection<UUID> ids);

    /** Of these rows, the ones something in the plan owns. */
    @Query(
            "select t.id from Transaction t where t.householdId = :householdId and t.id in :ids"
                    + " and "
                    + PeriodLedgerRepository.OWNED)
    List<UUID> owned(@Param("householdId") UUID householdId, @Param("ids") Collection<UUID> ids);
}
