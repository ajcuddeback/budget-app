package com.budgetowl.card.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.account.service.AccountService;
import com.budgetowl.account.service.AccountView;
import com.budgetowl.bankmatch.service.BankRows;
import com.budgetowl.bankmatch.service.ClaimedRows;
import com.budgetowl.card.domain.CardItemPayment;
import com.budgetowl.card.domain.CardItems;
import com.budgetowl.card.domain.CardsDue;
import com.budgetowl.card.domain.CreditUsage;
import com.budgetowl.card.persistence.CardItemPaymentRepository;
import com.budgetowl.card.persistence.CardItemRow;
import com.budgetowl.card.persistence.CardPaymentRow;
import com.budgetowl.category.domain.Category;
import com.budgetowl.category.domain.CategoryKind;
import com.budgetowl.category.persistence.CategoryRepository;
import com.budgetowl.category.service.CategoryService;
import com.budgetowl.common.AmountText;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.InvalidRequestException;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.debt.domain.Debt;
import com.budgetowl.debt.persistence.DebtRepository;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.payee.domain.Payee;
import com.budgetowl.payee.persistence.PayeeRepository;
import com.budgetowl.transaction.domain.CardCharge;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.domain.TransactionStatus;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transaction.service.TransactionService;
import com.budgetowl.transaction.service.TransactionView;
import com.budgetowl.transfer.service.NewTransfer;
import com.budgetowl.transfer.service.TransferService;
import com.budgetowl.transfer.service.TransferView;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * A credit card's items and payments (docs/features/money-flow.md, "Card items").
 *
 * <p>Scoped and role-checked as everywhere: the household comes from the caller's membership, every
 * id is resolved through it, and an account that is not this household's card is a {@code 404}
 * whether or not it exists. A {@code VIEWER} reads the page and writes nothing.
 *
 * <p><b>Pay from writes one transfer</b> (ADR-0033) through {@link TransferService}, and then says
 * which items its card leg paid. It takes the card's row lock first, so two payments of the same
 * items queue and the second finds them paid. Nothing here logs an amount, a name or a note.
 */
@Service
public class CardService {

    /** The most unpaid items the page lists, and the most one payment may tick. */
    public static final int MAXIMUM_ITEMS = 200;

    /**
     * How far back reminders look. A reminder is due five days after an item's date; a week covers
     * that in every time zone, and older items have had theirs.
     */
    static final int REMINDER_WINDOW_DAYS = 7;

    /** How many recent payments the page lists. */
    public static final int RECENT_PAYMENTS = 20;

    /** The category a logged charge is filed under, made the first time it is needed. */
    static final String INTEREST_AND_FEES = "Interest & fees";

    private static final Logger log = LoggerFactory.getLogger(CardService.class);

    private final MembershipService memberships;
    private final AccountService accountService;
    private final AccountRepository accounts;
    private final CardItemPaymentRepository cardItems;
    private final TransferService transfers;
    private final TransactionRepository transactions;
    private final TransactionService ledger;
    private final CategoryRepository categories;
    private final PayeeRepository payees;
    private final DebtRepository debts;
    private final CardPaymentEffects effects;
    private final CardDebtLinks debtLinks;
    private final CardUsageService usage;
    private final Clock clock;

    private final BankRows bankRows;

    private final CardPaymentRepeats repeats;

    private final CardPaymentExtras extras;

    public CardService(
            MembershipService memberships,
            AccountService accountService,
            AccountRepository accounts,
            CardItemPaymentRepository cardItems,
            TransferService transfers,
            TransactionRepository transactions,
            TransactionService ledger,
            CategoryRepository categories,
            PayeeRepository payees,
            DebtRepository debts,
            CardPaymentEffects effects,
            CardDebtLinks debtLinks,
            CardUsageService usage,
            Clock clock,
            BankRows bankRows,
            CardPaymentRepeats repeats,
            CardPaymentExtras extras) {
        this.extras = extras;
        this.repeats = repeats;
        this.bankRows = bankRows;
        this.memberships = memberships;
        this.accountService = accountService;
        this.accounts = accounts;
        this.cardItems = cardItems;
        this.transfers = transfers;
        this.transactions = transactions;
        this.ledger = ledger;
        this.categories = categories;
        this.payees = payees;
        this.debts = debts;
        this.effects = effects;
        this.debtLinks = debtLinks;
        this.usage = usage;
        this.clock = clock;
    }

