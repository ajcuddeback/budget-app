package com.budgetowl.transfer.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bankmatch.service.ClaimedRows;
import com.budgetowl.bill.persistence.BillOccurrenceRepository;
import com.budgetowl.bill.service.BillService;
import com.budgetowl.card.persistence.CardCashBackRepository;
import com.budgetowl.card.persistence.CardItemPaymentRepository;
import com.budgetowl.card.persistence.CardSettlementAllocationRepository;
import com.budgetowl.card.service.CardPaymentEffects;
import com.budgetowl.common.AmountText;
import com.budgetowl.common.Change;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.ForbiddenException;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.envelope.persistence.EnvelopeEntryRepository;
import com.budgetowl.goal.domain.GoalContribution;
import com.budgetowl.goal.persistence.GoalContributionRepository;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.investmove.persistence.InvestmentMoveRepository;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.domain.TransactionStatus;
import com.budgetowl.transaction.persistence.TransactionAccount;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transaction.service.TransactionLocks;
import com.budgetowl.transaction.service.TransactionService;
import com.budgetowl.transaction.service.TransactionSplits;
import com.budgetowl.transaction.service.TransactionView;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Transfers: money moving between two of the household's own accounts.
 *
 * <p>Scoping and roles work as everywhere else — membership resolved first, every repository call
 * given that household's id, a {@code VIEWER} never writes, another household's row a {@code 404}.
 * <b>Both</b> account ids are resolved the same way a plain transaction's single one is: a transfer
 * must not become a side door into an account the caller could not otherwise write to.
 *
 * <p>Four rules are specific to this service:
 *
 * <ul>
 *   <li><b>A transfer is a pair, written in one database transaction</b> (ADR-0033). There is no
 *       moment at which money has left one account and arrived nowhere, and {@code
 *       trg_transactions_transfer_pair} checks the shape at {@code COMMIT} rather than trusting
 *       this class to have got it right.
 *   <li><b>Across currencies the caller supplies both figures.</b> No rate is fetched, inferred or
 *       stored. What the bank actually did is on a statement the household is holding, and anything
 *       we computed would disagree with it (ADR-0022).
 *   <li><b>A transfer has no category and no payee.</b> It is not spending and the other side is
 *       not a third party.
 *   <li><b>The two accounts must differ.</b> A transfer to itself is two rows that cancel.
 * </ul>
 *
 * <p><b>Nothing here logs an amount.</b> Audit lines carry ids.
 */
@Service
public class TransferService {

    private static final Logger log = LoggerFactory.getLogger(TransferService.class);

    /**
     * Places kept on the implied rate shown beside a cross-currency transfer.
     *
     * <p>Six, which is more than a bank quotes and enough that the division does not look rounded
     * to the figure it came from. It is a derived label, not an input — see {@code
     * TransferView.impliedRate}.
     *
     * <p><b>{@code HALF_UP}, where ADR-0006 mandates {@code HALF_EVEN} for money.</b> This is not
     * money: it is a ratio printed beside two figures that are themselves exact, nothing adds it
     * up, and no balance depends on it. {@code HALF_EVEN} exists to stop rounding bias accumulating
     * across many sums, and there is no sum here to accumulate across.
     */
    private static final int RATE_SCALE = 6;

    private final TransactionRepository transactions;
    private final AccountRepository accounts;
    private final MembershipService memberships;
    private final TransactionService ledger;
    private final EnvelopeEntryRepository envelopeEntries;
    private final BillOccurrenceRepository billOccurrences;
    private final GoalContributionRepository goalContributions;
    private final CardPaymentEffects cardPayments;
    private final CardItemPaymentRepository cardItems;
    private final CardCashBackRepository cashBacks;
    private final TransactionSplits splits;
    private final InvestmentMoveRepository investmentMoves;
    private final CardSettlementAllocationRepository settlements;
    private final ApplicationEventPublisher events;

    public TransferService(
            TransactionRepository transactions,
            AccountRepository accounts,
            MembershipService memberships,
            TransactionService ledger,
            EnvelopeEntryRepository envelopeEntries,
            BillOccurrenceRepository billOccurrences,
            GoalContributionRepository goalContributions,
            CardPaymentEffects cardPayments,
            CardItemPaymentRepository cardItems,
            CardCashBackRepository cashBacks,
            TransactionSplits splits,
            InvestmentMoveRepository investmentMoves,
            CardSettlementAllocationRepository settlements,
            ApplicationEventPublisher events) {
        this.events = events;
        this.cashBacks = cashBacks;
        this.splits = splits;
        this.investmentMoves = investmentMoves;
        this.settlements = settlements;
        this.transactions = transactions;
        this.accounts = accounts;
        this.memberships = memberships;
        this.ledger = ledger;
        this.envelopeEntries = envelopeEntries;
        this.billOccurrences = billOccurrences;
        this.goalContributions = goalContributions;
        this.cardPayments = cardPayments;
        this.cardItems = cardItems;
    }

