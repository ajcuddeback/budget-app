package com.budgetowl.notify.service;

import com.budgetowl.common.Money;
import com.budgetowl.notify.domain.NotificationEvent;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Puts alerts into words (docs/features/notifications.md rule 19).
 *
 * <p><b>By default a message names nothing and counts no money</b>: "A bill is due tomorrow. Open
 * Nightjar Budget to see it." Only with {@code includeDetails} does it name a bill and its expected
 * amount, a connection's Nightjar Budget accounts, or a job. Nothing here is ever given a balance,
 * an account number, a payee or a bank's own account name, so none can appear.
 *
 * <p>English only: the server has no translations (an accepted limit, ADR-0074).
 */
public final class NotificationContent {

    /** At most this many items are named; the rest are counted. */
    static final int MOST_NAMED = 5;

    /** A name is cut to this length. */
    static final int LONGEST_NAME = 60;

    private NotificationContent() {}

    public static NotificationMessage test() {
        return new NotificationMessage(
                NotificationEvent.TEST,
                "This is a test from Nightjar Budget. Notifications are working.",
                0);
    }

    /**
     * One message for alerts of one kind.
     *
     * @throws IllegalArgumentException for none, or for alerts of different kinds
     */
    public static NotificationMessage of(
            List<Alert> alerts, boolean includeDetails, LocalDate today) {
        if (alerts.isEmpty()) {
            throw new IllegalArgumentException("no alerts");
        }
        NotificationEvent kind = alerts.getFirst().kind();
        if (alerts.stream().anyMatch(alert -> alert.kind() != kind)) {
            throw new IllegalArgumentException("one kind per message");
        }
        List<Alert> ordered = new ArrayList<>(alerts);
        ordered.sort(
                Comparator.comparing(
                        Alert::dueDate, Comparator.nullsLast(Comparator.naturalOrder())));
        String text =
                switch (kind) {
                    case BILL_DUE, DEBT_PAYMENT_DUE ->
                            includeDetails ? dueNamed(ordered, today) : dueCounted(ordered, today);
                    case BANK_SYNC -> includeDetails ? bankNamed(ordered) : bankCounted(ordered);
                    case SYSTEM_HEALTH -> includeDetails ? jobNamed(ordered) : jobCounted(ordered);
                    case TEST -> throw new IllegalArgumentException("a test is not an alert");
                };
        return new NotificationMessage(kind, text, alerts.size());
    }

    // ------------------------------------------------------------------ bills and debt payments

    private static String dueCounted(List<Alert> alerts, LocalDate today) {
        boolean debt = alerts.getFirst().kind() == NotificationEvent.DEBT_PAYMENT_DUE;
        String one = debt ? "A debt payment" : "A bill";
        if (alerts.size() == 1) {
            return one
                    + " is due "
                    + when(alerts.getFirst().dueDate(), today)
                    + ". Open Nightjar to see it.";
        }
        String many = debt ? " debt payments" : " bills";
        LocalDate last = alerts.getLast().dueDate();
        return alerts.size()
                + many
                + " are due "
                + within(last, today)
                + ". Open Nightjar to see them.";
    }

    private static String dueNamed(List<Alert> alerts, LocalDate today) {
        boolean debt = alerts.getFirst().kind() == NotificationEvent.DEBT_PAYMENT_DUE;
        if (alerts.size() == 1) {
            Alert alert = alerts.getFirst();
            return named(alert.name(), debt ? "A debt payment" : "A bill")
                    + " is due "
                    + when(alert.dueDate(), today)
                    + amountSuffix(alert.amount())
                    + ".";
        }
        List<String> items = new ArrayList<>();
        for (Alert alert : alerts.subList(0, Math.min(MOST_NAMED, alerts.size()))) {
            String amount = alert.amount() == null ? "" : ", " + amount(alert.amount());
            items.add(
                    named(alert.name(), debt ? "A payment" : "A bill")
                            + amount
                            + ", "
                            + when(alert.dueDate(), today));
        }
        return (debt ? "Debt payments due soon: " : "Bills due soon: ")
                + String.join("; ", items)
                + more(alerts.size())
                + ".";
    }

    private static String when(LocalDate due, LocalDate today) {
        long days = ChronoUnit.DAYS.between(today, due);
        if (days <= 0) {
            return "today";
        }
        return days == 1 ? "tomorrow" : "in " + days + " days";
    }

