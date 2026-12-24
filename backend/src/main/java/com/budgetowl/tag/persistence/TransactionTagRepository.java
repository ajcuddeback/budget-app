package com.budgetowl.tag.persistence;

import com.budgetowl.tag.domain.TransactionTag;
import org.springframework.data.repository.Repository;

/** Writes of a transaction's tags; reads go through {@link TagRepository}. */
public interface TransactionTagRepository extends Repository<TransactionTag, TransactionTag.Key> {

    TransactionTag save(TransactionTag link);
}
