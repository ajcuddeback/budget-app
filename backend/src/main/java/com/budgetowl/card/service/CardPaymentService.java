package com.budgetowl.card.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bankmatch.service.BankRows;
import com.budgetowl.bankmatch.service.ClaimedRows;
import com.budgetowl.card.domain.CardPaymentGroup;
import com.budgetowl.card.persistence.CardPaymentGroupRepository;
import com.budgetowl.common.AmountText;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionRepository;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * <b>Pay a card</b>: one account's money into one to five cards in one database transaction
 * (docs/features/money-flow.md, "Pay a card"; ADR-0058).
 *
 * <p>Each card gets its own transfer, allocated exactly as an untouched <b>Pay from</b> allocates
 * (oldest unpaid items first), through the same {@link CardService#recordPayment}. Two or more
 * cards add a {@link CardPaymentGroup} row that every leg points at, so one bank line can later be
 * matched to the lump sum (#65). The debt payment and the bill follow in {@link
 * CardPaymentEffects}, the same code <b>Pay from</b> runs.
 *
 * <p><b>All or nothing</b>: every check is made, and every card locked, before anything is written,
 * and a failure after that rolls the transaction back, so no card is paid unless all are.
 *
 * <p><b>Cards are locked in id order</b> before any allocation, so two lump sums sharing cards
 * queue rather than deadlock, and the second finds the items the first paid already paid. Every
 * account is resolved through the caller's household: another household's is a {@code 404}, whether
 * or not it exists. A {@code VIEWER} writes nothing.
 */
@Service
public class CardPaymentService {

    /** The most cards one lump sum may cover. */
    public static final int MAXIMUM_CARDS = 5;

    private static final Logger log = LoggerFactory.getLogger(CardPaymentService.class);

    private final MembershipService memberships;
    private final AccountRepository accounts;
    private final CardService cards;
    private final CardPaymentEffects effects;
    private final CardPaymentGroupRepository groups;
    private final TransactionRepository transactions;

    private final BankRows bankRows;

    private final CardPaymentRepeats repeats;

    public CardPaymentService(
            MembershipService memberships,
            AccountRepository accounts,
            CardService cards,
            CardPaymentEffects effects,
            CardPaymentGroupRepository groups,
            TransactionRepository transactions,
            BankRows bankRows,
            CardPaymentRepeats repeats) {
        this.repeats = repeats;
        this.bankRows = bankRows;
        this.memberships = memberships;
        this.accounts = accounts;
        this.cards = cards;
        this.effects = effects;
        this.groups = groups;
        this.transactions = transactions;
    }

    /**
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException for any account that is not this household's
     * @throws ConflictException {@code account-archived}
     * @throws InvalidRequestException {@code validation-failed} naming the field, with reason
     *     {@code card-count} (none, or more than five), {@code duplicate-card}, {@code not-a-card},
     *     {@code source-is-card}, {@code same-account} or {@code currency-mismatch}; a card's
     *     planned extra fields that disagree ({@code part-without-planned-extra}, {@code
     *     count-extra-contradicts}); {@code planned-extra-link-invalid} (#172) for a count the
     *     planned extra refuses, which writes nothing
     */
    @Transactional
    public LumpSumView pay(UUID actorId, NewLumpSum requested) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();

        List<NewLumpSum.Line> lines = requested.cards();
        if (lines.isEmpty() || lines.size() > MAXIMUM_CARDS) {
            throw invalid("cards", "card-count", "pay one to " + MAXIMUM_CARDS + " cards");
        }
        Set<UUID> ids = new HashSet<>();
        for (NewLumpSum.Line line : lines) {
            if (line.accountId() == null || !ids.add(line.accountId())) {
                throw invalid("cards", "duplicate-card", "a card is paid once in a lump sum");
            }
            requireWholeLink(line);
        }

        // Every id through the household first: another household's, or none, is a 404 before
        // anything else is said about the request.
        Account from =
                accounts.findByIdAndHouseholdId(requested.fromAccountId(), householdId)
                        .orElseThrow(() -> new NotFoundException("no such account"));
        Map<UUID, Account> found = new HashMap<>();
        for (Account account : accounts.findAllByHouseholdIdAndIdIn(householdId, ids)) {
            found.put(account.id(), account);
        }
        if (found.size() != ids.size()) {
            throw new NotFoundException("no such account");
        }
        if (ids.contains(from.id())) {
            throw invalid("fromAccountId", "same-account", "a card is not paid from itself");
        }
        if (from.isCard()) {
            throw invalid("fromAccountId", "source-is-card", "a card is not paid from a card");
        }
        for (Account account : found.values()) {
            if (!account.isCard()) {
                throw invalid("cards", "not-a-card", "only a card can be paid");
            }
        }

        // Locked in id order, before anything is written (cards, then debts, then bills).
        Map<UUID, Account> locked = new HashMap<>();
        for (UUID id : new TreeSet<>(ids)) {
            locked.put(
                    id,
                    accounts.findByIdAndHouseholdIdForUpdate(id, householdId)
                            .orElseThrow(() -> new NotFoundException("no such account")));
        }
        requireOpen(from);
        List<Money> amounts = new ArrayList<>(lines.size());
        Money total = null;
        for (int i = 0; i < lines.size(); i++) {
            Account card = locked.get(lines.get(i).accountId());
            requireOpen(card);
            if (!from.currency().equals(card.currency())) {
                throw invalid("cards", "currency-mismatch", "a card is in another currency");
            }
            Money amount =
                    AmountText.parse(
                            lines.get(i).amount(),
                            card.currency(),
                            AmountText.Sign.POSITIVE,
                            "cards[" + i + "].amount");
            amounts.add(amount);
            total = total == null ? amount : total.plus(amount);
        }

        NewLumpSum.Origin origin = requested.origin();
        // An import's payment names no bank row, so only a person's can be a repeat.
        if (!requested.bankMatchTokens().isEmpty() && origin == null) {
            List<CardPaymentRepeats.Line> asked = new ArrayList<>(lines.size());
            for (int i = 0; i < lines.size(); i++) {
                asked.add(
                        new CardPaymentRepeats.Line(
                                lines.get(i).accountId(), amounts.get(i).amount(), List.of()));
            }
            Optional<List<CardPaymentRepeats.Made>> repeat =
                    repeats.find(
                            householdId,
                            from.id(),
                            requested.date(),
                            requested.note(),
                            asked,
                            bankRows.lockNamed(householdId, requested.bankMatchTokens()));
            if (repeat.isPresent()) {
                return alreadyPaid(repeat.get(), amounts, total);
            }
        }
        ClaimedRows rows =
                bankRows.claim(householdId, requested.bankMatchTokens(), requested.date());
        UUID groupId = null;
        if (lines.size() >= 2) {
            CardPaymentGroup group =
                    CardPaymentGroup.of(householdId, from.id(), requested.date(), total);
            if (origin != null) {
                group.importedAs(origin.externalId());
            }
            groupId = groups.saveAndFlush(group).id();
        }
        // The bank line is the first leaving leg's own identity, so the unique index on a
        // household's external ids covers a split too; a lump sum over several cards also stores
        // it on the group (the other legs cannot share it).

        List<CardPaymentEffects.Paid> paid = new ArrayList<>(lines.size());
        for (int i = 0; i < lines.size(); i++) {
            Account card = locked.get(lines.get(i).accountId());
            CardPaymentView payment =
                    cards.recordPayment(
                            actorId,
                            householdId,
                            card,
                            from,
                            amounts.get(i),
                            requested.date(),
                            List.of(),
                            requested.note(),
                            origin == null ? null : origin.batchId(),
                            origin != null && i == 0 ? origin.externalId() : null,
                            rows);
            if (groupId != null) {
                for (Transaction leg :
                        transactions.findTransferLegs(householdId, payment.transferGroupId())) {
                    leg.inCardPaymentGroup(groupId);
                    transactions.saveAndFlush(leg);
                }
            }
            paid.add(
                    new CardPaymentEffects.Paid(
                            card,
                            payment.transferGroupId(),
                            payment.amount(),
                            payment.date(),
                            from.id()));
        }

        rows.requireAllUsed();
        Map<UUID, CardPaymentExtras.Requested> requestedExtras = new HashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            NewLumpSum.Line line = lines.get(i);
            if (line.plannedExtraId() != null || line.countExtra() != null) {
                requestedExtras.put(
                        paid.get(i).transferGroupId(),
                        new CardPaymentExtras.Requested(
                                line.plannedExtraId(), line.plannedExtraPart(), line.countExtra()));
            }
        }
        List<CardPaymentEffects.Effects> done =
                effects.apply(actorId, householdId, paid, requestedExtras);
        List<LumpSumView.Paid> views = new ArrayList<>(lines.size());
        for (int i = 0; i < lines.size(); i++) {
            CardPaymentEffects.Paid each = paid.get(i);
            CardPaymentEffects.Effects result = done.get(i);
            views.add(
                    new LumpSumView.Paid(
                            each.card().id(),
                            each.transferGroupId(),
                            each.amount(),
                            result.debtPaymentId(),
                            result.debtNotUpdated(),
                            result.billPaid(),
                            result.counted()));
        }
        log.info(
                "cards paid householdId={} groupId={} cards={} fromAccountId={} byUserId={}",
                householdId,
                groupId,
                lines.size(),
                from.id(),
                actorId);
        return new LumpSumView(groupId, total, views);
    }

    /** A repeated request's answer: the lump sum as it stands. */
    private static LumpSumView alreadyPaid(
            List<CardPaymentRepeats.Made> made, List<Money> amounts, Money total) {
        List<LumpSumView.Paid> views = new ArrayList<>(made.size());
        for (int i = 0; i < made.size(); i++) {
            CardPaymentRepeats.Made each = made.get(i);
            views.add(
                    new LumpSumView.Paid(
                            each.cardLeg().accountId(),
                            each.cardLeg().transferGroupId().orElseThrow(),
                            amounts.get(i),
                            each.debtPaymentId(),
                            null,
                            each.bill(),
                            null));
        }
        return new LumpSumView(
                made.getFirst().cardLeg().cardPaymentGroupId().orElse(null), total, views);
    }

    /**
     * A card's planned extra fields say one thing (#172): a part needs the planned extra it counts
     * toward, and {@code countExtra} agrees with whether one is named.
     */
    private static void requireWholeLink(NewLumpSum.Line line) {
        if (line.plannedExtraPart() != null && line.plannedExtraId() == null) {
            throw invalid(
                    "plannedExtraId",
                    "part-without-planned-extra",
                    "a planned extra part needs the planned extra it counts toward");
        }
        if (Boolean.TRUE.equals(line.countExtra()) && line.plannedExtraId() == null) {
            throw invalid(
                    "plannedExtraId",
                    "part-without-planned-extra",
                    "counting toward a planned extra needs the planned extra");
        }
        if (Boolean.FALSE.equals(line.countExtra()) && line.plannedExtraId() != null) {
            throw invalid(
                    "countExtra",
                    "count-extra-contradicts",
                    "a payment that does not count names no planned extra");
        }
    }

    private static void requireOpen(Account account) {
        if (account.isArchived()) {
            throw new ConflictException(
                    ErrorCode.ACCOUNT_ARCHIVED,
                    "the account is archived; un-archive it to record against it");
        }
    }

    private static InvalidRequestException invalid(String field, String reason, String message) {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED, message, Map.of("field", field, "reason", reason));
    }
}
