package com.budgetowl.notify.service;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Which destinations a member may save, and which a send may use (docs/features/notifications.md
 * rule 6, ADR-0074). The shape only: where the host resolves is {@link NotificationAddresses}'s, at
 * every send.
 *
 * <ul>
 *   <li>{@code https}, or {@code http} only to a host the administrator listed ({@link LanHosts}).
 *   <li>A DNS name (not {@code localhost}), an IPv4 literal or a bracketed IPv6 literal. A
 *       single-label name ({@code db}, {@code api}: what a container network answers to) only when
 *       it is listed exactly.
 *   <li>The scheme's port, or a port from 1024 up: no request to a mail or other system service.
 *   <li>No user name or password, no fragment; a query only on a webhook.
 *   <li>At most 2,048 printable ASCII characters.
 * </ul>
 *
 * <p>Nothing here throws with the text in a message: it may be a webhook's key.
 */
public final class NotificationUrlPolicy {

    public static final int MAXIMUM_URL_LENGTH = 2048;

    /** An ntfy topic: what ntfy itself accepts. */
    private static final Pattern TOPIC = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");

    /** An ntfy access token, or any bearer token: printable, no spaces. */
    private static final Pattern TOKEN = Pattern.compile("^[!-~]{1,256}$");

    private static final Pattern PRINTABLE_ASCII = Pattern.compile("^[!-~]+$");

    /** A DNS name whose last label is not a number, so an IP address never passes as a name. */
    private static final Pattern HOST_NAME =
            Pattern.compile(
                    "^(?=.{1,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)*"
                            + "[a-z]([a-z0-9-]{0,61}[a-z0-9])?$");

    private static final Pattern IPV4 =
            Pattern.compile(
                    "^((25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])\\.){3}"
                            + "(25[0-5]|2[0-4][0-9]|1[0-9]{2}|[1-9]?[0-9])$");

    private static final Pattern IPV6 = Pattern.compile("^[0-9a-f:.]{2,45}$");

    private static final int LOWEST_OTHER_PORT = 1024;

    private NotificationUrlPolicy() {}

    /** Why a destination is refused; names the request field, never the value. */
    public static final class Refused extends Exception {
        private final String field;

        Refused(String field) {
            super("refused " + field, null, false, false);
            this.field = field;
        }

        public String field() {
            return field;
        }
    }

    /**
     * An ntfy server and topic: {@code POST <server>/<topic>}.
     *
     * @throws Refused naming {@code serverUrl} or {@code topic}
     */
    public static NotificationTarget ntfy(String serverUrl, String topic, LanHosts lan)
            throws Refused {
        if (topic == null || !TOPIC.matcher(topic).matches()) {
            throw new Refused("topic");
        }
        String trimmed = serverUrl == null ? null : serverUrl.strip();
        while (trimmed != null && trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        NotificationTarget server =
                parse(trimmed, lan, false).orElseThrow(() -> new Refused("serverUrl"));
        String path = server.pathAndQuery().equals("/") ? "" : server.pathAndQuery();
        return new NotificationTarget(
                server.https(), server.host(), server.port(), path + "/" + topic);
    }

    /**
     * @throws Refused naming {@code webhookUrl}
     */
    public static NotificationTarget webhook(String url, LanHosts lan) throws Refused {
        return parse(url == null ? null : url.strip(), lan, true)
                .orElseThrow(() -> new Refused("webhookUrl"));
    }

    /**
     * A URL that was sealed, read back for a send: the same rules, with the administrator's list as
     * it is now. Empty if it no longer passes.
     */
    public static Optional<NotificationTarget> stored(String url, LanHosts lan) {
        return parse(url, lan, true);
    }

    /**
     * @throws Refused naming {@code token}
     */
    public static void requireToken(String token) throws Refused {
        if (token == null || !TOKEN.matcher(token).matches()) {
            throw new Refused("token");
        }
    }

    private static Optional<NotificationTarget> parse(
            String text, LanHosts lan, boolean queryAllowed) {
        if (text == null
                || text.isEmpty()
                || text.length() > MAXIMUM_URL_LENGTH
                || !PRINTABLE_ASCII.matcher(text).matches()) {
            return Optional.empty();
        }
        URI uri;
        try {
            uri = new URI(text).parseServerAuthority();
        } catch (URISyntaxException malformed) {
            return Optional.empty();
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        boolean https = "https".equals(scheme);
        if (!https && !"http".equals(scheme)) {
            return Optional.empty();
        }
        if (uri.getRawUserInfo() != null
                || uri.getRawFragment() != null
                || uri.getHost() == null
                || (!queryAllowed && uri.getRawQuery() != null)) {
            return Optional.empty();
        }
        Optional<String> host = host(uri.getHost().toLowerCase(Locale.ROOT));
        if (host.isEmpty()) {
            return Optional.empty();
        }
        int defaultPort = https ? 443 : 80;
        int port = uri.getPort() == -1 ? defaultPort : uri.getPort();
        if (port != defaultPort && (port < LOWEST_OTHER_PORT || port > 65_535)) {
            return Optional.empty();
        }
        String path =
                uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
        String query = uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery();
        NotificationTarget target = new NotificationTarget(https, host.get(), port, path + query);
        boolean listed = lan.lists(target);
        boolean singleLabel = !host.get().contains(".") && !host.get().contains(":");
        if (!https && !listed || singleLabel && !listed) {
            return Optional.empty();
        }
        return Optional.of(target);
    }

    private static Optional<String> host(String host) {
        if (host.startsWith("[") && host.endsWith("]")) {
            String literal = host.substring(1, host.length() - 1);
            return IPV6.matcher(literal).matches() && literal.contains(":")
                    ? Optional.of(literal)
                    : Optional.empty();
        }
        if (IPV4.matcher(host).matches()) {
            return Optional.of(host);
        }
        if (HOST_NAME.matcher(host).matches()
                && !host.equals("localhost")
                && !host.endsWith(".localhost")) {
            return Optional.of(host);
        }
        return Optional.empty();
    }
}