    /**
     * The leg of this transfer that arrived, for a caller in the service layer that has just made
     * it and resolved the household.
     */
    @Transactional(readOnly = true)
    public Transaction arrivingLeg(UUID householdId, UUID transferGroupId) {
        return requireLegs(transferGroupId, householdId).get(1);
    }

    /** The leg that left, which a goal withdrawal links to (#89). Same rules as the arriving. */
    @Transactional(readOnly = true)
    public Transaction leavingLeg(UUID householdId, UUID transferGroupId) {
        return requireLegs(transferGroupId, householdId).get(0);
    }

    @Transactional(readOnly = true)
    public TransferView get(UUID actorId, UUID transferGroupId) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        Household household = membership.household();
        return view(household, requireLegs(transferGroupId, household.id()));
    }

    /**
     * Creates both legs.
     *
     * @throws ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException if either account is not this household's
     * @throws ConflictException {@code account-archived}
     * @throws InvalidRequestException {@code validation-failed} for the same account twice, or for
     *     a second amount that is missing when it is needed or given when it is not
     */
    @Transactional
    public TransferView create(UUID actorId, NewTransfer requested) {
        return create(actorId, requested, ClaimedRows.none());
    }

    /**
     * {@link #create(UUID, NewTransfer)} using the bank's rows (rule 30): a leg whose account and
     * amount match a claimed row takes that row instead of writing one. Such a leg keeps the bank's
     * date, amount, identity and note; the pair takes its category and payee, as pairing does.
     */
    @Transactional
    public TransferView create(UUID actorId, NewTransfer requested, ClaimedRows bankRows) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();

        Account from = requireAccount(requested.fromAccountId(), household.id(), "fromAccountId");
        Account to = requireAccount(requested.toAccountId(), household.id(), "toAccountId");
        requireDifferentAccounts(from, to);
        requireOpen(from);
        requireOpen(to);

        Money sent = amount(requested.amount(), from.currency(), "amount");
        Money received = received(requested.amountReceived(), sent, from, to);

        UUID groupId = UUID.randomUUID();
        Transaction out =
                bankRows.take(from.id(), sent.negated().amount())
                        .map(row -> asLeg(row, groupId))
                        .orElseGet(
                                () ->
                                        leg(
                                                from,
                                                requested.date(),
                                                sent.negated(),
                                                groupId,
                                                requested.note()));
        Transaction in =
                bankRows.take(to.id(), received.amount())
                        .map(row -> asLeg(row, groupId))
                        .orElseGet(
                                () ->
                                        leg(
                                                to,
                                                requested.date(),
                                                received,
                                                groupId,
                                                requested.note()));
        if (requested.importBatchId() != null) {
            // Written by an import (rule 13): both legs say so, the leaving one also says which
            // bank line it is.
            out.importedIn(requested.importBatchId());
            in.importedIn(requested.importBatchId());
            out.importedAs(requested.externalId());
        }

        // Flushed, and safe to flush one at a time: the pair rule is DEFERRABLE INITIALLY
        // DEFERRED and is judged at COMMIT, so a half-written pair mid-transaction is expected
        // rather than a violation. Flushing is what makes the response's version the one the
        // database holds — see `update`, where returning the pre-flush number made every
        // response stale the moment it was sent.
        transactions.saveAndFlush(out);
        transactions.saveAndFlush(in);

        log.info(
                "transfer created householdId={} transferGroupId={} fromAccountId={}"
                        + " toAccountId={} byUserId={} crossCurrency={}",
                household.id(),
                groupId,
                from.id(),
                to.id(),
                actorId,
                !from.currency().equals(to.currency()));
        return view(household, List.of(out, in));
    }

    /**
     * Rewrites both legs: the date, the figures, the note.
     *
     * <p><b>Not the accounts</b> — see {@code TransferChanges}. That keeps this method a
     * field-for-field edit of two existing rows, so both versions bump together and the pair's
     * version only ever moves forward.
     */
    @Transactional
    public TransferView update(UUID actorId, UUID transferGroupId, TransferChanges changes) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        List<Transaction> legs = requireLegs(transferGroupId, household.id());
        Transaction out = legs.get(0);
        Transaction in = legs.get(1);

        // The card first, as every writer of a card payment takes it (cards, debts, bills); then
        // both legs, in the shared order, before anything is written (#149 review).
        holdCards(household.id(), legs.stream().map(Transaction::id).toList());
        holdLegs(household.id(), legs);
        requireCurrentVersion(pairVersion(legs), changes.version());
        if ((changes.amount() != null || changes.amountReceived() != null || changes.date() != null)
                && cardPayments.hasEffects(
                        household.id(),
                        transferGroupId,
                        legs.stream().map(Transaction::id).toList())) {
            // The debt payment, the bill's paid status and a count toward a planned extra (#172)
            // carry this payment's amount and date.
            throw new ConflictException(
                    ErrorCode.CARD_PAYMENT_HAS_EFFECTS,
                    "this card payment logged a debt payment or marked a bill paid; undo it and"
                            + " pay again to change its amount or date");
        }
        if ((changes.amount() != null || changes.amountReceived() != null || changes.date() != null)
                && !billOccurrences
                        .findByFundMove(household.id(), legs.stream().map(Transaction::id).toList())
                        .isEmpty()) {
            // A saving-up bill's move back is its payment's (ADR-0093, M2).
            throw new ConflictException(
                    ErrorCode.TRANSACTION_RECORDED_BY_BILL,
                    "this moved a bill's savings back; undo the payment first");
        }

        Account from = account(out.accountId(), household.id());
        Account to = account(in.accountId(), household.id());
        List<BankFigures> bankRows =
                legs.stream().filter(Transaction::isFromBank).map(BankFigures::of).toList();
        // An account archived AFTER the transfer happened does not invalidate it: the money
        // already moved. Only a new transfer through an archived account is refused.

        // Only what was sent is written (file-import.md rule 12, change 2). Each leg keeps its own
        // date and note — a pair made from two statements clears on two days — so an edit of the
        // amount must not quietly move the incoming row to the outgoing row's date. A date or a
        // note that IS sent goes on both legs, as "Move money" has always done.
        if (changes.date() != null) {
            out.on(changes.date());
            in.on(changes.date());
        }
        if (changes.amount() != null) {
            Money sent = amount(changes.amount(), from.currency(), "amount");
            out.correctAmount(sent.negated(), from.currency());
            in.correctAmount(
                    receivedAfter(changes.amountReceived(), sent, in, from, to), to.currency());
        } else if (changes.amountReceived() != null) {
            Money sent = Money.of(out.amount().abs(), from.currency());
            in.correctAmount(
                    receivedAfter(changes.amountReceived(), sent, in, from, to), to.currency());
        }
        switch (changes.note()) {
            case Change.Unchanged<String> ignored -> {
                // Not mentioned: each leg keeps its own.
            }
            case Change.Cleared<String> ignored -> {
                out.annotate(null);
                in.annotate(null);
            }
            case Change.SetTo<String> written -> {
                out.annotate(written.value());
                in.annotate(written.value());
            }
        }

        if (bankRows.stream().anyMatch(BankFigures::rewritten)) {
            // Rolls the whole edit back.
            throw new ConflictException(
                    ErrorCode.BANK_ROW_FIXED,
                    "one side of this transfer came from the bank; its amount and date are fixed");
        }

        // A goal contribution recorded with this transfer counts what arrived, when it arrived.
        goalContributions
                .findByTransaction(household.id(), in.id())
                .filter(GoalContribution::recordedTransaction)
                .ifPresent(
                        contribution -> {
                            if (goalContributions.isFund(household.id(), contribution.goalId())) {
                                // A bill fund's set-aside keeps its label month (ADR-0093, N1).
                                contribution.followKeepingLabel(in.date(), in.amount());
                            } else {
                                contribution.follow(in.date(), in.amount());
                            }
                            goalContributions.saveAndFlush(contribution);
                        });
        // And a withdrawal recorded with it counts what left, when it left.
        goalContributions
                .findByTransaction(household.id(), out.id())
                .filter(GoalContribution::recordedTransaction)
                .ifPresent(
                        contribution -> {
                            contribution.followWithdrawal(out.date(), out.amount());
                            goalContributions.saveAndFlush(contribution);
                        });

        log.info(
                "transfer updated householdId={} transferGroupId={} byUserId={}",
                household.id(),
                transferGroupId,
                actorId);
        // saveAndFlush, not save: @Version is bumped at flush, and flush would otherwise happen
        // at commit — AFTER the view is built. The response would then carry the version the
        // caller already had, and its next edit would be refused as stale. A test that edited
        // twice in a row is what caught it; one edit always looked fine.
        TransferView updated =
                view(
                        household,
                        List.of(transactions.saveAndFlush(out), transactions.saveAndFlush(in)));
        // A lump sum's total follows what its transfers now add up to (ADR-0058).
        cardPayments.settleGroup(household.id(), cardPaymentGroupOf(legs));
        return updated;
    }

    /**
     * Removes both legs. Neither can be removed alone — {@code TransactionService} refuses it.
     *
     * <p>For a card payment this is <b>Undo</b>, and it takes back what the payment did, in the
     * same database transaction (ADR-0058): the debt payment it logged, the bill it marked paid
     * (only while that is still its auto match), and its share of a lump sum. The card is locked
     * first, then the debt, then the bill, the order everything that touches a card takes.
     */
    @Transactional
    public void delete(UUID actorId, UUID transferGroupId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();

        List<Transaction> legs = requireLegs(transferGroupId, householdId);
        holdCards(householdId, legs.stream().map(Transaction::id).toList());
        holdLegs(householdId, legs);
        if (!billOccurrences
                .findByFundMove(householdId, legs.stream().map(Transaction::id).toList())
                .isEmpty()) {
            // A saving-up bill's move back is its payment's, both legs (ADR-0093, M2): undo the
            // payment, which takes the move with it. An import undo that reaches a bank transfer
            // linked as a move stops here too, with the same reason (N3).
            throw new ConflictException(
                    ErrorCode.TRANSACTION_RECORDED_BY_BILL,
                    "this moved a bill's savings back; undo the payment first",
                    Map.of("reason", "bill-fund-move"));
        }
        UUID cardPaymentGroupId = cardPaymentGroupOf(legs);
        Optional<BillService.Reverted> reverted = cardPayments.undo(actorId, transferGroupId);
        // A goal contribution recorded with this transfer is the same movement, so it goes too. One
        // merely linked to a leg is detached by fk_goal_contributions_transaction and stays.
        for (GoalContribution contribution :
                goalContributions.findByTransactions(
                        householdId, legs.stream().map(Transaction::id).toList())) {
            if (contribution.recordedTransaction()) {
                goalContributions.delete(contribution);
            }
        }
        for (Transaction leg : legs) {
            if (leg.isFromBank()) {
                detach(householdId, leg);
            } else {
                transactions.delete(leg);
            }
        }
        cardPayments.settleGroup(householdId, cardPaymentGroupId);
        if (reverted.isPresent()) {
            cardPayments.rematch(actorId, householdId, reverted.get(), cardsOf(legs, householdId));
        }
        log.info(
                "transfer deleted householdId={} transferGroupId={} byUserId={}",
                householdId,
                transferGroupId,
                actorId);
    }

    /**
     * A bank row is never deleted by undoing what used it (ADR-0045, rule 30): it becomes an
     * ordinary row again, with the card items this payment had paid unpaid.
     */
    private void detach(UUID householdId, Transaction leg) {
        List<UUID> allocations = cardItems.allocationIdsOf(householdId, leg.id());
        if (!allocations.isEmpty()) {
            cardItems.deleteByIds(householdId, allocations);
        }
        leg.linkToTransfer(null);
        transactions.saveAndFlush(leg);
    }

    /** A bank leg's figures as they stood, to see that an edit left them alone. */
    private record BankFigures(Transaction row, LocalDate date, BigDecimal amount) {

        static BankFigures of(Transaction row) {
            return new BankFigures(row, row.date(), row.amount());
        }

        boolean rewritten() {
            return !row.date().equals(date) || row.amount().compareTo(amount) != 0;
        }
    }

    /** A transfer leg has no category, so a split bank row is never taken as one (#96). */
    private Transaction asLeg(Transaction row, UUID groupId) {
        splits.requireNotSplit(row);
        // Every way a row becomes a leg comes through here (#170).
        splits.requireNotADebtPaymentsMoney(row);
        row.linkToTransfer(groupId);
        row.fileUnder(null);
        row.payTo(null);
        return row;
    }

    /** The accounts of these legs that are cards. */
    private Set<UUID> cardsOf(List<Transaction> legs, UUID householdId) {
        Set<UUID> cards = new java.util.HashSet<>();
        for (Transaction leg : legs) {
            if (account(leg.accountId(), householdId).isCard()) {
                cards.add(leg.accountId());
            }
        }
        return cards;
    }

    private static UUID cardPaymentGroupOf(List<Transaction> legs) {
        return legs.stream()
                .map(leg -> leg.cardPaymentGroupId().orElse(null))
                .filter(java.util.Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    /**
     * "These two rows are one transfer" (docs/features/file-import.md rule 12, decision 7).
     *
     * <p>Turns two existing transactions — imported or typed — into a linked pair. <b>Matching is
     * manual</b>: nothing here suggests, ranks or looks for a partner; the person named both rows.
     * Every rule is checked before anything is written, and a refusal writes nothing. The rules are
     * the pair invariants of ADR-0033 and this class; pairing adds none of its own.
     *
     * <p>What changes: both rows get one new {@code transfer_group_id}; category and payee are
     * cleared on both, because a transfer has neither ({@code ck_transactions_transfer_has_no_*});
     * both versions move forward. <b>Nothing else</b>: account, amount, date, note, status, {@code
     * external_id} and {@code import_batch_id} stay as they were — so a later overlapping statement
     * still sees each row as an exact duplicate, and each leg keeps the date its own bank gave it.
     *
     * @throws ForbiddenException {@code read-only-role}, checked before either row is looked up
     * @throws NotFoundException for either row not in this household
     * @throws ConflictException {@code transfer-leg-not-separate}, {@code stale-version}, {@code
     *     account-archived}
     * @throws InvalidRequestException {@code transfer-pair-mismatch} with {@code params.reason}
     */
    @Transactional
    public TransferView pair(UUID actorId, UUID transactionId, PairRequest request) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        UUID householdId = household.id();

        // Both rows locked FOR UPDATE, in id order so two pairings of the same rows the other way
        // round cannot deadlock. EnvelopeService takes the same lock before filing a row, so the
        // envelope check below cannot be raced (slice-12 security re-audit).
        requirePresent(request.withTransactionId());
        holdCards(householdId, List.of(transactionId, request.withTransactionId()));
        boolean otherFirst = request.withTransactionId().compareTo(transactionId) < 0;
        Transaction other =
                otherFirst ? requireRow(request.withTransactionId(), householdId) : null;
        Transaction one = requireRow(transactionId, householdId);
        if (!otherFirst) {
            other = requireRow(request.withTransactionId(), householdId);
        }

        if (one.isTransfer() || other.isTransfer()) {
            throw new ConflictException(
                    ErrorCode.TRANSFER_LEG_NOT_SEPARATE,
                    "one of these rows is already half of a transfer");
        }
        if (one.isBalanceCorrection() || other.isBalanceCorrection()) {
            throw new ConflictException(
                    ErrorCode.BALANCE_CORRECTION_FIXED,
                    "a balance correction is not money that moved, so it cannot be paired");
        }
        if (one.accountId().equals(other.accountId())) {
            // Also the answer for a row paired with itself.
            throw mismatch("same-account");
        }
        if (one.amount().signum() == other.amount().signum()) {
            throw mismatch("same-sign");
        }
        Account first = account(one.accountId(), householdId);
        Account second = account(other.accountId(), householdId);
        boolean sameCurrency = first.currency().equals(second.currency());
        if (sameCurrency && one.amount().abs().compareTo(other.amount().abs()) != 0) {
            // Within one currency a transfer is equal and opposite. A fee taken on the way is its
            // own transaction, and the person edits one row first.
            throw mismatch("amounts-differ");
        }
        // A TRANSFER IS NOT SPENDING (EnvelopeService refuses to file a transfer leg). Pairing a
        // row already filed in an envelope would turn it into a leg after the fact, and the
        // envelope would go on counting money that never left the household — then outlive the
        // transfer as a phantom entry if the pair were deleted. Slice-12 security audit, medium 3.
        for (Transaction leg : List.of(one, other)) {
            if (envelopeEntries.findByTransaction(householdId, leg.id()).isPresent()) {
                throw new ConflictException(
                        ErrorCode.TRANSFER_LEG_IN_ENVELOPE,
                        "one of these rows is logged against an envelope");
            }
            // A goal withdrawal that recorded the row as a plain deposit owns it alone: undoing
            // the withdrawal would take one leg of the pair with it (#89).
            if (goalContributions.existsRecordedBy(householdId, leg.id())) {
                throw new ConflictException(
                        ErrorCode.TRANSACTION_RECORDED_BY_GOAL,
                        "a goal contribution recorded one of these rows");
            }
            // Cash back is money in that its record owns (#148): as a leg it would be neither.
            if (cashBacks.existsByHouseholdIdAndTransactionId(householdId, leg.id())) {
                throw new ConflictException(
                        ErrorCode.TRANSACTION_ALREADY_PLANNED, "one of these rows is cash back");
            }
            // Money moved to or from an investment (#161) is one row already: paired, it would be
            // a transfer and a contribution at once. Take it out of the investment first.
            if (investmentMoves.existsByHouseholdIdAndTransactionId(householdId, leg.id())) {
                throw new ConflictException(
                        ErrorCode.TRANSACTION_ALREADY_PLANNED,
                        "one of these rows is money moved to or from an investment");
            }
            // A debt payment names the row as its money (#170): as a leg it would be a transfer and
            // a payment at once, and a transfer's edit would move its amount and date.
            splits.requireNotADebtPaymentsMoney(leg);
            // A bill payment that recorded the row would later move or delete one leg of the
            // pair, or record the payment a second time beside it.
            if (billOccurrences.findByTransaction(householdId, leg.id()).isPresent()) {
                throw new ConflictException(
                        ErrorCode.TRANSFER_LEG_PAYS_BILL, "one of these rows pays a bill");
            }
        }
        // One movement, recorded once: two rows that each count toward a goal would make one
        // transfer count twice (GoalService refuses linking the second leg for the same reason).
        if (goalContributions.findByTransactions(householdId, List.of(one.id(), other.id())).size()
                > 1) {
            throw new ConflictException(
                    ErrorCode.CONFLICT, "both of these rows already count toward a goal");
        }
        if (one.version() != request.version() || other.version() != request.withVersion()) {
            throw new ConflictException(
                    ErrorCode.STALE_VERSION, "one of these rows changed since it was read");
        }
        requireOpen(first);
        requireOpen(second);

        UUID groupId = UUID.randomUUID();
        asLeg(one, groupId);
        asLeg(other, groupId);
        // Flushed so the response carries the versions the database now holds, and so a second
        // pairing racing for the same row fails here, at its UPDATE ... WHERE version = ?, rather
        // than after this method has answered (docs/memory/gotchas.md). The pair trigger is
        // deferred to COMMIT and is the backstop if anything above were wrong.
        transactions.saveAndFlush(one);
        transactions.saveAndFlush(other);

        log.info(
                "transfer paired householdId={} transferGroupId={} transactionId={}"
                        + " withTransactionId={} byUserId={}",
                householdId,
                groupId,
                one.id(),
                other.id(),
                actorId);
        Transaction out = one.amount().signum() < 0 ? one : other;
        Transaction in = out == one ? other : one;
        return view(household, List.of(out, in));
    }

    /**
     * Undoes a pairing — or any transfer, since nothing records how a pair was made: turns it back
     * into two ordinary rows (rule 12, "Undo is a split").
     *
     * <p>{@code transfer_group_id} is cleared on both and their versions move forward; nothing else
     * changes. The rows come back with <b>no category and no payee</b>, because pairing cleared
     * them and nothing kept the old values, so they land in "Needs a category". Allowed when an
     * account has since been archived, as editing or deleting a transfer is.
     *
     * @param version the pair's, as {@code GET /api/transfers/{id}} reports it
     * @return both rows, in the ledger's own shape, the leaving one first
     */
    @Transactional
    public List<TransactionView> split(UUID actorId, UUID transferGroupId, long version) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        List<Transaction> legs = requireLegs(transferGroupId, householdId);
        requireCurrentVersion(pairVersion(legs), version);

        // Two ordinary rows are not a card payment: what it did is taken back as for an undo.
        holdCards(householdId, legs.stream().map(Transaction::id).toList());
        holdLegs(householdId, legs);
        if (!billOccurrences
                .findByFundMove(householdId, legs.stream().map(Transaction::id).toList())
                .isEmpty()) {
            // A saving-up bill's move back is its payment's, both legs (ADR-0093, M2): undo the
            // payment, which takes the move with it. Splitting it would leave it owned by nothing.
            throw new ConflictException(
                    ErrorCode.TRANSACTION_RECORDED_BY_BILL,
                    "this moved a bill's savings back; undo the payment first",
                    Map.of("reason", "bill-fund-move"));
        }
        UUID cardPaymentGroupId = cardPaymentGroupOf(legs);
        Optional<BillService.Reverted> reverted = cardPayments.undo(actorId, transferGroupId);
        releaseSettlement(householdId, transferGroupId, legs);
        for (Transaction leg : legs) {
            leg.linkToTransfer(null);
        }
        // A contribution recorded with the transfer stays linked to the row that arrived, but no
        // longer owns it: deleting the contribution must not delete what is now an ordinary row.
        for (GoalContribution contribution :
                goalContributions.findByTransactions(
                        householdId, legs.stream().map(Transaction::id).toList())) {
            contribution.onlyLinked();
            goalContributions.saveAndFlush(contribution);
        }
        List<Transaction> saved =
                List.of(
                        transactions.saveAndFlush(legs.get(0)),
                        transactions.saveAndFlush(legs.get(1)));
        cardPayments.settleGroup(householdId, cardPaymentGroupId);
        if (reverted.isPresent()) {
            cardPayments.rematch(actorId, householdId, reverted.get(), cardsOf(legs, householdId));
        }
        // Two rows a bank sync wrote, split by hand: the matcher must never pair them again.
        if (saved.stream().allMatch(Transaction::isFromBank)) {
            Transaction out = saved.get(0).amount().signum() < 0 ? saved.get(0) : saved.get(1);
            Transaction in = out == saved.get(0) ? saved.get(1) : saved.get(0);
            events.publishEvent(
                    new SyncedTransferSplit(householdId, transferGroupId, out.id(), in.id()));
        }
        log.info(
                "transfer split householdId={} transferGroupId={} byUserId={}",
                householdId,
                transferGroupId,
                actorId);
        return ledger.rowsOf(householdId, saved);
    }

    /**
     * Takes back the card items this pair's settlement paid ({@code CardPaymentSettlement}), so the
     * two rows can part. Only those: an allocation made since is somebody's, and the split is
     * refused ({@code 409 card-payment-allocated}) rather than take it back. A pair that settled
     * nothing (one made before 0.8.0, or not into a card) is untouched.
     */
    private void releaseSettlement(UUID householdId, UUID transferGroupId, List<Transaction> legs) {
        List<UUID> made = settlements.allocationIdsOf(householdId, transferGroupId);
        if (made.isEmpty()) {
            return;
        }
        List<UUID> held = new java.util.ArrayList<>();
        for (Transaction leg : legs) {
            held.addAll(cardItems.allocationIdsOf(householdId, leg.id()));
        }
        if (!made.containsAll(held)) {
            // Only this pair's own payment counts: another payment paying other items on the same
            // card is not held here and never blocks it.
            throw new ConflictException(
                    ErrorCode.CARD_PAYMENT_ALLOCATED,
                    "this card payment has paid more card items since it was paired",
                    Map.of("reason", "paid-since"));
        }
        if (!held.isEmpty()) {
            cardItems.deleteByIds(householdId, held);
        }
    }

    /** The two rows to pair, each at the version the caller read. */
    public record PairRequest(UUID withTransactionId, long version, long withVersion) {}

    // ------------------------------------------------------------------------------- internals

    private static void requirePresent(UUID transactionId) {
        if (transactionId == null) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "a transaction is required",
                    Map.of("field", "withTransactionId"));
        }
    }

    /**
     * The row locks of whichever of these rows' accounts are cards, in id order, taken before the
     * rows' own. <b>Pay from</b> takes its card first and {@code V25}'s trigger then the item, so
     * pairing in the same order queues behind a payment rather than deadlocking with it, and the
     * guard on the item then sees what the payment paid ({@code 409 card-item-paid}). A row that is
     * not this household's is skipped here and is the {@code 404} below.
     */
    private void holdCards(UUID householdId, List<UUID> transactionIds) {
        SortedSet<UUID> accountIds = new TreeSet<>();
        for (TransactionAccount row : transactions.accountsOf(householdId, transactionIds)) {
            accountIds.add(row.accountId());
        }
        for (UUID accountId : accountIds) {
            accounts.findByIdAndHouseholdId(accountId, householdId)
                    .filter(Account::isCard)
                    .ifPresent(
                            card ->
                                    accounts.findByIdAndHouseholdIdForUpdate(
                                            card.id(), householdId));
        }
    }

    /**
     * Both legs locked {@code FOR UPDATE} in the shared UUID order ({@link TransactionLocks}),
     * after the cards and before anything is written. Without it the flush took them leaving leg
     * first, so an edit and a goal attach or a pairing on the same transfer could deadlock.
     */
    private void holdLegs(UUID householdId, List<Transaction> legs) {
        TransactionLocks.lockInOrder(
                transactions, householdId, legs.stream().map(Transaction::id).toList());
    }

    /** Locked {@code FOR UPDATE}; see {@code TransactionRepository}. */
    private Transaction requireRow(UUID transactionId, UUID householdId) {
        requirePresent(transactionId);
        return transactions
                .findByIdAndHouseholdIdForUpdate(transactionId, householdId)
                .orElseThrow(() -> new NotFoundException("no such transaction"));
    }

    private static InvalidRequestException mismatch(String reason) {
        return new InvalidRequestException(
                ErrorCode.TRANSFER_PAIR_MISMATCH,
                "these two rows cannot be one transfer",
                Map.of("reason", reason));
    }

    private static Transaction leg(
            Account account, LocalDate date, Money amount, UUID groupId, String note) {
        // CLEARED, as a typed transaction is: somebody moving their own money watched it happen.
        Transaction leg = Transaction.of(account, date, amount, TransactionStatus.CLEARED);
        leg.linkToTransfer(groupId);
        leg.annotate(note);
        return leg;
    }

    /**
     * What arrives after an edit.
     *
     * <p><b>Absent means unchanged</b>, as every other field in every other {@code PATCH} in this
     * codebase does — so a note-only edit of a cross-currency transfer is a note-only edit.
     * Requiring the figure on every edit, as an earlier version did, made {@code PATCH
     * {"note":"holiday money","version":4}} a {@code 400} naming a field the caller had no reason
     * to send.
     *
     * <p>Within one currency the two legs must agree, so a changed {@code amount} moves both and
     * {@code amountReceived} is still refused: there it would be a second name for the same figure
     * and a chance for the two to disagree with no tie-break.
     */
    private static Money receivedAfter(
            String text, Money sent, Transaction in, Account from, Account to) {
        if (from.currency().equals(to.currency())) {
            if (text != null) {
                throw refuseSecondFigure();
            }
            return Money.of(sent.amount(), to.currency());
        }
        // Across currencies the legs are independent facts, so leaving one alone leaves it alone.
        // Recomputing it from the other would silently rewrite a balance nobody asked to change.
        return text == null
                ? Money.of(in.amount(), to.currency())
                : amount(text, to.currency(), "amountReceived");
    }

    private static InvalidRequestException refuseSecondFigure() {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED,
                "both accounts are in the same currency, so the amount received is the amount"
                        + " sent",
                Map.of("field", "amountReceived"));
    }

    /**
     * What arrives, and whether the caller was allowed to say.
     *
     * <p>Required across currencies and refused within one. Refused rather than ignored: a second
     * figure that silently did nothing would be a client believing it had recorded something it had
     * not, and the two could then disagree with no way to tell which was meant.
     */
    private static Money received(String text, Money sent, Account from, Account to) {
        boolean crossCurrency = !from.currency().equals(to.currency());
        if (!crossCurrency) {
            if (text != null) {
                throw refuseSecondFigure();
            }
            return Money.of(sent.amount(), to.currency());
        }
        if (text == null) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "these accounts are in different currencies, so say what arrived",
                    Map.of("field", "amountReceived"));
        }
        return amount(text, to.currency(), "amountReceived");
    }

    /** Builds the view, naming both accounts and deriving the rate that nothing reads back. */
    private TransferView view(Household household, List<Transaction> legs) {
        Transaction out = legs.get(0);
        Transaction in = legs.get(1);
        Account from = account(out.accountId(), household.id());
        Account to = account(in.accountId(), household.id());

        Money sent = Money.of(out.amount().abs(), from.currency());
        Money received = Money.of(in.amount(), to.currency());
        boolean crossCurrency = !from.currency().equals(to.currency());

        return new TransferView(
                out.transferGroupId().orElseThrow(),
                from.id(),
                from.name(),
                to.id(),
                to.name(),
                out.date(),
                in.date(),
                sent,
                received,
                crossCurrency,
                crossCurrency ? impliedRate(sent, received) : null,
                out.note().orElse(null),
                in.note().orElse(null),
                out.createdAt(),
                laterOf(out.updatedAt(), in.updatedAt()),
                pairVersion(legs));
    }

    /**
     * What the two figures imply, for a label.
     *
     * <p>Null-safe against a zero send, which {@code AmountText} already refuses but which a row
     * written before this feature existed could in principle hold.
     */
    private static BigDecimal impliedRate(Money sent, Money received) {
        if (sent.isZero()) {
            return null;
        }
        return received.amount().divide(sent.amount(), RATE_SCALE, RoundingMode.HALF_UP);
    }

    /**
     * The pair's version: the sum of the legs'.
     *
     * <p>Both legs are written together and bumped together, so the sum moves by two on every edit
     * and is stale exactly when either leg is. One number for the caller to echo, and it only ever
     * moves forward — which holds because a leg is never replaced, only corrected. An earlier draft
     * moved a leg between accounts by deleting the row and writing a new one at version zero, and
     * the sum could then go DOWN; a stale version could coincide with a later one and an edit would
     * land on a transfer the client had not seen.
     */
    private static long pairVersion(List<Transaction> legs) {
        return legs.stream().mapToLong(Transaction::version).sum();
    }

    private static java.time.Instant laterOf(java.time.Instant left, java.time.Instant right) {
        if (left == null) {
            return right;
        }
        return right == null || left.isAfter(right) ? left : right;
    }

    /**
     * Both legs, or a {@code 404}.
     *
     * <p>A group with anything but two rows is what {@code trg_transactions_transfer_pair} exists
     * to prevent, so finding one here means the database has been changed by something that is not
     * this application. It is reported as a server error rather than rendered, because showing half
     * a transfer as though it were whole is how a wrong balance becomes a believed balance.
     */
    private List<Transaction> requireLegs(UUID transferGroupId, UUID householdId) {
        List<Transaction> legs = transactions.findTransferLegs(householdId, transferGroupId);
        if (legs.isEmpty()) {
            throw new NotFoundException("no such transfer");
        }
        if (legs.size() != 2) {
            throw new IllegalStateException(
                    "transfer " + transferGroupId + " has " + legs.size() + " legs");
        }
        return legs;
    }

    private Account account(UUID accountId, UUID householdId) {
        return accounts.findByIdAndHouseholdId(accountId, householdId)
                .orElseThrow(() -> new IllegalStateException("a transfer leg has no account"));
    }

    private Account requireAccount(UUID accountId, UUID householdId, String field) {
        if (accountId == null) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED, "an account is required", Map.of("field", field));
        }
        return accounts.findByIdAndHouseholdId(accountId, householdId)
                .orElseThrow(() -> new NotFoundException("no such account"));
    }

    private static void requireDifferentAccounts(Account from, Account to) {
        if (from.id().equals(to.id())) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED,
                    "a transfer moves money between two different accounts",
                    Map.of("field", "toAccountId"));
        }
    }

    private static void requireOpen(Account account) {
        if (account.isArchived()) {
            throw new ConflictException(
                    ErrorCode.ACCOUNT_ARCHIVED,
                    "this account is archived; restore it to move money through it");
        }
    }

    /** See {@code AccountService.requireCurrentVersion} — the clear message, not the control. */
    private static void requireCurrentVersion(long actual, long expected) {
        if (actual != expected) {
            throw new ConflictException(
                    ErrorCode.STALE_VERSION, "the transfer changed since it was read");
        }
    }

    private static Money amount(String text, java.util.Currency currency, String field) {
        return AmountText.parse(text, currency, AmountText.Sign.POSITIVE, field);
    }
}
