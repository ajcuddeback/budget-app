package com.budgetowl.bank.service;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.function.Predicate;
import org.apache.hc.client5.http.DnsResolver;

/**
 * The only name resolution the bank client does (controls C7 and C8). Every address in the answer
 * must be acceptable, or the whole answer is refused, and the client connects to exactly the
 * addresses returned here, so there is no second lookup for a rebinding answer to win.
 */
final class ProviderDnsResolver implements DnsResolver {

    /** {@code InetAddress::getAllByName} in production. */
    @FunctionalInterface
    interface Lookup {
        InetAddress[] allByName(String host) throws UnknownHostException;
    }

    private final Lookup lookup;
    private final Predicate<InetAddress> acceptable;

    ProviderDnsResolver(Lookup lookup, Predicate<InetAddress> acceptable) {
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
                throw new UnknownHostException("an address that is not public");
            }
        }
        return answer.clone();
    }

    @Override
    public String resolveCanonicalHostname(String host) {
        // Never a reverse or CNAME lookup: nothing here may rename the host TLS is checked against.
        return host;
    }
}