    private static String within(LocalDate last, LocalDate today) {
        long days = ChronoUnit.DAYS.between(today, last);
        if (days <= 0) {
            return "today";
        }
        return days == 1 ? "by tomorrow" : "in the next " + days + " days";
    }

    private static String amountSuffix(Money amount) {
        return amount == null ? "" : ": " + amount(amount);
    }

    /** The currency's own minor unit, then its code: "1200.00 GBP". No grouping, no symbol. */
    static String amount(Money money) {
        int digits = Math.max(0, money.currency().getDefaultFractionDigits());
        return money.amount().setScale(digits, RoundingMode.HALF_EVEN).toPlainString()
                + " "
                + money.currency().getCurrencyCode();
    }

    // ---------------------------------------------------------------------------- bank sync

    private static String bankCounted(List<Alert> alerts) {
        if (alerts.size() == 1) {
            return "A bank connection needs attention. Open Nightjar to see it.";
        }
        return alerts.size() + " bank connections need attention. Open Nightjar to see them.";
    }

    private static String bankNamed(List<Alert> alerts) {
        if (alerts.size() == 1) {
            Alert alert = alerts.getFirst();
            return connection(alert) + " " + trouble(alert.trouble()) + ".";
        }
        List<String> items = new ArrayList<>();
        for (Alert alert : alerts.subList(0, Math.min(MOST_NAMED, alerts.size()))) {
            items.add(connection(alert) + " " + trouble(alert.trouble()));
        }
        return "Bank connections need attention: "
                + String.join("; ", items)
                + more(alerts.size())
                + ".";
    }

    private static String connection(Alert alert) {
        List<String> names =
                alert.accounts().stream()
                        .map(NotificationContent::clean)
                        .filter(name -> !name.isEmpty())
                        .limit(MOST_NAMED)
                        .toList();
        return names.isEmpty()
                ? "A bank connection"
                : "The bank connection for " + String.join(", ", names);
    }

    private static String trouble(Alert.BankTrouble trouble) {
        if (trouble == null) {
            return "needs attention";
        }
        return switch (trouble) {
            case NEEDS_RELINKING -> "needs re-linking";
            case PAUSED -> "is paused";
            case KEY_MISSING -> "cannot be used until the server's key is set";
            case NOT_SYNCING -> "has not synced for a day";
        };
    }

    // ------------------------------------------------------------------------ system health

    private static String jobCounted(List<Alert> alerts) {
        if (alerts.size() == 1) {
            return "A background job on your Nightjar Budget server failed."
                    + " Open Admin, System health to see it.";
        }
        return alerts.size()
                + " background jobs on your Nightjar Budget server failed."
                + " Open Admin, System health to see them.";
    }

    private static String jobNamed(List<Alert> alerts) {
        List<String> names = new ArrayList<>();
        for (Alert alert : alerts.subList(0, Math.min(MOST_NAMED, alerts.size()))) {
            names.add(named(alert.name(), "background"));
        }
        if (alerts.size() == 1) {
            return "The " + names.getFirst() + " job on your Nightjar Budget server failed.";
        }
        return "Background jobs failed on your Nightjar Budget server: "
                + String.join(", ", names)
                + more(alerts.size())
                + ".";
    }

    // ------------------------------------------------------------------------------ helpers

    private static String named(String name, String otherwise) {
        String cleaned = clean(name);
        return cleaned.isEmpty() ? otherwise : cleaned;
    }

    private static String more(int total) {
        return total > MOST_NAMED ? ", and " + (total - MOST_NAMED) + " more" : "";
    }

    /** No control characters, one space at a time, at most {@link #LONGEST_NAME} characters. */
    static String clean(String name) {
        if (name == null) {
            return "";
        }
        String flat =
                name.codePoints()
                        .map(c -> Character.isISOControl(c) || Character.isWhitespace(c) ? ' ' : c)
                        .collect(
                                StringBuilder::new,
                                StringBuilder::appendCodePoint,
                                StringBuilder::append)
                        .toString()
                        .replaceAll(" +", " ")
                        .strip();
        if (flat.codePointCount(0, flat.length()) <= LONGEST_NAME) {
            return flat;
        }
        return flat.substring(0, flat.offsetByCodePoints(0, LONGEST_NAME)).strip() + "…";
    }

    /** A job's key as words: {@code BANK_SYNC} is "bank sync". */
    public static String jobLabel(String key) {
        return key.toLowerCase(Locale.ROOT).replace('_', ' ');
    }
}
