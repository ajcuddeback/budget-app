package com.budgetowl.notify.service;

import java.util.Locale;

/**
 * Where one message goes, parsed and checked by {@link NotificationUrlPolicy}. Carries a secret
 * (the path is a topic or a webhook's key), so it never prints one.
 *
 * @param host a DNS name, an IPv4 literal, or an IPv6 literal without brackets
 * @param pathAndQuery starting with {@code /}
 */
public record NotificationTarget(boolean https, String host, int port, String pathAndQuery) {

    public String scheme() {
        return https ? "https" : "http";
    }

    public int defaultPort() {
        return https ? 443 : 80;
    }

    /** What a member is shown: the host, and the port when it is not the scheme's own. */
    public String displayHost() {
        String name = host.contains(":") ? "[" + host + "]" : host;
        return port == defaultPort() ? name : name + ":" + port;
    }

    /** The URL, to be sealed. */
    public String url() {
        String name = host.contains(":") ? "[" + host + "]" : host;
        String authority = port == defaultPort() ? name : name + ":" + port;
        return scheme() + "://" + authority + pathAndQuery;
    }

    /**
     * Whether a token saved for {@code other} may go here: the same scheme, host and port (rule 8),
     * so a token never moves to another server, nor from {@code https} to {@code http}.
     */
    public boolean sameServer(NotificationTarget other) {
        return https == other.https
                && port == other.port
                && host.toLowerCase(Locale.ROOT).equals(other.host.toLowerCase(Locale.ROOT));
    }

    @Override
    public String toString() {
        return "NotificationTarget[" + displayHost() + "]";
    }
}
