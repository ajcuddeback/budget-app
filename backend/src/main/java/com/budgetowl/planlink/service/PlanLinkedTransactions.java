package com.budgetowl.planlink.service;

import com.budgetowl.planlink.service.PlanLinkViews.Attached;
import com.budgetowl.planlink.service.PlanLinkViews.Created;
import com.budgetowl.transaction.service.NewTransaction;
import com.budgetowl.transaction.service.TransactionChanges;
import com.budgetowl.transaction.service.TransactionService;
import com.budgetowl.transaction.service.TransactionView;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Saving a transaction and attaching it to the bill or paycheck it pays, as one step (#115): the
 * form's "Pays a bill" and "Paycheck" fields.
 *
 * <p><b>One database transaction.</b> The save runs first, then the very attach the hand attach
 * uses ({@link PlanLinkService#attach}); anything the attach refuses (a bill that is not the
 * household's, an occurrence already paid, a transaction something owns, the wrong direction) rolls
 * the save back with it, so the request does everything or nothing and no unlinked row is left
 * behind to be counted as unplanned.
 *
 * <p><b>Lock order</b> (docs/features/bills-and-income.md): the transaction row (inserted, or
 * updated, here), then the debt, then the bill or source, which is the attach's own order. The save
 * takes no lock a bill writer takes before the transaction.
 *
 * <p><b>Nothing else may claim the row first.</b> A create goes through {@link
 * TransactionService#createForOwner}, which publishes no event, so a charge rule's auto-attach
 * never races the link this request names. The same rule as an envelope's "Envelope" field.
 */
@Service
public class PlanLinkedTransactions {

    private final TransactionService transactions;
    private final PlanLinkService links;

    public PlanLinkedTransactions(TransactionService transactions, PlanLinkService links) {
        this.transactions = transactions;
        this.links = links;
    }

    /**
     * Records the transaction and attaches it.
     *
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     */
    @Transactional
    public Created create(UUID actorId, NewTransaction requested, PlanLinkTarget target) {
        TransactionView saved = transactions.createForOwner(actorId, requested);
        Attached attached = links.attach(actorId, saved.id(), target);
        return new Created(transactions.get(actorId, saved.id()), attached);
    }

    /**
     * Edits the transaction, then attaches it, so the amount, date and payee the person corrected
     * are the ones the attach judges and records. The edit is undone if the attach is refused.
     *
     * @throws com.budgetowl.common.ConflictException {@code stale-version}, and the attach's own
     */
    @Transactional
    public Created update(
            UUID actorId, UUID transactionId, TransactionChanges changes, PlanLinkTarget target) {
        transactions.update(actorId, transactionId, changes);
        Attached attached = links.attach(actorId, transactionId, target);
        return new Created(transactions.get(actorId, transactionId), attached);
    }
}
