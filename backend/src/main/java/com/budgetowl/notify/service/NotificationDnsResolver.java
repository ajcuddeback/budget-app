package com.budgetowl.notify.service;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.function.Predicate;
import org.apache.hc.client5.http.DnsResolver;

/**
 * The only name resolution a notification send does (ADR-0074 decision 3). Every address in the
 * answer must be acceptable or the whole answer is refused, and the client connects to exactly
 * these addresses, so there is no second lookup for a rebinding answer to win.
 */
final class NotificationDnsResolver implements DnsResolver {

    /** {@code InetAddress::getAllByName} in production; it parses an IP literal without DNS. */
    @FunctionalInterface
    interface Lookup {
        InetAddress[] allByName(String host) throws UnknownHostException;
    }

    /** Thrown for an answer with an address that is not allowed, so it is told from no answer. */
    static final class RefusedAddressException extends UnknownHostException {
        RefusedAddressException() {
            super("an address that is not allowed");
        }
    }

    private final Lookup lookup;
    private final Predicate<InetAddress> acceptable;

    NotificationDnsResolver(Lookup lookup, Predicate<InetAddress> acceptable) {
        this.lookup = lookup;
        this.acceptable = acceptable;
    }

    @Override
    public InetAddress[] resolve(String host) throws UnknownHostException {
        InetAddress[] answer = lookup.allByName(host);
        if (answer == null || answer.length == 0) {
            throw new UnknownHostException("no address");
        }
        for (InetAddress address : answer) {
            if (!acceptable.test(address)) {
                throw new RefusedAddressException();
            }
        }
        return answer.clone();
    }

    @Override
    public String resolveCanonicalHostname(String host) {
        // Never a reverse or CNAME lookup: nothing may rename the host TLS is checked against.
        return host;
    }
}