    /**
     * The household's unpaid card items from the last {@value #REMINDER_WINDOW_DAYS} days, for the
     * phone's reminders (money-flow.md, "Card reminders"). Any member may read them: a page of this
     * card's already shows a member every one.
     */
    @Transactional(readOnly = true)
    public List<CardReminder> reminders(UUID actorId) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        return cardItems
                .unpaidItemsSince(
                        householdId,
                        LocalDate.now(clock).minusDays(REMINDER_WINDOW_DAYS),
                        PageRequest.of(0, MAXIMUM_ITEMS))
                .stream()
                .map(row -> new CardReminder(row.transactionId(), row.accountId(), row.date()))
                .toList();
    }

    /** The card's page. Any member may read it. */
    @Transactional(readOnly = true)
    public CardView card(UUID actorId, UUID cardId) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        UUID householdId = membership.household().id();
        Account card = requireCard(cardId, householdId);
        AccountView account = accountService.get(actorId, card.id());

        java.util.Currency currency = card.currency();
        Money owed = account.balance().negated();
        BigDecimal limit = card.cardTerms().creditLimit();
        CreditUsage used =
                usage.usage(householdId, owed, limit == null ? null : Money.of(limit, currency));

        List<CardItemRow> unpaid =
                cardItems.unpaidItems(
                        householdId,
                        card.id(),
                        CardItems.since(card),
                        PageRequest.of(0, MAXIMUM_ITEMS + 1));
        boolean truncated = unpaid.size() > MAXIMUM_ITEMS;
        List<CardItemRow> shown = truncated ? unpaid.subList(0, MAXIMUM_ITEMS) : unpaid;
        Map<UUID, String> payeeNames = payeeNames(householdId, shown);
        List<CardView.Item> items = new ArrayList<>(shown.size());
        for (CardItemRow row : shown) {
            items.add(
                    new CardView.Item(
                            row.id(),
                            row.date(),
                            row.payeeId() == null ? null : payeeNames.get(row.payeeId()),
                            row.note(),
                            row.charge(),
                            Money.of(row.amount(), currency),
                            Money.of(row.owed(), currency)));
        }

        BigDecimal itemsTotal =
                orZero(cardItems.itemsTotal(householdId, card.id(), CardItems.since(card)));
        BigDecimal paidOfItems = orZero(cardItems.paidOfItems(householdId, card.id()));
        Money unpaidTotal = Money.of(itemsTotal.negate().subtract(paidOfItems), currency);

        LocalDate today = LocalDate.now(clock);
        YearMonth thisMonth = YearMonth.from(today);
        Integer dueDay = card.cardTerms().dueDay();
        UUID ledgerDebtId =
                debts.findByHouseholdIdAndAccountIdAndBalanceFromAccountTrue(householdId, card.id())
                        .map(Debt::id)
                        .orElse(null);
        UUID paysDebtId =
                ledgerDebtId != null
                        ? ledgerDebtId
                        : debtLinks.manualDebt(householdId, card.id()).map(Debt::id).orElse(null);

        return new CardView(
                card.id(),
                card.name(),
                card.lastFour().orElse(null),
                card.isArchived(),
                owed,
                limit == null ? null : Money.of(limit, currency),
                used == null ? null : used.utilization(),
                card.cardTerms().statementDay(),
                card.cardTerms().dueDay(),
                card.cardTerms().apr(),
                unpaidTotal,
                cardItems.countUnpaidItems(householdId, card.id(), CardItems.since(card)),
                List.copyOf(items),
                truncated,
                payments(householdId, card),
                ledgerDebtId,
                paidIn(householdId, card, thisMonth),
                paidIn(householdId, card, thisMonth.minusMonths(1)),
                debtLinks.minimumPayment(householdId, card.id(), thisMonth).orElse(null),
                dueDay == null ? null : CardsDue.nextDueDate(today, dueDay),
                used,
                paysDebtId);
    }

    /**
     * The open cards whose payment is due within a week either way and not yet paid, for the weekly
     * check-in's Bills step ("Did you pay Amex?"). Any member may read it.
     *
     * <p>A card is asked about when it is open, owes money, has a due day, that due date fell in
     * the last {@link CardsDue#WINDOW_DAYS} days or falls in the next, and nothing has arrived on
     * it since {@link CardsDue#paidSince}. A card with no due day is never asked about. Nothing is
     * stored: the question comes back next week if it still applies.
     *
     * @param today the household's today
     */
    @Transactional(readOnly = true)
    public List<CardDue> cardsDue(UUID actorId, LocalDate today) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        List<CardDue> due = new ArrayList<>();
        for (Account card : accounts.findEveryByHouseholdId(householdId)) {
            if (!card.isCard() || card.isArchived()) {
                continue;
            }
            Integer dueDay = card.cardTerms().dueDay();
            if (dueDay == null) {
                continue;
            }
            LocalDate dueDate = CardsDue.dueDateNear(today, dueDay).orElse(null);
            if (dueDate == null) {
                continue;
            }
            Money owed = accountService.get(actorId, card.id()).balance().negated();
            if (!owed.isPositive()) {
                continue;
            }
            LocalDate since = CardsDue.paidSince(dueDate, today, card.cardTerms().statementDay());
            if (cardItems.paidSince(householdId, card.id(), since)) {
                continue;
            }
            due.add(
                    new CardDue(
                            card.id(),
                            card.name(),
                            dueDate,
                            owed,
                            debtLinks
                                    .minimumPayment(householdId, card.id(), YearMonth.from(today))
                                    .orElse(null)));
        }
        due.sort(Comparator.comparing(CardDue::dueDate).thenComparing(CardDue::accountId));
        return List.copyOf(due);
    }

    private Money paidIn(UUID householdId, Account card, YearMonth month) {
        return Money.of(
                orZero(
                        cardItems.paidBetween(
                                householdId, card.id(), month.atDay(1), month.atEndOfMonth())),
                card.currency());
    }

    /**
     * <b>Pay from</b>: one transfer into the card, and the items it paid.
     *
     * <p>The ticked items are paid in full. What the amount has left over goes to the oldest items
     * not ticked, in turn, so an item it reaches only in part is left unpaid showing what is still
     * owed; anything beyond every item is simply paid into the card.
     *
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException for a card, a source account or an item that is not this
     *     household's, or an item on another account
     * @throws ConflictException {@code account-archived}, or {@code card-item-paid} for a ticked
     *     item already paid
     * @throws InvalidRequestException {@code validation-failed} naming the field, with reason
     *     {@code same-account}, {@code currency-mismatch}, {@code not-a-card-item} or {@code
     *     items-exceed-amount}
     */
    @Transactional
    public CardPaymentResult pay(UUID actorId, UUID cardId, NewCardPayment requested) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        UUID householdId = membership.household().id();
        Account card =
                accounts.findByIdAndHouseholdIdForUpdate(cardId, householdId)
                        .filter(Account::isCard)
                        .orElseThrow(() -> new NotFoundException("no such card"));
        requireOpen(card);
        Account from =
                accounts.findByIdAndHouseholdId(requested.fromAccountId(), householdId)
                        .orElseThrow(() -> new NotFoundException("no such account"));
        if (from.id().equals(card.id())) {
            throw invalid("fromAccountId", "same-account", "a card is not paid from itself");
        }
        if (!from.currency().equals(card.currency())) {
            throw invalid(
                    "fromAccountId", "currency-mismatch", "the account is in another currency");
        }
        requireOpen(from);
        Money amount =
                AmountText.parse(
                        requested.amount(), card.currency(), AmountText.Sign.POSITIVE, "amount");

        if (!requested.bankMatchTokens().isEmpty()) {
            Optional<List<CardPaymentRepeats.Made>> repeat =
                    repeats.find(
                            householdId,
                            from.id(),
                            requested.date(),
                            requested.note(),
                            List.of(
                                    new CardPaymentRepeats.Line(
                                            card.id(), amount.amount(), requested.itemIds())),
                            bankRows.lockNamed(householdId, requested.bankMatchTokens()));
            if (repeat.isPresent()) {
                return alreadyPaid(repeat.get().getFirst(), card, from);
            }
        }
        ClaimedRows rows =
                bankRows.claim(householdId, requested.bankMatchTokens(), requested.date());
        CardPaymentView payment =
                recordPayment(
                        actorId,
                        householdId,
                        card,
                        from,
                        amount,
                        requested.date(),
                        requested.itemIds(),
                        requested.note(),
                        null,
                        null,
                        rows);
        rows.requireAllUsed();
        CardPaymentEffects.Effects done =
                effects.apply(
                                actorId,
                                householdId,
                                List.of(
                                        new CardPaymentEffects.Paid(
                                                card,
                                                payment.transferGroupId(),
                                                payment.amount(),
                                                payment.date(),
                                                from.id())))
                        .getFirst();
        return new CardPaymentResult(
                payment, done.debtPaymentId(), done.debtNotUpdated(), done.billPaid());
    }

    /** A repeated request's answer: the payment as it stands. */
    private static CardPaymentResult alreadyPaid(
            CardPaymentRepeats.Made made, Account card, Account from) {
        Transaction leg = made.cardLeg();
        return new CardPaymentResult(
                new CardPaymentView(
                        leg.transferGroupId().orElseThrow(),
                        leg.id(),
                        leg.date(),
                        Money.of(leg.amount(), card.currency()),
                        from.id(),
                        from.name(),
                        made.itemsPaid(),
                        null),
                made.debtPaymentId(),
                null,
                made.bill());
    }

    /**
     * The transfer into one card and the items it pays: what <b>Pay from</b> and each card of a
     * lump sum have in common, so the two allocate exactly alike (ticked items in full, then the
     * oldest unpaid ones in turn).
     *
     * <p>The caller has resolved the household from the caller's membership, <b>locked the card's
     * row</b> ({@code findByIdAndHouseholdIdForUpdate}), checked both accounts are open and in the
     * same currency, and parsed the amount. Writes no debt payment and marks no bill: that is
     * {@link CardPaymentEffects}, once for all the cards.
     *
     * @param itemIds the ticked items; none for a payment that ticks nothing
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public CardPaymentView recordPayment(
            UUID actorId,
            UUID householdId,
            Account card,
            Account from,
            Money amount,
            LocalDate date,
            List<UUID> itemIds,
            String note) {
        return recordPayment(
                actorId,
                householdId,
                card,
                from,
                amount,
                date,
                itemIds,
                note,
                null,
                null,
                ClaimedRows.none());
    }

    /**
     * The same, written by an import (docs/features/file-import.md rule 13): the transfer's legs
     * carry the batch, and the leaving leg the bank line's identity when it is not null.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public CardPaymentView recordPayment(
            UUID actorId,
            UUID householdId,
            Account card,
            Account from,
            Money amount,
            LocalDate date,
            List<UUID> itemIds,
            String note,
            UUID importBatchId,
            String externalId,
            ClaimedRows rows) {
        List<CardItemRow> ticked = ticked(householdId, card, itemIds);
        BigDecimal tickedOwed = BigDecimal.ZERO;
        for (CardItemRow row : ticked) {
            tickedOwed = tickedOwed.add(row.owed());
        }
        if (tickedOwed.compareTo(amount.amount()) > 0) {
            throw invalid("itemIds", "items-exceed-amount", "the ticks need more than the amount");
        }

        TransferView transfer =
                transfers.create(
                        actorId,
                        new NewTransfer(
                                from.id(),
                                card.id(),
                                date,
                                amount.amount().toPlainString(),
                                null,
                                note,
                                importBatchId,
                                externalId),
                        rows);
        Transaction leg = cardLeg(householdId, transfer.id(), card.id());

        long itemsPaid = 0;
        for (CardItemRow row : ticked) {
            cardItems.saveAndFlush(CardItemPayment.of(householdId, row.id(), leg.id(), row.owed()));
            itemsPaid++;
        }
        itemsPaid +=
                allocateOldestFirst(
                                householdId, card, leg.id(), amount.amount().subtract(tickedOwed))
                        .size();

        log.info(
                "card paid householdId={} accountId={} transferGroupId={} byUserId={} items={}",
                householdId,
                card.id(),
                transfer.id(),
                actorId,
                itemsPaid);
        return new CardPaymentView(
                transfer.id(),
                leg.id(),
                leg.date(),
                Money.of(leg.amount(), card.currency()),
                from.id(),
                from.name(),
                itemsPaid,
                null);
    }

    /**
     * What Pay a card does with the money of a payment that already exists as the card's own row:
     * pays the card's unpaid items oldest first with {@code leg}, the card's leg of a transfer that
     * has just been made by pairing (docs/features/file-import.md rule 13). The allocation is the
     * one {@link #recordPayment} makes, so the card ends up as if Pay a card had made the payment.
     *
     * <p>The caller holds the card's row lock and has paired the rows, which is what lets {@code
     * card_item_payments_enforce} accept a payment that was a plain row a moment ago.
     *
     * @return the ids of the allocations it made, one per item it paid any part of
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<UUID> payItemsOldestFirst(UUID householdId, Account card, Transaction leg) {
        return allocateOldestFirst(householdId, card, leg.id(), leg.amount());
    }

    /**
     * Takes back what {@link #payItemsOldestFirst} allocated, before the pair is split: a card
     * payment that paid items cannot be turned back into two rows ({@code
     * ck_card_payment_allocated}). Only {@code made} is deleted.
     *
     * @param made the allocations the import recorded for this payment
     * @throws ConflictException {@code import-undo-blocked} when the payment holds an allocation
     *     that is not in {@code made}: somebody changed it since, and it is theirs
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void releaseItems(UUID householdId, UUID paymentId, java.util.Collection<UUID> made) {
        List<UUID> held = cardItems.allocationIdsOf(householdId, paymentId);
        if (!made.containsAll(held)) {
            throw new ConflictException(
                    ErrorCode.IMPORT_UNDO_BLOCKED,
                    "the card payment was changed since the import made it");
        }
        if (!held.isEmpty()) {
            cardItems.deleteByIds(householdId, held);
        }
    }

    private List<UUID> allocateOldestFirst(
            UUID householdId, Account card, UUID legId, BigDecimal amount) {
        List<UUID> made = new ArrayList<>();
        BigDecimal left = amount;
        if (left.signum() > 0) {
            // After any ticks are written, so the ticked items are no longer unpaid here.
            for (CardItemRow row :
                    cardItems.unpaidItems(
                            householdId,
                            card.id(),
                            CardItems.since(card),
                            PageRequest.of(0, MAXIMUM_ITEMS))) {
                if (left.signum() <= 0) {
                    break;
                }
                BigDecimal part = row.owed().min(left);
                made.add(
                        cardItems
                                .saveAndFlush(
                                        CardItemPayment.of(householdId, row.id(), legId, part))
                                .id());
                left = left.subtract(part);
            }
        }
        return made;
    }

    /**
     * <b>Log interest</b> or <b>Log the annual fee</b>: money leaving the card, filed under
     * <em>Interest &amp; fees</em> and marked with what it is.
     *
     * @throws com.budgetowl.common.ForbiddenException for a {@code VIEWER}
     * @throws NotFoundException for an account that is not this household's card
     * @throws ConflictException {@code account-archived}
     */
    @Transactional
    public TransactionView charge(
            UUID actorId, UUID cardId, String kind, String amountText, LocalDate date) {
        HouseholdMember membership = memberships.requireWriteAccess(actorId);
        Household household = membership.household();
        Account card = requireCard(cardId, household.id());
        requireOpen(card);
        CardCharge charge = chargeNamed(kind);
        Money amount =
                AmountText.parse(amountText, card.currency(), AmountText.Sign.POSITIVE, "amount");

        Transaction transaction =
                Transaction.of(card, date, amount.negated(), TransactionStatus.CLEARED);
        transaction.fileUnder(interestAndFees(household));
        transaction.chargedAs(charge);
        Transaction saved = transactions.saveAndFlush(transaction);
        log.info(
                "card charge logged householdId={} accountId={} transactionId={} byUserId={}"
                        + " kind={}",
                household.id(),
                card.id(),
                saved.id(),
                actorId,
                charge);
        return ledger.rowsOf(household.id(), List.of(saved)).getFirst();
    }

    // ------------------------------------------------------------------------------- internals

    /**
     * The ticked items, each checked: this household's (else {@code 404}), on this card (else
     * {@code 404}), a card item, and not already paid.
     */
    private List<CardItemRow> ticked(UUID householdId, Account card, List<UUID> itemIds) {
        Set<UUID> ids = new LinkedHashSet<>(itemIds);
        if (ids.isEmpty()) {
            return List.of();
        }
        List<CardItemRow> rows = new ArrayList<>(cardItems.items(householdId, ids));
        if (rows.size() != ids.size()) {
            throw new NotFoundException("no such card item");
        }
        for (CardItemRow row : rows) {
            if (!row.accountId().equals(card.id())) {
                throw new NotFoundException("no such card item");
            }
            if (row.balanceCorrection()
                    || row.amount().signum() >= 0
                    || row.transferGroupId() != null
                    || row.createdAt().isBefore(CardItems.since(card))) {
                throw invalid("itemIds", "not-a-card-item", "that row is not a card item");
            }
            if (row.owed().signum() <= 0) {
                throw new ConflictException(
                        ErrorCode.CARD_ITEM_PAID, "a ticked item is already paid");
            }
        }
        rows.sort(
                Comparator.comparing(CardItemRow::date)
                        .thenComparing(CardItemRow::createdAt)
                        .thenComparing(CardItemRow::id));
        return rows;
    }

    private Transaction cardLeg(UUID householdId, UUID transferGroupId, UUID cardId) {
        for (Transaction leg : transactions.findTransferLegs(householdId, transferGroupId)) {
            if (leg.accountId().equals(cardId)) {
                return leg;
            }
        }
        throw new IllegalStateException("transfer " + transferGroupId + " has no leg on the card");
    }

    private List<CardPaymentView> payments(UUID householdId, Account card) {
        List<CardPaymentRow> rows =
                cardItems.payments(householdId, card.id(), PageRequest.of(0, RECENT_PAYMENTS));
        Set<UUID> sources = new HashSet<>();
        for (CardPaymentRow row : rows) {
            sources.add(row.fromAccountId());
        }
        Map<UUID, String> names = new HashMap<>();
        if (!sources.isEmpty()) {
            for (Account source : accounts.findAllByHouseholdIdAndIdIn(householdId, sources)) {
                names.put(source.id(), source.name());
            }
        }
        List<CardPaymentView> views = new ArrayList<>(rows.size());
        for (CardPaymentRow row : rows) {
            views.add(
                    new CardPaymentView(
                            row.transferGroupId(),
                            row.transactionId(),
                            row.date(),
                            Money.of(row.amount(), card.currency()),
                            row.fromAccountId(),
                            names.get(row.fromAccountId()),
                            row.itemsPaid() == null ? 0 : row.itemsPaid(),
                            row.groupId()));
        }
        // What each counts toward a planned extra (#172), for the page's Stop counting this.
        Map<UUID, CardPaymentExtras.Counted> counted =
                extras.countedOf(householdId, card.currency(), views);
        if (!counted.isEmpty()) {
            views.replaceAll(
                    view ->
                            counted.containsKey(view.transferGroupId())
                                    ? view.counting(counted.get(view.transferGroupId()))
                                    : view);
        }
        return List.copyOf(views);
    }

    /**
     * The household's <em>Interest &amp; fees</em> category, made on first use. Null — the charge
     * is left uncategorised — when a category of that name is not an open spending one, or the
     * household is at its category limit: a charge is never refused for want of a label.
     */
    private UUID interestAndFees(Household household) {
        var existing = categories.findTopLevelByName(household.id(), INTEREST_AND_FEES);
        if (existing.isPresent()) {
            Category category = existing.get();
            return category.kind() == CategoryKind.EXPENSE && !category.isArchived()
                    ? category.id()
                    : null;
        }
        if (categories.countByHouseholdId(household.id())
                >= CategoryService.MAXIMUM_PER_HOUSEHOLD) {
            return null;
        }
        return categories
                .saveAndFlush(Category.topLevel(household, INTEREST_AND_FEES, CategoryKind.EXPENSE))
                .id();
    }

    private Map<UUID, String> payeeNames(UUID householdId, List<CardItemRow> rows) {
        Set<UUID> ids = new HashSet<>();
        for (CardItemRow row : rows) {
            if (row.payeeId() != null) {
                ids.add(row.payeeId());
            }
        }
        Map<UUID, String> names = new HashMap<>();
        if (!ids.isEmpty()) {
            for (Payee payee : payees.findAllByHouseholdIdAndIdIn(householdId, ids)) {
                names.put(payee.id(), payee.name());
            }
        }
        return names;
    }

    private Account requireCard(UUID cardId, UUID householdId) {
        return accounts.findByIdAndHouseholdId(cardId, householdId)
                .filter(Account::isCard)
                .orElseThrow(() -> new NotFoundException("no such card"));
    }

    private static void requireOpen(Account account) {
        if (account.isArchived()) {
            throw new ConflictException(
                    ErrorCode.ACCOUNT_ARCHIVED,
                    "the account is archived; un-archive it to record against it");
        }
    }

    private static CardCharge chargeNamed(String kind) {
        try {
            return CardCharge.valueOf(kind.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            throw new InvalidRequestException(
                    ErrorCode.VALIDATION_FAILED, "unknown charge", Map.of("field", "kind"));
        }
    }

    private static InvalidRequestException invalid(String field, String reason, String message) {
        return new InvalidRequestException(
                ErrorCode.VALIDATION_FAILED, message, Map.of("field", field, "reason", reason));
    }

    private static BigDecimal orZero(BigDecimal amount) {
        return amount == null ? BigDecimal.ZERO : amount;
    }
}
