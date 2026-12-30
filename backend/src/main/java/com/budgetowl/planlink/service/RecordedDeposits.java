package com.budgetowl.planlink.service;

import com.budgetowl.planlink.service.PlanLinkViews.NotReplaceable;
import com.budgetowl.tag.persistence.TagRepository;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.domain.TransactionStatus;
import com.budgetowl.transaction.persistence.TransactionSplitRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Whether the deposit a paycheck's receipt recorded may give way to the bank's own row ("Use this
 * bank deposit instead", 0.10.2). One answer for the candidates, which say so before anyone taps,
 * and for the swap itself, which asks again under the rows' locks.
 *
 * <p>The receipt owns what it recorded (ADR-0045), so removing it is the receipt's to do, exactly
 * as undo removes it. What undo will not delete, this will not either: a deposit the bank or a
 * statement has had its say on ({@code RECONCILED}, or an {@code external_id}), and one that has
 * become half of a transfer. It also refuses a deposit a person gave details of their own (a
 * category, a note, tags, a split, or another date than the pay date): removing it would quietly
 * lose them. The person can delete that row in Transactions themselves, which says what they mean.
 */
@Component
public class RecordedDeposits {

    private final TagRepository tags;
    private final TransactionSplitRepository splits;

    public RecordedDeposits(TagRepository tags, TransactionSplitRepository splits) {
        this.tags = tags;
        this.splits = splits;
    }

    /**
     * Why this recorded deposit may not be replaced, or empty when it may.
     *
     * @param deposit the transaction the receipt recorded, read in the caller's household
     * @param payDate the paycheck's date, which the recorded deposit was written on
     */
    public Optional<NotReplaceable> refusal(
            UUID householdId, Transaction deposit, LocalDate payDate) {
        if (deposit.isTransfer()) {
            return Optional.of(NotReplaceable.TRANSFER);
        }
        if (deposit.status() == TransactionStatus.RECONCILED) {
            return Optional.of(NotReplaceable.RECONCILED);
        }
        if (deposit.externalId().isPresent()) {
            return Optional.of(NotReplaceable.FROM_BANK);
        }
        boolean edited =
                deposit.categoryId().isPresent()
                        || deposit.note().filter(note -> !note.isBlank()).isPresent()
                        || !deposit.date().equals(payDate)
                        || splits.existsByHouseholdIdAndTransactionId(householdId, deposit.id())
                        || !tags.namesFor(householdId, List.of(deposit.id())).isEmpty();
        return edited ? Optional.of(NotReplaceable.EDITED) : Optional.empty();
    }
}
