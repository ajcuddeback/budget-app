package com.budgetowl.bank.domain;

/** Why a connection is suspended (rules 4a and 4b). */
public enum SuspendReason {
    /** Its owner was removed, demoted or deactivated. Reconnect or delete; never resumed. */
    OWNER_LOST_ROLE,
    /** The database was restored. An owner confirms it. */
    RESTORED
}
