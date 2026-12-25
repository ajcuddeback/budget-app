package com.budgetowl.notify.domain;

/**
 * Why a send did not arrive, as coarsely as is still useful (docs/features/notifications.md, A12):
 * a member learns whether to fix the address, the server or the token, and nothing that maps a
 * network.
 */
public enum DeliveryFailure {
    /** The host resolves to an address that is not allowed, or the URL no longer passes. */
    ADDRESS_REFUSED,
    /** No answer, a timeout, a refused connection or a failed TLS handshake. */
    UNREACHABLE,
    /** The server answered with something other than success: an error or a redirect. */
    REJECTED,
    /** The instance key that sealed the destination is not configured. */
    KEY_UNAVAILABLE
}
