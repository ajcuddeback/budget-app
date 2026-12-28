package com.budgetowl.bank.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.account.service.AccountBank;
import com.budgetowl.bank.domain.BankAccountLink;
import com.budgetowl.bank.persistence.BankAccountLinkRepository;
import com.budgetowl.bank.persistence.BankPendingStore;
import com.budgetowl.bank.persistence.RecordedRows;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.household.service.MembershipService;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Why a linked account's balance differs from the bank's (docs/features/bank-connections.md rule
 * 32b). Reads only: it lists, it never corrects.
 *
 * <p>The likely reasons are rows somebody recorded that no bank line matches yet, from the link's
 * sync-from date on, or from {@value #PENDING_DAYS} days before the bank's balance date when that
 * is earlier: a charge still pending when the account was linked is dated before its sync-from, and
 * is exactly what the bank has not posted yet. Those on or before the bank's balance date count in
 * Budget Owl's figure and not, yet, in the bank's; those after it count in neither figure, and are
 * why today's balance is not the bank's either.
 */
@Service
public class BankGapService {

    /** Rows listed in each group; the count and the total cover all of them. */
    static final int LISTED = 25;

    /**
     * How far before the bank's balance date a recorded row may still be pending there: about twice
     * the 5 days SimpleFIN gives a pending charge to post (rule 22a).
     */
    static final int PENDING_DAYS = 10;

    /** The last day a transaction may carry (the year 9999, as every transaction date). */
    private static final LocalDate LAST_DAY = LocalDate.of(9999, 12, 31);

    private final MembershipService memberships;
    private final AccountRepository accounts;
    private final BankAccountLinkRepository links;
    private final BankAccountFeed feed;
    private final RecordedRows recorded;
    private final BankPendingStore pending;

    public BankGapService(
            MembershipService memberships,
            AccountRepository accounts,
            BankAccountLinkRepository links,
            BankAccountFeed feed,
            RecordedRows recorded,
            BankPendingStore pending) {
        this.pending = pending;
        this.memberships = memberships;
        this.accounts = accounts;
        this.links = links;
        this.feed = feed;
        this.recorded = recorded;
    }

    /** One group of rows: how many, what they add up to, and the newest {@link #LISTED}. */
    public record Group(long count, Money total, List<Entry> entries) {}

    /** A recorded row with no bank line yet. */
    public record Entry(UUID transactionId, LocalDate date, Money amount, String payeeName) {

        @Override
        public String toString() {
            return "Entry[" + transactionId + "]";
        }
    }

    /** A charge the bank still holds as pending (#184, rule 18d): in its figure, not in ours. */
    public record PendingEntry(LocalDate date, Money amount, String payeeName) {

        @Override
        public String toString() {
            return "PendingEntry[redacted]";
        }
    }

    /** The account's pending rows: how many, their total, and the newest {@link #LISTED}. */
    public record PendingGroup(long count, Money total, List<PendingEntry> entries) {}

    /**
     * @param notAtBank recorded on or before {@code asOfDate}, with no bank line: in our figure,
     *     not yet in the bank's
     * @param later recorded after {@code asOfDate}, with no bank line: in neither figure
     * @param unexplained the part of the difference the rows in {@code notAtBank} do not account
     *     for (the difference plus their total); zero when they explain all of it
     * @param pendingAtBank charges pending at the bank: in its figure, not yet in ours (#184)
     * @param unexplainedAfterPending what neither group accounts for: {@code unexplained} less the
     *     pending total. {@code unexplained} keeps its meaning for a client a release behind
     */
    public record Gap(
            Money bankBalance,
            Instant asOf,
            LocalDate asOfDate,
            Money ledgerBalance,
            Money difference,
            int openQuestions,
            Group notAtBank,
            Group later,
            Money unexplained,
            PendingGroup pendingAtBank,
            Money unexplainedAfterPending) {

        @Override
        public String toString() {
            return "Gap[redacted]";
        }
    }

    /**
     * Any member, a viewer included.
     *
     * @throws NotFoundException for an account that is not the household's, not linked, or whose
     *     bank has sent no balance in its currency yet
     */
    @Transactional(readOnly = true)
    public Gap gap(UUID actorId, UUID accountId) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        Account account =
                accounts.findByIdAndHouseholdId(accountId, householdId)
                        .orElseThrow(() -> new NotFoundException("no such account"));
        BankAccountLink link =
                links
                        .findAllByHouseholdIdAndAccountIdIn(householdId, List.of(account.id()))
                        .stream()
                        .findFirst()
                        .orElseThrow(() -> new NotFoundException("no bank balance"));
        AccountBank bank = feed.linked(householdId, actorId, List.of(account)).get(account.id());
        if (bank == null || bank.balance() == null) {
            // Never sent one, or sent it in another currency (rule 18b).
            throw new NotFoundException("no bank balance");
        }
        LocalDate asOfDate = bank.asOfDate();
        LocalDate from = min(link.syncFrom(), asOfDate.minusDays(PENDING_DAYS));
        Group notAtBank = group(householdId, account, from, asOfDate);
        Group later = group(householdId, account, asOfDate.plusDays(1), LAST_DAY);
        PendingGroup atBank = pending(householdId, link, account);
        Money unexplained = bank.difference().plus(notAtBank.total());
        return new Gap(
                bank.balance(),
                bank.asOf(),
                asOfDate,
                bank.ledgerBalance(),
                bank.difference(),
                bank.openQuestions(),
                notAtBank,
                later,
                unexplained,
                atBank,
                unexplained.minus(atBank.total()));
    }

    /**
     * The bank's balance counts its pending charges; ours never does (rule 18d). So each is part of
     * the difference, and its total is how much of it pending explains.
     */
    private PendingGroup pending(UUID householdId, BankAccountLink link, Account account) {
        BankPendingStore.Summary summary =
                pending.summaries(householdId, List.of(link.id()))
                        .getOrDefault(link.id(), BankPendingStore.Summary.NONE);
        List<PendingEntry> entries =
                summary.count() == 0
                        ? List.of()
                        : pending.list(householdId, account.id(), LISTED).stream()
                                .map(
                                        row ->
                                                new PendingEntry(
                                                        row.date(),
                                                        Money.of(row.amount(), account.currency()),
                                                        row.payee()))
                                .toList();
        return new PendingGroup(
                summary.count(), Money.of(summary.total(), account.currency()), entries);
    }

    private Group group(UUID householdId, Account account, LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            return new Group(0, Money.zero(account.currency()), List.of());
        }
        RecordedRows.Tally tally = recorded.tally(householdId, account.id(), from, to);
        List<Entry> entries =
                recorded.unmatchedIn(householdId, account.id(), from, to, LISTED).stream()
                        .map(
                                row ->
                                        new Entry(
                                                row.id(),
                                                row.date(),
                                                Money.of(row.amount(), account.currency()),
                                                row.payeeName()))
                        .toList();
        return new Group(tally.count(), Money.of(tally.total(), account.currency()), entries);
    }

    private static LocalDate min(LocalDate a, LocalDate b) {
        return a.isBefore(b) ? a : b;
    }
}
