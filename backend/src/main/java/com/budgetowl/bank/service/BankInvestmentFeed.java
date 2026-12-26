package com.budgetowl.bank.service;

import com.budgetowl.asset.service.InvestmentBankFeed;
import com.budgetowl.bank.domain.BankConnection;
import com.budgetowl.bank.domain.BankInvestmentLink;
import com.budgetowl.bank.persistence.BankConnectionRepository;
import com.budgetowl.bank.persistence.BankInvestmentLinkRepository;
import com.budgetowl.bank.persistence.BankRecords;
import com.budgetowl.common.BankCheck;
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
 * The {@code bankCheck} on a bank-valued investment (#174, rule 33b). Reads only. Each connection
 * that values an investment has its live state worked out once, however many it values, and the
 * restore marker is read once for them all.
 */
@Service
public class BankInvestmentFeed implements InvestmentBankFeed {

    private final BankInvestmentLinkRepository links;
    private final BankConnectionRepository connections;
    private final ConnectionState state;
    private final BankRecords records;
    private final Clock clock;

    public BankInvestmentFeed(
            BankInvestmentLinkRepository links,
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
        List<BankInvestmentLink> linked = links.findAllByHouseholdId(householdId);
        if (linked.isEmpty()) {
            return Map.of();
        }
        Instant now = clock.instant();
        // Only the connections that value an investment, and the marker read once for them all.
        Set<UUID> valuing = new HashSet<>();
        linked.forEach(link -> valuing.add(link.connectionId()));
        Optional<UUID> marker = records.storedRestoreMarker();
        Map<UUID, BankCheck> byConnection = new HashMap<>();
        for (BankConnection connection : connections.findAllByHouseholdId(householdId)) {
            if (valuing.contains(connection.id())) {
                byConnection.put(connection.id(), state.check(connection, marker, now));
            }
        }
        Map<UUID, BankCheck> found = new HashMap<>();
        for (BankInvestmentLink link : linked) {
            BankCheck check = byConnection.get(link.connectionId());
            if (check != null) {
                found.put(link.assetId(), check);
            }
        }
        return found;
    }
}
