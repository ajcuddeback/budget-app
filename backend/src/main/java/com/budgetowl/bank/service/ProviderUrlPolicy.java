package com.budgetowl.bank.service;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Which URLs the server will call for a bank provider (control C6): {@code https}, port 443, a host
 * exactly on the allowlist, no query, no fragment.
 *
 * <p>The claim URL carries no user info. The access URL must carry it, and it is turned into an
 * {@code Authorization} header here, so the HTTP client never sees a URL with a password in it.
 */
public final class ProviderUrlPolicy {

    /** SimpleFIN Bridge, and its beta host. */
    public static final List<String> DEFAULT_SIMPLEFIN_HOSTS =
            List.of("bridge.simplefin.org", "beta-bridge.simplefin.org");

    private static final int HTTPS_PORT = 443;
    private static final int MAXIMUM_URL_LENGTH = 2048;

    /** A DNS name whose last label is not a number, so no form of IP address passes. */
    private static final Pattern HOST_NAME =
            Pattern.compile(
                    "^(?=.{1,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)*"
                            + "[a-z]([a-z0-9-]{0,61}[a-z0-9])?$");

    private static final Pattern PRINTABLE_ASCII = Pattern.compile("^[!-~]+$");

    private final Set<String> hosts;

    /**
     * @param allowed replaces the defaults when it is not empty
     * @throws IllegalStateException for an entry that is not a plain host name
     */
    public ProviderUrlPolicy(List<String> allowed) {
        Set<String> names = new LinkedHashSet<>();
        for (String entry : allowed) {
            String host = entry.strip().toLowerCase(Locale.ROOT);
            if (host.isEmpty()) {
                continue;
            }
            if (!HOST_NAME.matcher(host).matches()) {
                // The entry is not repeated: somebody may have pasted an access URL here.
                throw new IllegalStateException(
                        "BUDGETOWL_SIMPLEFIN_HOSTS takes plain host names separated by commas:"
                                + " no scheme, port, path, wildcard or IP address.");
            }
            names.add(host);
        }
        this.hosts = names.isEmpty() ? Set.copyOf(DEFAULT_SIMPLEFIN_HOSTS) : Set.copyOf(names);
    }

    public Set<String> hosts() {
        return hosts;
    }

    /** An address this policy allows: an allowlisted host and the path exactly as written. */
    record Endpoint(String host, String path) {
        @Override
        public String toString() {
            return "Endpoint[" + host + "]";
        }
    }

    /** An access URL split into where to call and how to authenticate. */
    record Access(Endpoint endpoint, String authorization) {
        @Override
        public String toString() {
            return "Access[" + endpoint.host() + "]";
        }
    }

    Optional<Endpoint> claimUrl(String text) {
        return parse(text).filter(uri -> uri.getRawUserInfo() == null).map(this::endpoint);
    }

    Optional<Access> accessUrl(String text) {
        Optional<URI> parsed = parse(text);
        if (parsed.isEmpty()) {
            return Optional.empty();
        }
        String userInfo = parsed.get().getRawUserInfo();
        int colon = userInfo == null ? -1 : userInfo.indexOf(':');
        if (colon < 1) {
            return Optional.empty();
        }
        String credentials =
                decode(userInfo.substring(0, colon)) + ":" + decode(userInfo.substring(colon + 1));
        String header =
                "Basic "
                        + Base64.getEncoder()
                                .encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
        return Optional.of(new Access(endpoint(parsed.get()), header));
    }

    private Endpoint endpoint(URI uri) {
        String path = uri.getRawPath() == null ? "" : uri.getRawPath();
        return new Endpoint(uri.getHost().toLowerCase(Locale.ROOT), path);
    }

    private static String decode(String part) {
        // URLDecoder is for forms, where "+" is a space. In a URL it is a plus.
        return URLDecoder.decode(part.replace("+", "%2B"), StandardCharsets.UTF_8);
    }

    /** Everything common to both kinds of URL. Never throws with the text in a message. */
    private Optional<URI> parse(String text) {
        if (text == null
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
        boolean allowed =
                "https".equalsIgnoreCase(uri.getScheme())
                        && uri.getHost() != null
                        && hosts.contains(uri.getHost().toLowerCase(Locale.ROOT))
                        && (uri.getPort() == -1 || uri.getPort() == HTTPS_PORT)
                        && uri.getRawQuery() == null
                        && uri.getRawFragment() == null;
        return allowed ? Optional.of(uri) : Optional.empty();
    }
}
