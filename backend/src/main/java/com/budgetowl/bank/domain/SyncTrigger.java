package com.budgetowl.bank.domain;

/** Why a sync ran. Also the kind of the provider call it counts. */
public enum SyncTrigger {
    SCHEDULE,
    SYNC_NOW,
    LINKS_SAVED
}
