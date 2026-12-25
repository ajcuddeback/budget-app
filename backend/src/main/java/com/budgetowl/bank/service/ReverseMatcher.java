package com.budgetowl.bank.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bank.domain.BankAccountLink;
import com.budgetowl.bank.domain.ChangedAmount;
import com.budgetowl.bank.domain.PendingMatch;
import com.budgetowl.bank.persistence.BankAccountLinkRepository;
import com.budgetowl.bank.persistence.BankFeedStore;
import com.budgetowl.bank.persistence.PendingMatchRepository;
import com.budgetowl.imports.service.NearestMatcher;
import com.budgetowl.transaction.domain.Transaction;
import com.budgetowl.transaction.persistence.TransactionRepository;
import com.budgetowl.transaction.service.DuplicateCheckService;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Rule 22 the other way round: the bank's row arrived first, and then somebody recorded the same
 * money by a path that offered no bank row. The same "Same one?" question is raised, about the two
 * rows now in the ledger. Nothing is removed or changed until it is answered.
 *
 * <p>Tier 2's exact amount within 3 days first; then, for what it left, a changed amount with a
 * matching payee within 5 days (rule 22a).
 *
 * <p>It runs inside the recording transaction, at its end. It takes the lock a sync's write takes
 * on the account, so a sync writing at the same moment is either seen here or sees the new row
 * itself.
 */
@Service
public class ReverseMatcher {

    private static final int WINDOW = DuplicateCheckService.WINDOW_DAYS;

    private final BankAccountLinkRepository links;
    private final PendingMatchRepository matches;
    private final BankFeedStore feed;
    private final AccountRepository accounts;
    private final TransactionRepository transactions;
    private final SecretSealer sealer;
    private final ChangedAmountQuestions changedAmounts;

    public ReverseMatcher(
            BankAccountLinkRepository links,
            PendingMatchRepository matches,
            BankFeedStore feed,
            AccountRepository accounts,
            TransactionRepository transactions,
            SecretSealer sealer,
            ChangedAmountQuestions changedAmounts) {
        this.links = links;
        this.matches = matches;
        this.feed = feed;
        this.accounts = accounts;
        this.transactions = transactions;
        this.sealer = sealer;
        this.changedAmounts = changedAmounts;
    }

    /**
     * @param recorded ids of the rows this transaction wrote, none of them the bank's
     * @param saidNew bank identities a person has already called new (an import review)
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void ask(UUID householdId, List<UUID> recorded, Set<String> saidNew) {
        if (!sealer.isConfigured()) {
            return;
        }
        Map<UUID, List<Transaction>> byAccount = new TreeMap<>();
        for (UUID id : recorded) {
            transactions
                    .findByIdAndHouseholdId(id, householdId)
                    .filter(row -> !row.isFromBank() && !row.isBalanceCorrection())
                    .filter(row -> row.externalId().filter(saidNew::contains).isEmpty())
                    .ifPresent(
                            row ->
                                    byAccount
                                            .computeIfAbsent(
                                                    row.accountId(), k -> new ArrayList<>())
                                            .add(row));
        }
        if (byAccount.isEmpty()) {
            return;
        }
        Map<UUID, BankAccountLink> linked = new HashMap<>();
        links.findAllByHouseholdIdAndAccountIdIn(householdId, byAccount.keySet())
                .forEach(link -> linked.put(link.accountId(), link));
        // In account id order, the order a sync locks them in.
        byAccount.forEach(
                (accountId, rows) -> {
                    BankAccountLink link = linked.get(accountId);
                    if (link != null) {
                        ask(householdId, link, rows);
                    }
                });
    }

    private void ask(UUID householdId, BankAccountLink link, List<Transaction> rows) {
        feed.lockAccount(householdId, link.accountId());
        Account account =
                accounts.findByIdAndHouseholdId(link.accountId(), householdId).orElseThrow();
        Set<UUID> spoken = new HashSet<>();
        matches.findAllByHouseholdId(householdId)
                .forEach(open -> spoken.add(open.resemblesTransactionId()));
        List<Transaction> typed =
                rows.stream()
                        .filter(row -> !spoken.contains(row.id()))
                        .sorted(Comparator.comparing(Transaction::date))
                        .toList();
        if (typed.isEmpty()) {
            return;
        }
        LocalDate from = typed.getFirst().date();
        LocalDate to = typed.getLast().date();
        List<BankFeedStore.Unasked> synced =
                feed.unaskedRows(
                        householdId,
                        link.providerAccountHash(),
                        account.id(),
                        account.currency().getCurrencyCode(),
                        from.minusDays(ChangedAmount.WINDOW_DAYS),
                        to.plusDays(ChangedAmount.WINDOW_DAYS));
        List<NearestMatcher.Item> recorded = new ArrayList<>(typed.size());
        for (int i = 0; i < typed.size(); i++) {
            recorded.add(new NearestMatcher.Item(i, typed.get(i).date(), typed.get(i).amount()));
        }
        List<NearestMatcher.Item> bank = new ArrayList<>(synced.size());
        for (int i = 0; i < synced.size(); i++) {
            bank.add(new NearestMatcher.Item(i, synced.get(i).date(), synced.get(i).amount()));
        }
        Map<Integer, Integer> matched = new HashMap<>(NearestMatcher.match(recorded, bank, WINDOW));
        // Rule 22a: what tier 2 left, asked about a synced row whose amount differs.
        Set<Integer> takenBank = new HashSet<>(matched.values());
        List<Transaction> restTyped = new ArrayList<>();
        List<Integer> restTypedAt = new ArrayList<>();
        for (int i = 0; i < typed.size(); i++) {
            if (!matched.containsKey(i)) {
                restTyped.add(typed.get(i));
                restTypedAt.add(i);
            }
        }
        List<BankFeedStore.Unasked> restSynced = new ArrayList<>();
        List<Integer> restSyncedAt = new ArrayList<>();
        for (int i = 0; i < synced.size(); i++) {
            if (!takenBank.contains(i)) {
                restSynced.add(synced.get(i));
                restSyncedAt.add(i);
            }
        }
        changedAmounts
                .recordedAfter(householdId, restTyped, restSynced)
                .forEach(
                        (mine, theirs) ->
                                matched.put(restTypedAt.get(mine), restSyncedAt.get(theirs)));
        matched.forEach(
                (mine, theirs) -> {
                    BankFeedStore.Unasked row = synced.get(theirs);
                    matches.save(
                            PendingMatch.hold(
                                            householdId,
                                            link.id(),
                                            row.transactionHash(),
                                            row.externalId(),
                                            row.date(),
                                            row.amount(),
                                            row.payee(),
                                            row.note(),
                                            typed.get(mine).id())
                                    .aboutWrittenRow(row.transactionId()));
                });
    }
}
