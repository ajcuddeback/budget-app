package com.budgetowl.common;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The rules for a "Where to pay" address (bills-and-income.md), in one place.
 *
 * <p><b>Parsed, never matched by prefix, and never fetched.</b> {@code java.net.URI} rejects
 * spaces, control characters and backslashes, and yields no host for anything that is not a
 * server-based authority — {@code javascript:}, {@code data:}, {@code file:}, {@code mailto:}, an
 * opaque or relative address — so each of those fails the host or scheme check below. No name is
 * resolved: a private host is recognised by its spelling or its IP literal alone, because a lookup
 * would be the server reaching out on an address somebody typed.
 */
public final class PayUrls {

    public static final int MAX_LENGTH = 2048;

    /**
     * The one spelling of an IPv4 address this class reads: four decimal octets, none with a
     * leading zero. A browser reads {@code 010.8.8.8} as octal and goes to the public {@code
     * 8.8.8.8}, so a leading zero is not ten; it is refused.
     */
    private static final Pattern IPV4 =
            Pattern.compile("^(0|[1-9]\\d{0,2})(\\.(0|[1-9]\\d{0,2})){3}$");

    /**
     * A label a browser reads as a number (the WHATWG URL standard's "ends in a number"): decimal
     * digits, or {@code 0x} and hex digits. A host whose last label is one is an IPv4 address to a
     * browser, whatever else it looks like.
     */
    private static final Pattern NUMERIC_LABEL = Pattern.compile("^(\\d+|0x[0-9a-f]*)$");

    private static final List<String> LOCAL_SUFFIXES =
            List.of(".localhost", ".local", ".lan", ".internal", ".home.arpa");

    private PayUrls() {}

    /** Whether {@code text} may be stored as a pay address. */
    public static boolean isAcceptable(String text) {
        if (text.isEmpty() || text.length() > MAX_LENGTH || !text.equals(text.strip())) {
            return false;
        }
        URI uri;
        try {
            uri = new URI(text);
        } catch (URISyntaxException malformed) {
            return false;
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost();
        if (uri.isOpaque() || host == null || host.isEmpty() || uri.getRawUserInfo() != null) {
            return false;
        }
        return switch (scheme) {
            case "https" -> true;
            case "http" -> isLocalOrPrivate(host.toLowerCase(Locale.ROOT));
            default -> false;
        };
    }

    /**
     * What a person is shown: the host, lower case, a leading {@code www.} dropped. Null for an
     * address that has none, which an accepted one always has.
     */
    public static String host(String url) {
        if (url == null) {
            return null;
        }
        try {
            String host = new URI(url).getHost();
            if (host == null) {
                return null;
            }
            String lower = host.toLowerCase(Locale.ROOT);
            return lower.startsWith("www.") ? lower.substring(4) : lower;
        } catch (URISyntaxException malformed) {
            return null;
        }
    }

    private static boolean isLocalOrPrivate(String host) {
        if (endsInANumber(host)) {
            // An IP address to a browser: private only in its one canonical spelling. A decimal or
            // hex integer (167772161, 0x0a000001), a short form (10.1), an octal or hex octet
            // (010.8.8.8, 0x0a.0.0.1) or a trailing dot all go somewhere this check cannot vouch
            // for, so plain http is refused.
            return IPV4.matcher(host).matches() && isPrivateIpv4(host.split("\\."));
        }
        if ("localhost".equals(host) || (!host.contains(".") && !host.startsWith("["))) {
            return true;
        }
        for (String suffix : LOCAL_SUFFIXES) {
            if (host.endsWith(suffix)) {
                return true;
            }
        }
        if (host.startsWith("[") && host.endsWith("]")) {
            return isPrivateIpv6(host.substring(1, host.length() - 1));
        }
        return false;
    }

    /**
     * Whether a browser would parse {@code host} as IPv4: its last label, a trailing dot aside, is
     * a number.
     */
    private static boolean endsInANumber(String host) {
        if (host.startsWith("[")) {
            return false;
        }
        String[] labels = host.split("\\.", -1);
        String last = labels[labels.length - 1];
        if (last.isEmpty() && labels.length > 1) {
            last = labels[labels.length - 2];
        }
        return !last.isEmpty() && NUMERIC_LABEL.matcher(last).matches();
    }

    private static boolean isPrivateIpv4(String[] parts) {
        int[] octets = new int[4];
        for (int index = 0; index < 4; index++) {
            octets[index] = Integer.parseInt(parts[index]);
            if (octets[index] > 255) {
                return false;
            }
        }
        int a = octets[0];
        int b = octets[1];
        return a == 10
                || a == 127
                || (a == 172 && b >= 16 && b <= 31)
                || (a == 192 && b == 168)
                || (a == 169 && b == 254);
    }

    /**
     * An IPv6 literal. {@code InetAddress.getByName} parses a string with a colon as a literal and
     * performs no lookup; anything else is refused before it gets here.
     */
    private static boolean isPrivateIpv6(String literal) {
        if (!literal.contains(":")) {
            return false;
        }
        try {
            InetAddress address = InetAddress.getByName(literal);
            if (!(address instanceof Inet6Address)) {
                return false;
            }
            byte first = address.getAddress()[0];
            return address.isLoopbackAddress()
                    || address.isLinkLocalAddress()
                    || (first & 0xfe) == 0xfc;
        } catch (UnknownHostException notALiteral) {
            return false;
        }
    }
}
