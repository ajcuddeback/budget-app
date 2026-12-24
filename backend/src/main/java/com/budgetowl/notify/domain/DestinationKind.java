package com.budgetowl.notify.domain;

/** Where a member's notifications go (docs/features/notifications.md rule 5). */
public enum DestinationKind {
    /** An ntfy topic: {@code POST <server>/<topic>}, plain text, an optional bearer token. */
    NTFY,
    /** Any URL: {@code POST} of a small JSON body. */
    WEBHOOK
}
