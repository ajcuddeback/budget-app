package com.budgetowl.notify.service;

import com.budgetowl.common.Money;
import com.budgetowl.notify.domain.NotificationEvent;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * One thing a member should hear about, before it is put into words.
 *
 * <p>Names and amounts are carried so {@link NotificationContent} can include them <em>when the
 * member has asked</em>; they never reach a log ({@link #toString()} is redacted).
 *
 * @param key what makes it this alert and no other, e.g. the bill and the occurrence's due date;
 *     claimed in {@code notification_deliveries}
 * @param dueDate for a bill or a debt payment: the occurrence's due date
 * @param name the bill's name or the job's label; null when there is none
 * @param amount a bill's expected amount; null for anything else. Never a balance
 * @param accounts a bank connection's Nightjar Budget account names; empty otherwise
 * @param trouble for a bank connection: what is wrong with it
 */
public record Alert(
        NotificationEvent kind,
        String key,
        LocalDate dueDate,
        String name,
        Money amount,
        List<String> accounts,
        BankTrouble trouble) {

    /** What is wrong with a bank connection, in the words a message uses. */
    public enum BankTrouble {
        NEEDS_RELINKING,
        PAUSED,
        KEY_MISSING,
        NOT_SYNCING
    }

    public Alert {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(key, "key");
        accounts = accounts == null ? List.of() : List.copyOf(accounts);
        if (kind == NotificationEvent.TEST) {
            throw new IllegalArgumentException("a test is not an alert");
        }
    }

    public static Alert bill(
            NotificationEvent kind, String key, LocalDate dueDate, String name, Money amount) {
        return new Alert(kind, key, dueDate, name, amount, List.of(), null);
    }

    public static Alert bank(String key, List<String> accounts, BankTrouble trouble) {
        return new Alert(NotificationEvent.BANK_SYNC, key, null, null, null, accounts, trouble);
    }

    public static Alert job(String key, String label) {
        return new Alert(NotificationEvent.SYSTEM_HEALTH, key, null, label, null, List.of(), null);
    }

    @Override
    public String toString() {
        return "Alert[kind=" + kind + "]";
    }
}
