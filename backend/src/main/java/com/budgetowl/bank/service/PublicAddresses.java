package com.budgetowl.bank.service;

import java.net.Inet4Address;
import java.net.InetAddress;

/**
 * Whether an address is on the public internet (control C7). Anything not known to be public is
 * refused.
 *
 * <p>IPv6 is judged the other way round from IPv4: only global unicast ({@code 2000::/3}) is
 * accepted, so loopback, link-local, ULA, IPv4-mapped, IPv4-compatible, NAT64, multicast and
 * whatever is assigned next are all outside it. The special blocks inside {@code 2000::/3} are then
 * taken out.
 *
 * <p>Public because notification destinations (ADR-0074) are judged by the same rule first.
 */
public final class PublicAddresses {

    private PublicAddresses() {}

    public static boolean isPublic(InetAddress address) {
        byte[] bytes = address.getAddress();
        return address instanceof Inet4Address ? isPublicV4(bytes) : isPublicV6(bytes);
    }

    private static boolean isPublicV4(byte[] b) {
        int first = b[0] & 0xff;
        int second = b[1] & 0xff;
        int third = b[2] & 0xff;
        return switch (first) {
            case 0, 10, 127 -> false;
            case 100 -> second < 64 || second > 127;
            // Azure's platform address: public in form, but it answers from inside the host.
            case 168 -> !(second == 63 && third == 129 && (b[3] & 0xff) == 16);
            case 169 -> second != 254;
            case 172 -> second < 16 || second > 31;
            case 192 ->
                    !(second == 168
                            || second == 0 && (third == 0 || third == 2)
                            || second == 88 && third == 99);
            case 198 -> !(second == 18 || second == 19 || second == 51 && third == 100);
            case 203 -> !(second == 0 && third == 113);
            // 224/4 multicast and 240/4 reserved, broadcast included.
            default -> first < 224;
        };
    }

    private static boolean isPublicV6(byte[] b) {
        int first = b[0] & 0xff;
        int second = b[1] & 0xff;
        if ((first & 0xe0) != 0x20) {
            return false;
        }
        int third = b[2] & 0xff;
        int fourth = b[3] & 0xff;
        // 6to4 (2002::/16) carries an IPv4 address inside it.
        if (first == 0x20 && second == 0x02) {
            return false;
        }
        if (first == 0x20 && second == 0x01) {
            // 2001::/23, IETF protocol assignments (Teredo included), and 2001:db8::/32.
            return !(third < 0x02 || third == 0x0d && fourth == 0xb8);
        }
        // 3fff::/20, documentation.
        return !(first == 0x3f && second == 0xff && (third & 0xf0) == 0);
    }
}
