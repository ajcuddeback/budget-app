package com.budgetowl.notify.service;

import com.budgetowl.bank.service.PublicAddresses;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Arrays;
import java.util.Enumeration;

/**
 * Which addresses a notification may be sent to (docs/features/notifications.md rule 3, ADR-0074).
 *
 * <ul>
 *   <li><b>Never, even for a listed host:</b> loopback, unspecified, link-local (with {@code
 *       169.254.169.254}), multicast, the cloud metadata services that sit inside otherwise
 *       acceptable ranges ({@code 168.63.129.16}, {@code 100.100.100.200}, {@code fd00:ec2::254},
 *       {@code fd20:ce::254}), the Docker bridge gateway {@code 172.17.0.1}, this server's default
 *       gateways and the first host of each of its subnets ({@link HostNetwork}), and every address
 *       of this server's own network interfaces. Anything else {@link PublicAddresses} does not
 *       call public and that is not a private range below is refused too.
 *   <li><b>Only for a destination the administrator listed</b> ({@link LanHosts}): RFC 1918 ({@code
 *       10/8}, {@code 172.16/12}, {@code 192.168/16}), shared address space {@code 100.64/10},
 *       unique local {@code fc00::/7}.
 *   <li><b>Plain {@code http}</b> only to one of those private addresses, so a message or a token
 *       never crosses the internet in clear.
 * </ul>
 */
public final class NotificationAddresses {

    /** Docker's default bridge gateway: the host, as seen from a container. */
    private static final byte[] DOCKER_GATEWAY = {(byte) 172, 17, 0, 1};

    /** {@code fd00:ec2::254}. */
    private static final byte[] AWS_METADATA_V6 = {
        (byte) 0xfd, 0, 0x0e, (byte) 0xc2, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0x02, 0x54
    };

    /** {@code fd20:ce::254}. */
    private static final byte[] GCP_METADATA_V6 = {
        (byte) 0xfd, 0x20, 0, (byte) 0xce, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0x02, 0x54
    };

    private NotificationAddresses() {}

    /**
     * @param listed the destination's host and port are on the administrator's list
     * @param plainHttp whether the request would go without TLS
     */
    public static boolean acceptable(InetAddress address, boolean listed, boolean plainHttp) {
        if (isAlwaysRefused(address)) {
            return false;
        }
        if (isPrivate(address)) {
            return listed;
        }
        return !plainHttp && PublicAddresses.isPublic(address);
    }

    /** Refused whatever the list says. */
    static boolean isAlwaysRefused(InetAddress address) {
        return isFixedRefusal(address)
                || isThisServer(address)
                || HostNetwork.isGatewayOrSubnetFirstHost(address);
    }

    /**
     * Never accepted as a typed list entry: as {@link #isAlwaysRefused}, except that a routing
     * table that cannot be read refuses nothing here. The check at send time still fails closed.
     */
    static boolean isNeverAnEntry(InetAddress address) {
        return isFixedRefusal(address)
                || isThisServer(address)
                || HostNetwork.isKnownGatewayOrSubnetFirstHost(address);
    }

    private static boolean isFixedRefusal(InetAddress address) {
        return isMetadata(address)
                || address.isLoopbackAddress()
                || address.isAnyLocalAddress()
                || address.isLinkLocalAddress()
                || address.isMulticastAddress()
                || Arrays.equals(address.getAddress(), DOCKER_GATEWAY);
    }

    /** One of the addresses this machine's own interfaces hold. */
    static boolean isThisServer(InetAddress address) {
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                Enumeration<InetAddress> own = interfaces.nextElement().getInetAddresses();
                while (own.hasMoreElements()) {
                    if (Arrays.equals(own.nextElement().getAddress(), address.getAddress())) {
                        return true;
                    }
                }
            }
            return false;
        } catch (SocketException unreadable) {
            // Unable to tell: refuse rather than risk calling this server.
            return true;
        }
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
        return Arrays.equals(b, AWS_METADATA_V6) || Arrays.equals(b, GCP_METADATA_V6);
    }
}
