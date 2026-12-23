package com.budgetowl.bank.service;

import com.budgetowl.bank.domain.FetchWindow;
import com.budgetowl.bank.domain.ProviderAccounts;
import com.budgetowl.bank.domain.ProviderId;
import com.budgetowl.bank.domain.Secret;

/**
 * A source of bank data, read-only (ADR-0020, ADR-0066). There is deliberately no way to write.
 *
 * <p>Both calls reach the network, so neither is ever made inside a database transaction.
 */
public interface BankDataProvider {

    ProviderId id();

    /**
     * Turns a single-use setup token into the long-lived access credential.
     *
     * @return the credential, already checked, ready to be sealed
     */
    Secret claim(Secret setupToken) throws ProviderException;

    /** The accounts and their posted rows in the window. One outbound request. */
    ProviderAccounts fetchAccounts(Secret credential, FetchWindow window) throws ProviderException;
}
