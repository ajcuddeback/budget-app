package com.budgetowl.notify.service;

import com.budgetowl.bank.service.PublicAddresses;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;

/**
 * Which addresses a notification may be sent to (docs/features/notifications.md rule 3, ADR-0074).
 *
 * <ul>
 *   <li><b>Never:</b> anything {@link PublicAddresses} does not call public and that is not one of
 *       the private ranges below — loopback, unspecified, link-local (with {@code
 *       169.254.169.254}), multicast, reserved, documentation, benchmarking, 6to4, Teredo, mapped
 *       and compatible IPv6 — and the cloud metadata services that sit inside an otherwise
 *       acceptable range: {@code 168.63.129.16}, {@code 100.100.100.200} and {@code fd00:ec2::254}.
 *   <li><b>Only with the administrator's home network switch:</b> RFC 1918 ({@code 10/8}, {@code
 *       172.16/12}, {@code 192.168/16}), shared address space {@code 100.64/10}, unique local
 *       {@code fc00::/7}.
 *   <li><b>Plain {@code http}</b> only to one of those private addresses, so a message or a token
 *       never crosses the internet in clear.
 * </ul>
 */
public final class NotificationAddresses {

    private NotificationAddresses() {}

    /**
     * @param lanAllowed the administrator's switch
     * @param plainHttp whether the request would go without TLS
     */
    public static boolean acceptable(InetAddress address, boolean lanAllowed, boolean plainHttp) {
        if (isMetadata(address)) {
            return false;
        }
        if (isPrivate(address)) {
            return lanAllowed;
        }
        return !plainHttp && PublicAddresses.isPublic(address);
    }

    /** RFC 1918, {@code 100.64/10} and {@code fc00::/7}. */
    static boolean isPrivate(InetAddress address) {
        byte[] b = address.getAddress();
        if (address instanceof Inet4Address) {
            int first = b[0] & 0xff;
            int second = b[1] & 0xff;
            return first == 10
                    || first == 172 && second >= 16 && second <= 31
                    || first == 192 && second == 168
                    || first == 100 && second >= 64 && second <= 127;
        }
        return address instanceof Inet6Address && (b[0] & 0xfe) == 0xfc;
    }

    /** Metadata services inside ranges that are otherwise acceptable. */
    static boolean isMetadata(InetAddress address) {
        byte[] b = address.getAddress();
        if (address instanceof Inet4Address) {
            int first = b[0] & 0xff;
            int second = b[1] & 0xff;
            int third = b[2] & 0xff;
            int fourth = b[3] & 0xff;
            return first == 168 && second == 63 && third == 129 && fourth == 16
                    || first == 100 && second == 100 && third == 100 && fourth == 200
                    || first == 169 && second == 254;
        }
        // fd00:ec2::254
        byte[] ec2 = {(byte) 0xfd, 0, 0x0e, (byte) 0xc2, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0x02, 0x54};
        return java.util.Arrays.equals(b, ec2);
    }
}
