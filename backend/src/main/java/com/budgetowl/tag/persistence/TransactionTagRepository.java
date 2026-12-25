package com.budgetowl.tag.persistence;

import com.budgetowl.tag.domain.TransactionTag;
import org.springframework.data.repository.Repository;

/** Writes of a transaction's tags; reads go through {@link TagRepository}. */
public interface TransactionTagRepository extends Repository<TransactionTag, TransactionTag.Key> {

    /**
     * A JPQL predicate: the transaction {@code t} carries {@code :tagId}, or {@code :tagId} is null
     * (#96). The ledger, its total and the reports all read it, so "tagged" means one thing. The
     * tag's own household is checked by the caller; the link carries its own predicate here too.
     */
    String TAGGED =
            """
            (:tagId is null
             or exists (select 1 from TransactionTag x
                        where x.householdId = :householdId and x.transactionId = t.id
                          and x.tagId = :tagId))
            """;

    TransactionTag save(TransactionTag link);
}
