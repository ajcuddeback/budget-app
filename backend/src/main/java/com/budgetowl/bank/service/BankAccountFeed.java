package com.budgetowl.bank.service;

import com.budgetowl.account.domain.Account;
import com.budgetowl.account.service.AccountBank;
import com.budgetowl.account.service.AccountBankFeed;
import com.budgetowl.bank.domain.BankAccountLink;
import com.budgetowl.bank.domain.BankConnection;
import com.budgetowl.bank.persistence.BankAccountLinkRepository;
import com.budgetowl.bank.persistence.BankConnectionRepository;
import com.budgetowl.bank.persistence.BankRecords;
import com.budgetowl.bank.persistence.PendingMatchRepository;
import com.budgetowl.common.Money;
import com.budgetowl.transaction.persistence.TransactionRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The "bank" object on an account response (rule 32). Reads only. */
@Service
public class BankAccountFeed implements AccountBankFeed {

    private final BankAccountLinkRepository links;
    private final BankConnectionRepository connections;
    private final PendingMatchRepository matches;
    private final TransactionRepository transactions;
    private final ConnectionState state;
    private final BankRecords records;
    private final Clock clock;

    public BankAccountFeed(
            BankAccountLinkRepository links,
            BankConnectionRepository connections,
            PendingMatchRepository matches,
            TransactionRepository transactions,
            ConnectionState state,
            BankRecords records,
            Clock clock) {
        this.state = state;
        this.records = records;
        this.links = links;
        this.connections = connections;
        this.matches = matches;
        this.transactions = transactions;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isLinked(UUID householdId, UUID accountId) {
        return !links.findAllByHouseholdIdAndAccountIdIn(householdId, List.of(accountId)).isEmpty();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, AccountBank> linked(UUID householdId, List<Account> accounts) {
        if (accounts.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Account> byId = new HashMap<>();
        accounts.forEach(account -> byId.put(account.id(), account));
        Map<UUID, AccountBank> found = new HashMap<>();
        Map<UUID, Boolean> failingByConnection = new HashMap<>();
        List<BankAccountLink> linkedHere =
                links.findAllByHouseholdIdAndAccountIdIn(householdId, byId.keySet());
        if (linkedHere.isEmpty()) {
            return found;
        }
        // Read once for every connection.
        Optional<UUID> marker = records.storedRestoreMarker();
        for (BankAccountLink link : linkedHere) {
            Account account = byId.get(link.accountId());
            BankConnection connection =
                    connections
                            .findByIdAndHouseholdId(link.connectionId(), householdId)
                            .orElseThrow();
            // Live, as the Banks page says it (rule 33b), and once per connection.
            boolean failing =
                    failingByConnection.computeIfAbsent(
                            connection.id(),
                            id -> state.check(connection, marker, clock.instant()).failing());
            int open = Math.toIntExact(matches.countByHouseholdIdAndLinkId(householdId, link.id()));
            Money balance = link.bankBalance(account.currency()).orElse(null);
            LocalDate asOfDate = null;
            Money ours = null;
            Money difference = null;
            if (balance != null) {
                asOfDate = LocalDate.ofInstant(link.balanceAt(), clock.getZone());
                ours =
                        account.openingBalance()
                                .plus(
                                        Money.of(
                                                transactions.sumUpTo(
                                                        householdId, account.id(), asOfDate),
                                                account.currency()));
                difference = balance.minus(ours);
            }
            found.put(
                    account.id(),
                    new AccountBank(
                            balance,
                            balance == null ? null : link.balanceAt(),
                            asOfDate,
                            ours,
                            difference,
                            open,
                            connection.lastSuccessAt(),
                            failing));
        }
        return found;
    }
}
