package com.budgetowl.bankpair.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bank.domain.BankAccountLink;
import com.budgetowl.bank.persistence.BankAccountLinkRepository;
import com.budgetowl.bankmatch.service.BankMatchTokens;
import com.budgetowl.bankpair.domain.BankRowAnswer;
import com.budgetowl.bankpair.domain.PairMatcher;
import com.budgetowl.bankpair.persistence.BankPairRowRepository;
import com.budgetowl.bankpair.persistence.BankRowAnswerRepository;
import com.budgetowl.billmatch.persistence.BillMatchOutcomeRepository;
import com.budgetowl.card.service.CardPaymentService;
import com.budgetowl.card.service.LumpSumView;
import com.budgetowl.card.service.NewLumpSum;
import com.budgetowl.common.ConflictException;
import com.budgetowl.common.ErrorCode;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.household.domain.Household;
import com.budgetowl.household.service.MembershipService;
import com.budgetowl.payee.domain.Payee;
import com.budgetowl.payee.persistence.PayeeRepository;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * <b>"Was this a payment to {card}?"</b> (#176, G11 and AG4): a synced row leaving a bank account
 * that reads as a card payment, which no card's row pairs with because the card it paid is kept by
 * hand. Before, it sat as spending: What's left fell by the payment a second time, Reports counted
 * it twice, and the card's purchases stayed unpaid.
 *
 * <p><b>Always asked, never decided</b>: there is no card-side row to make it certain. It is asked
 * when the row's text reads as a card payment ({@link PairMatcher#looksLikeCardPaymentLeaving},
 * ADR-0082's own test), nothing owns it, nothing has been said about it, and the household has an
 * open card in its currency that no bank keeps. While a bank-kept card in that currency could still
 * send its side, the question waits out the pairing window ({@link PairMatcher#WINDOW_DAYS}).
 *
 * <p><b>Yes</b> records it as <i>Pay a card</i> records it, with the row as the money that left
 * (rule 30): a transfer into that card, paying its purchases oldest first, the debt kept for it and
 * its bill ({@code CardPaymentEffects}). No new money path: {@link CardPaymentService#pay}, with
 * its locks (the card, then the debts, the planned extras and the bill). Its undo is Pay a card's
 * ({@code DELETE /api/transfers/{id}}), which leaves the bank's row in checking. <b>No</b>
 * remembers the row ({@code bank_row_answers} {@code NONE}): it is never asked about or paired
 * again.
 *
 * <p>Every read and write names the caller's verified household; a row or card id is a lookup key,
 * another household's is {@code 404}; a {@code VIEWER} reads and gets {@code 403} on the answers.
 */
@Service
public class CardPaymentQuestions {

    private static final Logger log = LoggerFactory.getLogger(CardPaymentQuestions.class);

    /** Asked about this month and last; the most listed. */
    static final int MAXIMUM_LISTED = 20;

    private final MembershipService memberships;
    private final AccountRepository accounts;
    private final BankAccountLinkRepository links;
    private final BankPairRowRepository rows;
    private final BankRowAnswerRepository answers;
    private final BillMatchOutcomeRepository billOutcomes;
    private final TransactionRepository transactions;
    private final PayeeRepository payees;
    private final BankMatchTokens tokens;
    private final CardPaymentService cardPayments;
    private final Clock clock;

    public CardPaymentQuestions(
            MembershipService memberships,
            AccountRepository accounts,
            BankAccountLinkRepository links,
            BankPairRowRepository rows,
            BankRowAnswerRepository answers,
            BillMatchOutcomeRepository billOutcomes,
            TransactionRepository transactions,
            PayeeRepository payees,
            BankMatchTokens tokens,
            CardPaymentService cardPayments,
            Clock clock) {
        this.memberships = memberships;
        this.accounts = accounts;
        this.links = links;
        this.rows = rows;
        this.answers = answers;
        this.billOutcomes = billOutcomes;
        this.transactions = transactions;
        this.payees = payees;
        this.tokens = tokens;
        this.cardPayments = cardPayments;
        this.clock = clock;
    }

    /** A card the row may have paid. */
    public record CardChoice(UUID cardId, String cardName) {}

    /**
     * One question: the row, and the cards kept by hand it may have paid.
     *
     * @param amount the size of what left the account
     */
    public record Question(
            UUID transactionId,
            LocalDate date,
            BigDecimal amount,
            String currency,
            String payeeName,
            UUID accountId,
            String accountName,
            List<CardChoice> cards) {

        public Question {
            cards = List.copyOf(cards);
        }

        /** Redacted: a payee and an amount are somebody's statement. */
        @Override
        public String toString() {
            return "Question[transactionId=" + transactionId + "]";
        }
    }

    /** Newest first. Worked out on every read; any member. */
    @Transactional(readOnly = true)
    public List<Question> questions(UUID actorId) {
        Household household = memberships.requireMembership(actorId).household();
        return find(household.id(), null);
    }

    /**
     * Yes: records the row as a payment to this card, through Pay a card.
     *
     * @throws NotFoundException for a row or card not this household's
     * @throws ConflictException {@code conflict} when the row is no longer asked about, or the card
     *     is not one it offers
     */
    @Transactional
    public LumpSumView pay(UUID actorId, UUID transactionId, UUID cardId) {
        Household household = memberships.requireWriteAccess(actorId).household();
        UUID householdId = household.id();
        Transaction row = requireRow(householdId, transactionId);
        accounts.findByIdAndHouseholdId(cardId, householdId)
                .orElseThrow(() -> new NotFoundException("no such account"));
        // Pay a card's own order, accounts in id order and then the row, taken here first so the
        // question is asked again under them: a No that answered meanwhile is seen (the review of
        // 84ae9df9, L3). Taking them again inside Pay a card is a no-op.
        for (UUID account : new java.util.TreeSet<>(List.of(row.accountId(), cardId))) {
            accounts.findByIdAndHouseholdIdForUpdate(account, householdId);
        }
        transactions.findByIdAndHouseholdIdForUpdate(transactionId, householdId);
        Question asked = requireAsked(householdId, transactionId);
        if (asked.cards().stream().noneMatch(card -> card.cardId().equals(cardId))) {
            throw new ConflictException(ErrorCode.CONFLICT, "this card is not one offered");
        }
        // The row itself is the money that left (rule 30): Pay a card claims it under its own
        // locks, and refuses it if anything took it since this read.
        String token = tokens.issue(householdId, row.id(), row.version());
        LumpSumView paid =
                cardPayments.pay(
                        actorId,
                        new NewLumpSum(
                                row.accountId(),
                                row.date(),
                                null,
                                List.of(
                                        new NewLumpSum.Line(
                                                cardId,
                                                row.amount().negate().toPlainString(),
                                                null,
                                                null,
                                                null)),
                                null,
                                List.of(token)));
        log.info(
                "card payment recorded from Needs you householdId={} transactionId={} cardId={}"
                        + " byUserId={}",
                householdId,
                transactionId,
                cardId,
                actorId);
        return paid;
    }

    /**
     * No: the row is not a card payment, and is never asked about, or paired, again.
     *
     * @throws NotFoundException for a row not this household's
     * @throws ConflictException {@code conflict} when the row is no longer asked about
     */
    @Transactional
    public void notACardPayment(UUID actorId, UUID transactionId) {
        UUID householdId = memberships.requireWriteAccess(actorId).household().id();
        requireRow(householdId, transactionId);
        // Under the row's lock, which Yes (Pay a card) takes before it records the payment: a Yes
        // that committed first is seen and this is a 409, never a NONE on a paid row (L3).
        transactions.findByIdAndHouseholdIdForUpdate(transactionId, householdId);
        requireAsked(householdId, transactionId);
        answers.saveAndFlush(BankRowAnswer.of(householdId, transactionId, BankRowAnswer.Kind.NONE));
        log.info(
                "row is not a card payment householdId={} transactionId={} byUserId={}",
                householdId,
                transactionId,
                actorId);
    }

    private Transaction requireRow(UUID householdId, UUID transactionId) {
        return transactions
                .findByIdAndHouseholdId(transactionId, householdId)
                .orElseThrow(() -> new NotFoundException("no such transaction"));
    }

    private Question requireAsked(UUID householdId, UUID transactionId) {
        return find(householdId, transactionId).stream()
                .findFirst()
                .orElseThrow(
                        () ->
                                new ConflictException(
                                        ErrorCode.CONFLICT, "this row is no longer asked about"));
    }

    /** The questions, or the one about {@code onlyRow} when it is given. */
    private List<Question> find(UUID householdId, UUID onlyRow) {
        List<Account> every = accounts.findEveryByHouseholdId(householdId);
        Set<UUID> synced =
                links.findAllByHouseholdId(householdId).stream()
                        .map(BankAccountLink::accountId)
                        .collect(Collectors.toSet());
        Map<String, List<Account>> byHandCards = new HashMap<>();
        Set<String> syncedCardCurrencies = new HashSet<>();
        Map<UUID, Account> banks = new HashMap<>();
        for (Account account : every) {
            if (account.isArchived()) {
                continue;
            }
            String currency = account.currency().getCurrencyCode();
            if (account.isCard()) {
                if (synced.contains(account.id())) {
                    syncedCardCurrencies.add(currency);
                } else {
                    byHandCards.computeIfAbsent(currency, any -> new ArrayList<>()).add(account);
                }
            } else {
                // Any account a bank's row can be in: the candidates are synced rows only.
                banks.put(account.id(), account);
            }
        }
        if (byHandCards.isEmpty() || banks.isEmpty()) {
            return List.of();
        }
        LocalDate today = LocalDate.now(clock);
        LocalDate from = YearMonth.from(today).minusMonths(1).atDay(1);
        List<Transaction> found =
                rows.candidates(householdId, banks.keySet(), from).stream()
                        .filter(row -> onlyRow == null || row.id().equals(onlyRow))
                        .filter(row -> row.amount().signum() < 0)
                        .filter(row -> !row.date().isAfter(today))
                        .toList();
        if (found.isEmpty()) {
            return List.of();
        }
        Set<UUID> payeeIds = new HashSet<>();
        found.forEach(row -> row.payeeId().ifPresent(payeeIds::add));
        Map<UUID, String> names =
                payeeIds.isEmpty()
                        ? Map.of()
                        : payees.findAllByHouseholdIdAndIdIn(householdId, payeeIds).stream()
                                .collect(Collectors.toMap(Payee::id, Payee::name));
        List<Question> questions = new ArrayList<>();
        for (Transaction row : found) {
            Account bank = banks.get(row.accountId());
            String currency = bank.currency().getCurrencyCode();
            List<Account> cards = byHandCards.getOrDefault(currency, List.of());
            String payee = row.payeeId().map(names::get).orElse("");
            String text = String.join(" ", payee, row.note().orElse(""));
            boolean waiting =
                    syncedCardCurrencies.contains(currency)
                            && !today.isAfter(row.date().plusDays(PairMatcher.WINDOW_DAYS));
            if (cards.isEmpty()
                    || waiting
                    || !PairMatcher.looksLikeCardPaymentLeaving(text)
                    // A bill's statement name asked about it already: one question per row.
                    || billOutcomes.existsByHouseholdIdAndTransactionId(householdId, row.id())) {
                continue;
            }
            questions.add(
                    new Question(
                            row.id(),
                            row.date(),
                            row.amount().negate(),
                            currency,
                            payee,
                            bank.id(),
                            bank.name(),
                            cards.stream()
                                    .sorted(Comparator.comparing(Account::name))
                                    .map(card -> new CardChoice(card.id(), card.name()))
                                    .toList()));
        }
        questions.sort(
                Comparator.comparing(Question::date)
                        .reversed()
                        .thenComparing(Question::transactionId));
        return List.copyOf(questions.subList(0, Math.min(questions.size(), MAXIMUM_LISTED)));
    }
}
