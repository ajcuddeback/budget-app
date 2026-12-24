package com.budgetowl.notify.service;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The hosts on the home network the administrator lets notifications go to (ADR-0074 decision 3,
 * docs/features/notifications.md rule 3): at most {@link #MAXIMUM} exact entries, {@code host} or
 * {@code host:port}.
 *
 * <p><b>Exact.</b> A destination is listed only when its host and port are an entry. An entry
 * without a port means the scheme's own (443, or 80 for {@code http}), so {@code ntfy.lan} lets
 * {@code https://ntfy.lan} through and not {@code https://ntfy.lan:2586}. Only a listed destination
 * may resolve to a private address, may use {@code http}, or may be a single-label name.
 *
 * <p>An entry that could only ever reach somewhere always refused (loopback, link-local, metadata,
 * the Docker bridge gateway, a public address that needs no listing) is refused when it is typed,
 * so the list never says something that cannot be true.
 */
public final class LanHosts {

    public static final int MAXIMUM = 10;

    private static final int LONGEST_ENTRY = 260;

    private static final Pattern HOST_NAME =
            Pattern.compile(
                    "^(?=.{1,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)*"
                            + "[a-z]([a-z0-9-]{0,61}[a-z0-9])?$");

    private static final Pattern IPV4 =
            Pattern.compile(
                    "^((25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])\\.){3}"
                            + "(25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])$");

    private static final Pattern IPV6 = Pattern.compile("^[0-9a-f:.]{2,45}$");

    private final Set<String> entries;

    private LanHosts(Set<String> entries) {
        this.entries = Set.copyOf(entries);
    }

    public static LanHosts none() {
        return new LanHosts(Set.of());
    }

    /** As stored: entries that no longer pass are dropped rather than trusted. */
    public static LanHosts of(List<String> stored) {
        Set<String> kept = new LinkedHashSet<>();
        for (String entry : stored) {
            normalize(entry).ifPresent(kept::add);
        }
        return new LanHosts(kept);
    }

    /** Why a typed list is refused: the position of the first entry that is not accepted. */
    public static final class Refused extends Exception {
        private final int index;

        Refused(int index) {
            super("refused entry " + index, null, false, false);
            this.index = index;
        }

        public int index() {
            return index;
        }
    }

    /**
     * Checks and normalises what the administrator typed: lower case, no duplicates, at most {@link
     * #MAXIMUM}.
     *
     * @throws Refused naming the first entry that is not accepted ({@code MAXIMUM} for too many)
     */
    public static List<String> checked(List<String> typed) throws Refused {
        Set<String> kept = new LinkedHashSet<>();
        for (int i = 0; i < typed.size(); i++) {
            Optional<String> entry = normalize(typed.get(i));
            if (entry.isEmpty()) {
                throw new Refused(i);
            }
            kept.add(entry.get());
        }
        if (kept.size() > MAXIMUM) {
            throw new Refused(MAXIMUM);
        }
        return List.copyOf(kept);
    }

    public List<String> entries() {
        return new ArrayList<>(entries).stream().sorted().toList();
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    /** Whether this destination's host and port are an entry, exactly. */
    public boolean lists(NotificationTarget target) {
        String host =
                target.host().contains(":")
                        ? "[" + canonicalV6(target.host()).orElse(target.host()) + "]"
                        : target.host();
        String withPort = host + ":" + target.port();
        return entries.contains(withPort)
                || target.port() == target.defaultPort() && entries.contains(host);
    }

    private static Optional<String> normalize(String typed) {
        if (typed == null) {
            return Optional.empty();
        }
        String entry = typed.strip().toLowerCase(Locale.ROOT);
        if (entry.isEmpty() || entry.length() > LONGEST_ENTRY) {
            return Optional.empty();
        }
        String host;
        String port = null;
        if (entry.startsWith("[")) {
            int close = entry.indexOf(']');
            if (close < 0) {
                return Optional.empty();
            }
            host = entry.substring(1, close);
            String rest = entry.substring(close + 1);
            if (!rest.isEmpty()) {
                if (!rest.startsWith(":")) {
                    return Optional.empty();
                }
                port = rest.substring(1);
            }
            if (!IPV6.matcher(host).matches() || !host.contains(":")) {
                return Optional.empty();
            }
            Optional<String> canonical = canonicalV6(host);
            if (canonical.isEmpty()) {
                return Optional.empty();
            }
            host = canonical.get();
        } else {
            int colon = entry.indexOf(':');
            host = colon < 0 ? entry : entry.substring(0, colon);
            port = colon < 0 ? null : entry.substring(colon + 1);
            boolean name = HOST_NAME.matcher(host).matches();
            if (!name && !IPV4.matcher(host).matches()) {
                return Optional.empty();
            }
            if (name && (host.equals("localhost") || host.endsWith(".localhost"))) {
                return Optional.empty();
            }
        }
        if (port != null && !acceptablePort(port)) {
            return Optional.empty();
        }
        if (isLiteral(host) && !literalAllowed(host)) {
            return Optional.empty();
        }
        String shown = host.contains(":") ? "[" + host + "]" : host;
        return Optional.of(port == null ? shown : shown + ":" + Integer.parseInt(port));
    }

    /**
     * One spelling per IPv6 address, so {@code fd00::5} and {@code fd00:0:0:0:0:0:0:5} are the same
     * entry and match the same destination.
     */
    private static Optional<String> canonicalV6(String literal) {
        try {
            InetAddress address = InetAddress.getByName(literal);
            return address instanceof java.net.Inet6Address
                    ? Optional.of(address.getHostAddress())
                    : Optional.empty();
        } catch (UnknownHostException notALiteral) {
            return Optional.empty();
        }
    }

    private static boolean acceptablePort(String port) {
        if (!port.matches("^[0-9]{1,5}$")) {
            return false;
        }
        int number = Integer.parseInt(port);
        return number == 80 || number == 443 || number >= 1024 && number <= 65_535;
    }

    private static boolean isLiteral(String host) {
        return host.contains(":") || IPV4.matcher(host).matches();
    }

    /** A literal entry must be a private address that is not always refused. */
    private static boolean literalAllowed(String host) {
        try {
            InetAddress address = InetAddress.getByName(host);
            return NotificationAddresses.isPrivate(address)
                    && !NotificationAddresses.isNeverAnEntry(address);
        } catch (UnknownHostException notALiteral) {
            return false;
        }
    }
}
