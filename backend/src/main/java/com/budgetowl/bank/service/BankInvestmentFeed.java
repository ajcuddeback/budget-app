package com.budgetowl.bank.service;

import com.budgetowl.asset.service.InvestmentBankFeed;
import com.budgetowl.bank.domain.BankConnection;
import com.budgetowl.bank.domain.BankInvestmentLink;
import com.budgetowl.bank.persistence.BankConnectionRepository;
import com.budgetowl.bank.persistence.BankInvestmentLinkRepository;
import com.budgetowl.common.BankCheck;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The {@code bankCheck} on a bank-valued investment (#174, rule 33b). Reads only. Each connection's
 * live state is worked out once, however many investments it values.
 */
@Service
public class BankInvestmentFeed implements InvestmentBankFeed {

    private final BankInvestmentLinkRepository links;
    private final BankConnectionRepository connections;
    private final ConnectionState state;
    private final Clock clock;

    public BankInvestmentFeed(
            BankInvestmentLinkRepository links,
            BankConnectionRepository connections,
            ConnectionState state,
            Clock clock) {
        this.links = links;
        this.connections = connections;
        this.state = state;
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
        Map<UUID, BankCheck> byConnection = new HashMap<>();
        for (BankConnection connection : connections.findAllByHouseholdId(householdId)) {
            byConnection.put(connection.id(), state.check(connection, now));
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
