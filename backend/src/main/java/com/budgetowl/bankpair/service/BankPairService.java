package com.budgetowl.bankpair.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bank.domain.BankAccountLink;
import com.budgetowl.bank.domain.BankConnection;
import com.budgetowl.bank.persistence.BankAccountLinkRepository;
import com.budgetowl.bank.persistence.BankConnectionRepository;
import com.budgetowl.bankpair.domain.BankAutoPair;
import com.budgetowl.bankpair.domain.BankRowAnswer;
import com.budgetowl.bankpair.domain.PairMatcher;
import com.budgetowl.bankpair.domain.PairMatcher.Outcome;
import com.budgetowl.bankpair.domain.PairMatcher.Row;
import com.budgetowl.bankpair.domain.PairMatcher.RowPair;
import com.budgetowl.bankpair.persistence.BankAutoPairRepository;
import com.budgetowl.bankpair.persistence.BankPairRowRepository;
import com.budgetowl.bankpair.persistence.BankRowAnswerRepository;
import com.budgetowl.card.persistence.CardItemPaymentRepository;
import com.budgetowl.card.persistence.CardSettlementAllocationRepository;
import com.budgetowl.card.service.CardPaymentSettlement;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.payee.domain.Payee;
import com.budgetowl.payee.persistence.PayeeRepository;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transaction.service.TransactionLocks;
import com.budgetowl.transaction.service.TransactionService;
import com.budgetowl.transaction.service.TransactionView;
import com.budgetowl.transfer.service.TransferService;
import com.budgetowl.transfer.service.TransferService.PairRequest;
import com.budgetowl.transfer.service.TransferView;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Card payments and transfers between bank-linked accounts, matched after a sync (ADR-0082,
 * docs/features/bank-connections.md rule 28c).
 *
 * <p><b>Pairs automatically only when the match is mutual and unique</b> ({@link PairMatcher});
 * asks "Which account paid this?" when it is not; shows a card payment with nothing to match as
 * waiting. Every pair goes through {@link TransferService#pair}, the hand pairing of rule 12, so
 * its guards and the {@code V15} trigger apply unchanged; a pair made on a card then settles the
 * card as an import's card-payment pairing does (file-import.md rule 13).
 *
 * <p><b>Locks.</b> Every write takes the household's bank-linked accounts {@code FOR UPDATE} in
 * Java UUID order first, then the rows ({@link TransactionLocks}), then what the card payment
 * touches (debts, then bills). Two syncs of two of the household's connections therefore match one
 * after the other, and the second finds the rows already paired.
 *
 * <p>Nothing here logs an amount, a name or a note: ids only.
 */
@Service
public class BankPairService {

    private static final Logger log = LoggerFactory.getLogger(BankPairService.class);

    /** How far back the matcher looks. Older rows are left to the hand pairing of rule 12. */
    static final int LOOKBACK_DAYS = 30;

    /** How long an automatic pair's notice shows unless dismissed. */
    static final Duration NOTICE_FOR = Duration.ofDays(14);

    /** The most of each kind the overview lists. */
    static final int MAXIMUM_LISTED = 50;

    /** What the person may answer about a row. */
    public enum Answer {
        /** This candidate is the other side: pair them. */
        PAIR,
        /** None of these: stop asking about this row. */
        NONE,
        /** A card payment from an account Nightjar Budget doesn't track. */
        OUTSIDE
    }

    /** One automatic pair, with both rows as the ledger shows them. */
    public record Notice(
            BankAutoPair pair, TransactionView out, TransactionView in, boolean card) {}

    /**
     * A question, with the row and its candidates as the ledger shows them; {@code transfer} for
     * "Transfer to {account}?" (one candidate, two bank accounts, amended 2026-12-30).
     */
    public record Question(
            TransactionView row, List<TransactionView> candidates, boolean transfer) {}

    /** A card payment waiting for its other side, or asked about once the window passed. */
    public record Waiting(TransactionView row, PairMatcher.Waiting state, LocalDate askFrom) {}

    public record Overview(List<Notice> paired, List<Question> questions, List<Waiting> waiting) {}

    /**
     * What {@link #overview} lists, counted as a client counts it: its {@code questions}, and the
     * {@code waiting} rows in the {@code ASK} state (0.9.0, "Needs you"'s summary).
     */
    public record QuestionCounts(int questions, int asks) {}

    /** What an answer did: the transfer it made, for {@link Answer#PAIR}. */
    public record Answered(Answer answer, UUID transferGroupId) {}

    private final MembershipService memberships;
    private final AccountRepository accounts;
    private final TransactionRepository transactions;
    private final BankAccountLinkRepository links;
    private final BankConnectionRepository connections;
    private final BankPairRowRepository rows;
    private final BankAutoPairRepository pairs;
    private final CardSettlementAllocationRepository settlements;
    private final BankRowAnswerRepository answers;
    private final PayeeRepository payees;
    private final TransactionService ledger;
    private final TransferService transfers;
    private final CardPaymentSettlement settlement;
    private final CardItemPaymentRepository cardItems;
    private final Clock clock;
    private final TransactionTemplate transaction;
    private final TransactionTemplate reading;

    /** Sixteen collaborators: the matcher reads the ledger and writes through three services. */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public BankPairService(
            MembershipService memberships,
            AccountRepository accounts,
            TransactionRepository transactions,
            BankAccountLinkRepository links,
            BankConnectionRepository connections,
            BankPairRowRepository rows,
            BankAutoPairRepository pairs,
            CardSettlementAllocationRepository settlements,
            BankRowAnswerRepository answers,
            PayeeRepository payees,
            TransactionService ledger,
            TransferService transfers,
            CardPaymentSettlement settlement,
            CardItemPaymentRepository cardItems,
            Clock clock,
            PlatformTransactionManager transactionManager) {
        this.memberships = memberships;
        this.accounts = accounts;
        this.transactions = transactions;
        this.links = links;
        this.connections = connections;
        this.rows = rows;
        this.pairs = pairs;
        this.settlements = settlements;
        this.answers = answers;
        this.payees = payees;
        this.ledger = ledger;
        this.transfers = transfers;
        this.settlement = settlement;
        this.cardItems = cardItems;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
        this.reading = new TransactionTemplate(transactionManager);
        this.reading.setReadOnly(true);
    }

    // ------------------------------------------------------------------------------- after a sync

    /**
     * Pairs what the sync made unambiguous. Called once a sync's rows are committed, outside its
     * transaction: a refusal here never undoes the sync, and is tried again on the next one.
     *
     * <p>The pairing acts for the member who asked for the sync, or, for a scheduled one, the
     * member who connected the bank; only while that person is still a member of this household who
     * may write. Anyone else pairs nothing.
     *
     * @param actorId who asked for the sync, or null for the schedule
     */
    public void afterSync(UUID householdId, UUID connectionId, UUID actorId) {
        UUID actor =
                actorId != null
                        ? actorId
                        : reading.execute(
                                status ->
                                        connections
                                                .findByIdAndHouseholdId(connectionId, householdId)
                                                .map(BankConnection::createdBy)
                                                .orElse(null));
        if (actor == null || !writesFor(actor, householdId)) {
            log.info(
                    "bank pairing not run householdId={} connectionId={} reason=no-writer",
                    householdId,
                    connectionId);
            return;
        }
        pairAutomatically(householdId, actor);
    }

    /**
     * One transaction per pair, each re-deciding under the account locks: a pair a concurrent sync
     * already made is no longer a candidate, and a pair that fails is the only one lost.
     */
    void pairAutomatically(UUID householdId, UUID actorId) {
        Outcome planned = reading.execute(status -> snapshot(householdId).outcome());
        if (planned == null) {
            return;
        }
        for (PairMatcher.Pair candidate : planned.automatic()) {
            try {
                transaction.executeWithoutResult(
                        status -> {
                            lockLinkedAccounts(householdId);
                            Snapshot now = snapshot(householdId);
                            now.outcome().automatic().stream()
                                    .filter(pair -> pair.key().equals(candidate.key()))
                                    .findFirst()
                                    .ifPresent(
                                            pair ->
                                                    make(
                                                            householdId,
                                                            actorId,
                                                            pair.out(),
                                                            pair.in(),
                                                            false,
                                                            now));
                        });
            } catch (RuntimeException failure) {
                // The type only: a message could quote a row.
                log.warn(
                        "bank pairing failed householdId={} transactionId={} type={}",
                        householdId,
                        candidate.out().id(),
                        failure.getClass().getSimpleName());
            }
        }
    }

    // ------------------------------------------------------------------------------- reading

    /**
     * The notices, questions and waiting card payments. Any member may read it; it writes nothing.
     */
    @Transactional(readOnly = true)
    public Overview overview(UUID actorId) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        Snapshot snapshot = snapshot(householdId);
        Outcome outcome = snapshot.outcome();

        List<BankAutoPair> recent =
                pairs.notices(householdId, clock.instant().minus(NOTICE_FOR)).stream()
                        .limit(MAXIMUM_LISTED)
                        .toList();
        Map<UUID, BankAutoPair> standing = new java.util.LinkedHashMap<>();
        Set<UUID> needed = new LinkedHashSet<>();
        for (BankAutoPair pair : recent) {
            List<Transaction> legs =
                    transactions.findTransferLegs(householdId, pair.transferGroupId());
            Set<UUID> ids = legs.stream().map(Transaction::id).collect(Collectors.toSet());
            if (legs.size() == 2
                    && ids.contains(pair.outTransactionId())
                    && ids.contains(pair.inTransactionId())) {
                standing.put(pair.id(), pair);
                needed.add(pair.outTransactionId());
                needed.add(pair.inTransactionId());
            }
        }
        List<PairMatcher.Question> asked =
                outcome.questions().stream().limit(MAXIMUM_LISTED).toList();
        for (PairMatcher.Question question : asked) {
            needed.add(question.row().id());
            question.candidates().forEach(row -> needed.add(row.id()));
        }
        List<PairMatcher.Unmatched> waiting =
                outcome.waiting().stream().limit(MAXIMUM_LISTED).toList();
        waiting.forEach(one -> needed.add(one.row().id()));

        Map<UUID, TransactionView> views = views(householdId, needed);
        List<Notice> notices = new ArrayList<>();
        for (BankAutoPair pair : standing.values()) {
            TransactionView out = views.get(pair.outTransactionId());
            TransactionView in = views.get(pair.inTransactionId());
            if (out != null && in != null) {
                boolean card =
                        isCard(householdId, in.accountId())
                                && !isCard(householdId, out.accountId());
                notices.add(new Notice(pair, out, in, card));
            }
        }
        List<Question> questions = new ArrayList<>();
        for (PairMatcher.Question question : asked) {
            questions.add(
                    new Question(
                            views.get(question.row().id()),
                            question.candidates().stream().map(row -> views.get(row.id())).toList(),
                            question.transfer()));
        }
        List<Waiting> unmatched = new ArrayList<>();
        for (PairMatcher.Unmatched one : waiting) {
            unmatched.add(
                    new Waiting(
                            views.get(one.row().id()),
                            one.state(),
                            one.row().date().plusDays(PairMatcher.WINDOW_DAYS + 1L)));
        }
        return new Overview(List.copyOf(notices), List.copyOf(questions), List.copyOf(unmatched));
    }

    /**
     * How many of the matcher's questions are open: "Which account paid this?" and card payments
     * asked about once the wait is over. Counted with "Same one?" in the one "Needs you" count (the
     * check-in's step 1 and Home's check-in card).
     *
     * @param householdId already resolved from the caller's verified membership
     */
    @Transactional(readOnly = true)
    public int needsYou(UUID householdId) {
        Outcome outcome = snapshot(householdId).outcome();
        long asks =
                outcome.waiting().stream()
                        .filter(one -> one.state() == PairMatcher.Waiting.ASK)
                        .count();
        return Math.toIntExact(
                Math.min(MAXIMUM_LISTED, outcome.questions().size())
                        + Math.min(MAXIMUM_LISTED, asks));
    }

    /**
     * {@link #overview}'s questions and card-payment asks, counted from the same matcher outcome
     * and cut at the same {@code MAXIMUM_LISTED} before counting, so the figure is exactly what the
     * list shows. Any member; writes nothing.
     */
    @Transactional(readOnly = true)
    public QuestionCounts counts(UUID actorId) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        Outcome outcome = snapshot(householdId).outcome();
        long asks =
                outcome.waiting().stream()
                        .limit(MAXIMUM_LISTED)
                        .filter(one -> one.state() == PairMatcher.Waiting.ASK)
                        .count();
        return new QuestionCounts(
                Math.min(MAXIMUM_LISTED, outcome.questions().size()), Math.toIntExact(asks));
    }

    // ------------------------------------------------------------------------------- writing

    /**
     * Undo of a matched pair: both rows become ordinary again exactly as they were (payee and
     * category back, V69), what the card payment settled is taken back, and the two rows are never
     * paired automatically again.
     *
     * @throws com.budgetowl.common.ForbiddenException {@code read-only-role}
     * @throws NotFoundException for a pair that is not this household's, or already undone
     * @throws ConflictException {@code bank-pair-changed} when the transfer was split, deleted or
     *     paid more items since; {@code stale-version} as for a split
     */
    @Transactional
    public void undo(UUID actorId, UUID pairId) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        BankAutoPair found =
                pairs.findByIdAndHouseholdId(pairId, householdId)
                        .filter(pair -> pair.undoneAt().isEmpty())
                        .orElseThrow(() -> new NotFoundException("no such match"));

        // Accounts first, in UUID order, then the rows, then the record: the order every writer
        // here takes them in.
        lockAccountsOf(householdId, List.of(found.outTransactionId(), found.inTransactionId()));
        TransactionLocks.lockInOrder(
                transactions,
                householdId,
                List.of(found.outTransactionId(), found.inTransactionId()));
        BankAutoPair pair =
                pairs.findByIdAndHouseholdIdForUpdate(pairId, householdId)
                        .filter(held -> held.undoneAt().isEmpty())
                        .orElseThrow(() -> new NotFoundException("no such match"));

        List<Transaction> legs = transactions.findTransferLegs(householdId, pair.transferGroupId());
        Set<UUID> ids = legs.stream().map(Transaction::id).collect(Collectors.toSet());
        if (legs.size() != 2
                || !ids.contains(pair.outTransactionId())
                || !ids.contains(pair.inTransactionId())) {
            throw changed();
        }
        List<UUID> held = cardItems.allocationIdsOf(householdId, pair.inTransactionId());
        // Only what the match's settlement paid: anything paid with it since is somebody's. The
        // split below takes these back itself.
        List<UUID> made = settlements.allocationIdsOf(householdId, pair.transferGroupId());
        if (!made.containsAll(held)) {
            throw changed();
        }
        long version = legs.stream().mapToLong(Transaction::version).sum();
        transfers.split(actorId, pair.transferGroupId(), version);
        pair.undo(clock.instant());
        pairs.saveAndFlush(pair);
        log.info(
                "bank pair undone householdId={} autoPairId={} transferGroupId={} byUserId={}",
                householdId,
                pair.id(),
                pair.transferGroupId(),
                actorId);
    }

    /**
     * Hides automatic pairs' notices: the batched line on Home. The pairs stand. An id that is not
     * this household's is skipped, never evidence of anything.
     */
    @Transactional
    public void dismiss(UUID actorId, java.util.Collection<UUID> pairIds) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        for (UUID pairId : new TreeSet<>(pairIds)) {
            pairs.findByIdAndHouseholdIdForUpdate(pairId, householdId)
                    .ifPresent(
                            pair -> {
                                pair.dismiss(clock.instant());
                                pairs.saveAndFlush(pair);
                            });
        }
    }

    /**
     * The person's one tap. The question or waiting row is re-derived under the account locks; one
     * that changed since it was shown is {@code 409 bank-pair-stale}. A choice is paired exactly as
     * an automatic pair is; afterwards whatever it made unambiguous is paired too.
     *
     * @param withTransactionId the candidate chosen, for {@link Answer#PAIR}; otherwise ignored
     * @throws NotFoundException for a row that is not this household's
     */
    public Answered answer(
            UUID actorId, UUID transactionId, Answer answer, UUID withTransactionId) {
        UUID householdId =
                reading.execute(
                        status -> {
                            UUID household =
                                    memberships.requireWriteAccess(actorId).household().id();
                            transactions
                                    .findByIdAndHouseholdId(transactionId, household)
                                    .orElseThrow(
                                            () -> new NotFoundException("no such transaction"));
                            return household;
                        });
        Answered done =
                transaction.execute(
                        status -> {
                            // Re-checked inside the writing transaction: the role may have changed.
                            memberships.requireWriteAccess(actorId);
                            lockLinkedAccounts(householdId);
                            Snapshot now = snapshot(householdId);
                            return switch (answer) {
                                case PAIR ->
                                        choose(
                                                householdId,
                                                actorId,
                                                transactionId,
                                                withTransactionId,
                                                now);
                                case NONE ->
                                        remember(
                                                householdId,
                                                actorId,
                                                transactionId,
                                                BankRowAnswer.Kind.NONE,
                                                now);
                                case OUTSIDE ->
                                        remember(
                                                householdId,
                                                actorId,
                                                transactionId,
                                                BankRowAnswer.Kind.OUTSIDE,
                                                now);
                            };
                        });
        pairAutomatically(householdId, actorId);
        return done;
    }

    /**
     * Takes back a remembered answer: the row is matched and asked about again.
     *
     * @throws NotFoundException when the row is not this household's or has no answer
     */
    @Transactional
    public void forget(UUID actorId, UUID transactionId) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        transactions
                .findByIdAndHouseholdId(transactionId, householdId)
                .orElseThrow(() -> new NotFoundException("no such transaction"));
        if (answers.forget(householdId, transactionId) == 0) {
            throw new NotFoundException("no answer for this transaction");
        }
        log.info(
                "bank row answer forgotten householdId={} transactionId={} byUserId={}",
                householdId,
                transactionId,
                actorId);
    }

    // ------------------------------------------------------------------------------- internals

    private Answered choose(
            UUID householdId, UUID actorId, UUID transactionId, UUID withId, Snapshot now) {
        if (withId == null) {
            throw stale();
        }
        PairMatcher.Question question =
                now.outcome().questionAbout(transactionId).orElseThrow(BankPairService::stale);
        Row chosen =
                question.candidates().stream()
                        .filter(row -> row.id().equals(withId))
                        .findFirst()
                        .orElseThrow(BankPairService::stale);
        Row row = question.row();
        Row out = row.arriving() ? chosen : row;
        Row in = out == row ? chosen : row;
        UUID group = make(householdId, actorId, out, in, true, now);
        return new Answered(Answer.PAIR, group);
    }

    private Answered remember(
            UUID householdId,
            UUID actorId,
            UUID transactionId,
            BankRowAnswer.Kind kind,
            Snapshot now) {
        boolean asked = now.outcome().questionAbout(transactionId).isPresent();
        // "Paid from an account Nightjar Budget doesn't track?" is about money arriving on a card;
        // a bank's side waiting for its card (amended 2026-12-30) is never answered that way.
        boolean cardWaiting =
                now.outcome()
                        .waitingFor(transactionId)
                        .filter(one -> one.row().arriving())
                        .isPresent();
        // Nor is "None of these": a bank's side waiting for its card is asked nothing, and
        // remembering it would leave the card's side to be asked "paid from outside" later.
        if (kind == BankRowAnswer.Kind.OUTSIDE ? !cardWaiting : !(asked || cardWaiting)) {
            throw stale();
        }
        answers.saveAndFlush(BankRowAnswer.of(householdId, transactionId, kind));
        log.info(
                "bank row answered householdId={} transactionId={} answer={} byUserId={}",
                householdId,
                transactionId,
                kind,
                actorId);
        return new Answered(kind == BankRowAnswer.Kind.NONE ? Answer.NONE : Answer.OUTSIDE, null);
    }

    /**
     * Pairs two rows through the hand pairing, records the match, and settles a card the way an
     * import's card-payment pairing does: the card leg pays the card's unpaid items oldest first,
     * and the debt payment and bill follow, dated on the card leg. The caller holds the account
     * locks.
     */
    private UUID make(
            UUID householdId, UUID actorId, Row out, Row in, boolean chosen, Snapshot now) {
        TransactionLocks.lockInOrder(transactions, householdId, List.of(out.id(), in.id()));
        // A query after the lock, as rule 30's claim does: anything that took either row since the
        // snapshot (a plan link, a reconciliation, a card item paid) has committed and shows here.
        if (rows.stillCandidates(
                                householdId,
                                now.accounts().keySet(),
                                LocalDate.now(clock).minusDays(LOOKBACK_DAYS),
                                List.of(out.id(), in.id()))
                        .size()
                != 2) {
            throw stale();
        }
        Transaction leaving =
                transactions
                        .findByIdAndHouseholdId(out.id(), householdId)
                        .orElseThrow(BankPairService::stale);
        Transaction arriving =
                transactions
                        .findByIdAndHouseholdId(in.id(), householdId)
                        .orElseThrow(BankPairService::stale);
        TransferView paired =
                transfers.pair(
                        actorId,
                        leaving.id(),
                        new PairRequest(arriving.id(), leaving.version(), arriving.version()));
        UUID groupId = paired.id();
        BankAutoPair made =
                pairs.saveAndFlush(
                        BankAutoPair.of(householdId, groupId, leaving.id(), arriving.id(), chosen));

        Account to = now.accounts().get(arriving.accountId());
        Account from = now.accounts().get(leaving.accountId());
        int items = 0;
        if (to != null && from != null && CardPaymentSettlement.applies(from, to)) {
            // The one settlement every card payment made by pairing takes.
            Transaction cardLeg =
                    transactions
                            .findByIdAndHouseholdId(arriving.id(), householdId)
                            .orElseThrow(BankPairService::stale);
            items =
                    settlement
                            .settle(actorId, householdId, to, cardLeg, from.id())
                            .allocations()
                            .size();
        }
        log.info(
                "bank rows paired householdId={} autoPairId={} transferGroupId={} chosen={}"
                        + " byUserId={} items={}",
                householdId,
                made.id(),
                groupId,
                chosen,
                actorId,
                items);
        return groupId;
    }

    /** What the matcher sees: the open linked accounts and the rows that may take part. */
    record Snapshot(Map<UUID, Account> accounts, Outcome outcome) {}

    Snapshot snapshot(UUID householdId) {
        List<BankAccountLink> householdLinks = links.findAllByHouseholdId(householdId);
        Set<UUID> linked =
                householdLinks.stream()
                        .map(BankAccountLink::accountId)
                        .collect(Collectors.toCollection(TreeSet::new));
        Map<UUID, Account> open =
                linked.isEmpty()
                        ? Map.of()
                        : accounts.findAllByHouseholdIdAndIdIn(householdId, linked).stream()
                                .filter(account -> !account.isArchived())
                                .collect(Collectors.toMap(Account::id, Function.identity()));
        LocalDate today = LocalDate.now(clock);
        if (open.isEmpty()) {
            return new Snapshot(open, new Outcome(List.of(), List.of(), List.of()));
        }
        List<Transaction> found =
                rows.candidates(householdId, open.keySet(), today.minusDays(LOOKBACK_DAYS));
        Set<UUID> payeeIds = new HashSet<>();
        found.forEach(row -> row.payeeId().ifPresent(payeeIds::add));
        Map<UUID, String> names =
                payeeIds.isEmpty()
                        ? Map.of()
                        : payees.findAllByHouseholdIdAndIdIn(householdId, payeeIds).stream()
                                .collect(Collectors.toMap(Payee::id, Payee::name));
        // A last four names an account only when no other account of the household shares it:
        // archived, unlinked and kept by hand included, so a hand-kept card with the same four
        // makes the digits ambiguous.
        Map<String, Long> fours =
                accounts.findEveryByHouseholdId(householdId).stream()
                        .map(Account::lastFour)
                        .flatMap(Optional::stream)
                        .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
        List<PairMatcher.LinkedCard> cards = linkedCards(open, householdLinks, fours);
        List<Row> candidates = new ArrayList<>(found.size());
        for (Transaction row : found) {
            Account account = open.get(row.accountId());
            String lastFour =
                    account.lastFour()
                            .filter(four -> fours.getOrDefault(four, 0L) == 1)
                            .orElse(null);
            String text =
                    String.join(
                            " ", row.payeeId().map(names::get).orElse(""), row.note().orElse(""));
            candidates.add(
                    new Row(
                            row.id(),
                            account.id(),
                            account.isCard(),
                            account.currency().getCurrencyCode(),
                            row.amount(),
                            row.date(),
                            text,
                            row.categoryId().isPresent(),
                            lastFour));
        }
        Set<RowPair> refused = new HashSet<>();
        if (!found.isEmpty()) {
            for (BankAutoPair pair :
                    pairs.naming(householdId, found.stream().map(Transaction::id).toList())) {
                refused.add(RowPair.of(pair.outTransactionId(), pair.inTransactionId()));
            }
        }
        return new Snapshot(open, PairMatcher.match(candidates, refused, today, cards));
    }

    /**
     * The open linked cards as a bank's line may name them (amended 2026-12-30): the card's own
     * name, the bank's name for the account, and the bank's name itself only when no linked account
     * that is not a card is at the same bank; the last four only when no other account has them.
     */
    private static List<PairMatcher.LinkedCard> linkedCards(
            Map<UUID, Account> open, List<BankAccountLink> links, Map<String, Long> fours) {
        Set<String> nonCardBanks = new HashSet<>();
        for (BankAccountLink link : links) {
            Account account = open.get(link.accountId());
            if (account != null && !account.isCard() && link.bankName() != null) {
                nonCardBanks.add(link.bankName().strip().toUpperCase(java.util.Locale.ROOT));
            }
        }
        List<PairMatcher.LinkedCard> cards = new ArrayList<>();
        for (BankAccountLink link : links) {
            Account account = open.get(link.accountId());
            if (account == null || !account.isCard()) {
                continue;
            }
            List<String> names = new ArrayList<>();
            names.add(account.name());
            if (link.accountName() != null) {
                names.add(link.accountName());
            }
            if (link.bankName() != null
                    && !nonCardBanks.contains(
                            link.bankName().strip().toUpperCase(java.util.Locale.ROOT))) {
                names.add(link.bankName());
            }
            cards.add(
                    new PairMatcher.LinkedCard(
                            account.currency().getCurrencyCode(),
                            names,
                            account.lastFour()
                                    .filter(four -> fours.getOrDefault(four, 0L) == 1)
                                    .orElse(null)));
        }
        return List.copyOf(cards);
    }

    /** The household's bank-linked accounts, {@code FOR UPDATE}, in Java UUID order. */
    private void lockLinkedAccounts(UUID householdId) {
        for (UUID accountId :
                lockOrder(
                        links.findAllByHouseholdId(householdId).stream()
                                .map(BankAccountLink::accountId)
                                .toList())) {
            accounts.findByIdAndHouseholdIdForUpdate(accountId, householdId);
        }
    }

    /** These rows' accounts, {@code FOR UPDATE}, in Java UUID order. */
    private void lockAccountsOf(UUID householdId, List<UUID> transactionIds) {
        List<UUID> accountIds = new ArrayList<>();
        transactions
                .accountsOf(householdId, transactionIds)
                .forEach(row -> accountIds.add(row.accountId()));
        for (UUID accountId : lockOrder(accountIds)) {
            accounts.findByIdAndHouseholdIdForUpdate(accountId, householdId);
        }
    }

    /**
     * The order accounts are locked in: Java's {@link UUID} order, each once, which every writer
     * that locks accounts shares ({@code TransactionLocks}, {@code BankLockOrderTest}).
     */
    public static List<UUID> lockOrder(java.util.Collection<UUID> accountIds) {
        return List.copyOf(new TreeSet<>(accountIds));
    }

    private Map<UUID, TransactionView> views(UUID householdId, Set<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<Transaction> found = transactions.findAllByHouseholdIdAndIdIn(householdId, ids);
        Map<UUID, TransactionView> byId = new HashMap<>();
        ledger.rowsOf(householdId, found).forEach(view -> byId.put(view.id(), view));
        return byId;
    }

    private boolean isCard(UUID householdId, UUID accountId) {
        return accounts.findByIdAndHouseholdId(accountId, householdId)
                .map(Account::isCard)
                .orElse(false);
    }

    private boolean writesFor(UUID actorId, UUID householdId) {
        Optional<HouseholdMember> membership = reading.execute(status -> memberships.find(actorId));
        return membership != null
                && membership.isPresent()
                && membership.get().household().id().equals(householdId)
                && membership.get().role().canWrite();
    }

    private static ConflictException stale() {
        return new ConflictException(
                ErrorCode.BANK_PAIR_STALE, "the match changed since it was read");
    }

    private static ConflictException changed() {
        return new ConflictException(
                ErrorCode.BANK_PAIR_CHANGED, "the matched transfer changed since it was made");
    }
}
