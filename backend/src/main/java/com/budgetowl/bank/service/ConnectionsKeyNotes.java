package com.budgetowl.bank.service;

/**
 * What start-up learned about the connections key besides the key itself (ADR-0077).
 *
 * @param fileUnused {@code BUDGETOWL_CONNECTIONS_KEY} is set and a key file exists too: the
 *     variable wins, so the file is not used
 */
public record ConnectionsKeyNotes(boolean fileUnused) {}
