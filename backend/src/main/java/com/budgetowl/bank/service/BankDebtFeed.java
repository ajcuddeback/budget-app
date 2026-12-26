package com.budgetowl.bank.service;

import com.budgetowl.bank.domain.BankConnection;
import com.budgetowl.bank.domain.BankLoanLink;
import com.budgetowl.bank.persistence.BankConnectionRepository;
import com.budgetowl.bank.persistence.BankLoanLinkRepository;
import com.budgetowl.bank.persistence.BankRecords;
import com.budgetowl.common.BankCheck;
import com.budgetowl.debt.service.DebtBankFeed;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The {@code bankCheck} on a loan the bank keeps (#174, rule 33b), as {@link BankInvestmentFeed} is
 * for investments. Reads only. Each connection that keeps a loan has its live state worked out
 * once, however many it keeps, and the restore marker is read once for them all.
 */
@Service
public class BankDebtFeed implements DebtBankFeed {

    private final BankLoanLinkRepository links;
    private final BankConnectionRepository connections;
    private final ConnectionState state;
    private final BankRecords records;
    private final Clock clock;

    public BankDebtFeed(
            BankLoanLinkRepository links,
            BankConnectionRepository connections,
            ConnectionState state,
            BankRecords records,
            Clock clock) {
        this.links = links;
        this.connections = connections;
        this.state = state;
        this.records = records;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, BankCheck> checks(UUID householdId) {
        List<BankLoanLink> linked = links.findAllByHouseholdId(householdId);
        if (linked.isEmpty()) {
            return Map.of();
        }
        Instant now = clock.instant();
        // Only the connections that keep a loan, and the marker read once for them all.
        Set<UUID> keeping = new HashSet<>();
        linked.forEach(link -> keeping.add(link.connectionId()));
        Optional<UUID> marker = records.storedRestoreMarker();
        Map<UUID, BankCheck> byConnection = new HashMap<>();
        for (BankConnection connection : connections.findAllByHouseholdId(householdId)) {
            if (keeping.contains(connection.id())) {
                byConnection.put(connection.id(), state.check(connection, marker, now));
            }
        }
        Map<UUID, BankCheck> found = new HashMap<>();
        for (BankLoanLink link : linked) {
            BankCheck check = byConnection.get(link.connectionId());
            if (check != null) {
                found.put(link.debtId(), check);
            }
        }
        return found;
    }
}
