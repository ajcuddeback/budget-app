package com.budgetowl.bank.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.persistence.AccountRepository;
import com.budgetowl.bank.persistence.BankPendingStore;
import com.budgetowl.common.Money;
import com.budgetowl.common.NotFoundException;
import com.budgetowl.household.domain.HouseholdMember;
import com.budgetowl.household.persistence.MemberBankRowsSeen;
import com.budgetowl.household.service.MembershipService;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What the bank has that the ledger has not (#184): its pending charges (rule 18d), and which
 * synced rows a member has looked at (rule 33d). Reads, and one write of the member's own.
 */
@Service
public class BankPendingService {

    /** Listed at most; the count covers all of them. */
    static final int LISTED = 50;

    /**
     * Whether a member may mark rows seen through {@code through}: from 1970-01-01 to the end of
     * 9999-12-31. The web edge checks it so a request outside is a {@code 400}.
     */
    public static boolean isMarkable(Instant through) {
        return MemberBankRowsSeen.isMarkable(through);
    }

    private final MembershipService memberships;
    private final AccountRepository accounts;
    private final BankPendingStore pending;
    private final MemberBankRowsSeen seen;

    public BankPendingService(
            MembershipService memberships,
            AccountRepository accounts,
            BankPendingStore pending,
            MemberBankRowsSeen seen) {
        this.memberships = memberships;
        this.accounts = accounts;
        this.pending = pending;
        this.seen = seen;
    }

    /** A charge pending at the bank. Shown muted, never counted in any figure. */
    public record Entry(
            UUID id,
            UUID accountId,
            String accountName,
            LocalDate date,
            Money amount,
            String payeeName,
            String description) {

        @Override
        public String toString() {
            return "Entry[" + id + "]";
        }
    }

    /**
     * @param total the sum when every row is in one account's currency (an account was named); null
     *     for the whole household, whose accounts may hold several
     */
    public record Pending(int count, Money total, List<Entry> entries) {

        @Override
        public String toString() {
            return "Pending[" + count + "]";
        }
    }

    /**
     * Any member, a viewer included.
     *
     * @param accountId one account's, or null for every linked account's
     * @throws NotFoundException for an account that is not the household's
     */
    @Transactional(readOnly = true)
    public Pending list(UUID actorId, UUID accountId) {
        UUID householdId = memberships.requireMembership(actorId).household().id();
        Map<UUID, Account> byId = new HashMap<>();
        if (accountId != null) {
            Account account =
                    accounts.findByIdAndHouseholdId(accountId, householdId)
                            .orElseThrow(() -> new NotFoundException("no such account"));
            byId.put(account.id(), account);
        }
        List<BankPendingStore.Listed> rows = pending.list(householdId, accountId, LISTED);
        for (BankPendingStore.Listed row : rows) {
            if (!byId.containsKey(row.accountId())) {
                accounts.findByIdAndHouseholdId(row.accountId(), householdId)
                        .ifPresent(account -> byId.put(account.id(), account));
            }
        }
        List<Entry> entries =
                rows.stream()
                        .filter(row -> byId.containsKey(row.accountId()))
                        .map(
                                row -> {
                                    Account account = byId.get(row.accountId());
                                    return new Entry(
                                            row.id(),
                                            account.id(),
                                            account.name(),
                                            row.date(),
                                            Money.of(row.amount(), account.currency()),
                                            row.payee(),
                                            row.description());
                                })
                        .toList();
        int count = pending.count(householdId, accountId);
        Money total = null;
        if (accountId != null) {
            Account account = byId.get(accountId);
            Money sum = Money.zero(account.currency());
            for (BankPendingStore.Summary summary :
                    pending.summaries(householdId, pending.linkIdsOf(householdId, accountId))
                            .values()) {
                sum = sum.plus(Money.of(summary.total(), account.currency()));
            }
            total = sum;
        }
        return new Pending(count, total, entries);
    }

    /**
     * The caller has looked at the synced rows written up to {@code through}: they are no longer
     * New to them, and to nobody else. Any member, a viewer included: it is their own place in the
     * list, not the household's data.
     */
    @Transactional
    public void markSeen(UUID actorId, Instant through) {
        HouseholdMember membership = memberships.requireMembership(actorId);
        seen.markSeen(membership.household().id(), actorId, through);
    }
}
