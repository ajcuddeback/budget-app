package com.budgetowl.notify.service;

import com.budgetowl.bank.domain.Secret;
import com.budgetowl.notify.domain.DestinationKind;
import java.util.Optional;

/**
 * A destination as typed (rule 5). Every field but the kind is a secret or part of one, so this
 * prints none of them.
 *
 * @param token a new ntfy token; empty for none, or to keep the saved one with {@code keepToken}
 * @param keepToken keep the saved token, allowed only for the same host and port (rule 8)
 */
public record NewDestination(
        DestinationKind kind,
        Optional<Secret> serverUrl,
        Optional<Secret> topic,
        Optional<Secret> token,
        boolean keepToken,
        Optional<Secret> webhookUrl) {

    @Override
    public String toString() {
        return "NewDestination[kind=" + kind + "]";
    }
}
