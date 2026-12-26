package com.budgetowl.bank.service;

/**
 * Where the instance's connections key came from (ADR-0077). On the wire as its name, and the only
 * thing about the key that ever leaves the server: never the key, its id or the file's path.
 */
public enum ConnectionsKeySource {
    /** {@code BUDGETOWL_CONNECTIONS_KEY}, from the server's settings file or its environment. */
    ENVIRONMENT,
    /** The key file the server made and keeps itself. */
    MANAGED,
    /** Neither: no variable, and the key file could not be read or made. The log says why. */
    UNAVAILABLE
}
