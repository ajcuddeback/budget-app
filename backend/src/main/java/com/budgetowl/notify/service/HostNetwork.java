package com.budgetowl.notify.service;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * What this server's own network looks like (ADR-0074 decision 3): its default gateways, read from
 * the kernel's routing tables, and the first host address of each of its interfaces' subnets, where
 * routers and container gateways sit (Compose networks use {@code 172.18-31.x.1}, not only {@code
 * docker0}'s {@code 172.17.0.1}). A notification is never sent to either, even to a listed host.
 *
 * <p><b>Fails closed.</b> A routing table that cannot be read is treated as hiding a gateway at
 * every private address of its family. Nightjar Budget runs in a Linux container, where both files
 * exist whenever the family is enabled.
 */
final class HostNetwork {

    private static final Path ROUTES_V4 = Path.of("/proc/net/route");
    private static final Path ROUTES_V6 = Path.of("/proc/net/ipv6_route");

    /** {@code RTF_GATEWAY}: the route goes through a gateway. */
    private static final int RTF_GATEWAY = 0x2;

    private HostNetwork() {}

    /**
     * A default gateway, or a subnet's first host; or a private address when that is unknowable.
     */
    static boolean isGatewayOrSubnetFirstHost(InetAddress address) {
        Optional<Set<InetAddress>> gateways =
                address instanceof Inet4Address ? read(ROUTES_V4, true) : read(ROUTES_V6, false);
        if (gateways.isEmpty()) {
            return NotificationAddresses.isPrivate(address);
        }
        return gateways.get().contains(address) || subnetFirstHosts().contains(address);
    }

    /** As above, but false when the routing table cannot be read: for checking a typed entry. */
    static boolean isKnownGatewayOrSubnetFirstHost(InetAddress address) {
        Optional<Set<InetAddress>> gateways =
                address instanceof Inet4Address ? read(ROUTES_V4, true) : read(ROUTES_V6, false);
        return gateways.map(known -> known.contains(address)).orElse(false)
                || subnetFirstHosts().contains(address);
    }

    private static Optional<Set<InetAddress>> read(Path table, boolean v4) {
        try {
            String text = Files.readString(table, StandardCharsets.US_ASCII);
            return Optional.of(v4 ? gatewaysV4(text) : gatewaysV6(text));
        } catch (IOException | RuntimeException unreadable) {
            return Optional.empty();
        }
    }

    /**
     * {@code /proc/net/route}: a header, then {@code Iface Destination Gateway Flags ...}, the
     * gateway as eight hex digits in little-endian byte order.
     */
    static Set<InetAddress> gatewaysV4(String table) throws UnknownHostException {
        Set<InetAddress> found = new HashSet<>();
        List<String> lines = table.lines().skip(1).toList();
        for (String line : lines) {
            String[] fields = line.trim().split("\\s+");
            if (fields.length < 4) {
                continue;
            }
            int flags = Integer.parseInt(fields[3], 16);
            if ((flags & RTF_GATEWAY) == 0 || fields[2].length() != 8) {
                continue;
            }
            byte[] little = HexFormat.of().parseHex(fields[2]);
            byte[] address = {little[3], little[2], little[1], little[0]};
            if (!Arrays.equals(address, new byte[4])) {
                found.add(InetAddress.getByAddress(address));
            }
        }
        return Set.copyOf(found);
    }

    /**
     * {@code /proc/net/ipv6_route}: {@code dest plen src plen nexthop metric refcnt use flags
     * iface}, the next hop as 32 hex digits in network order.
     */
    static Set<InetAddress> gatewaysV6(String table) throws UnknownHostException {
        Set<InetAddress> found = new HashSet<>();
        for (String line : table.lines().toList()) {
            String[] fields = line.trim().split("\\s+");
            if (fields.length < 9 || fields[4].length() != 32) {
                continue;
            }
            int flags = Integer.parseUnsignedInt(fields[8], 16);
            byte[] hop = HexFormat.of().parseHex(fields[4]);
            if ((flags & RTF_GATEWAY) != 0 && !Arrays.equals(hop, new byte[16])) {
                found.add(InetAddress.getByAddress(hop));
            }
        }
        return Set.copyOf(found);
    }

    /** The first host of every subnet this server's interfaces are on: {@code 192.168.1.1/24}. */
    static Set<InetAddress> subnetFirstHosts() {
        Set<InetAddress> found = new HashSet<>();
        try {
            for (NetworkInterface face :
                    Collections.list(NetworkInterface.getNetworkInterfaces())) {
                for (InterfaceAddress bound : face.getInterfaceAddresses()) {
                    firstHost(bound.getAddress(), bound.getNetworkPrefixLength())
                            .ifPresent(found::add);
                }
            }
        } catch (SocketException unreadable) {
            // The gateways still stand; the server's own addresses are refused on their own path.
            return Set.copyOf(found);
        }
        return Set.copyOf(found);
    }

    /** The network address plus one, or empty for a prefix that leaves no room for a host. */
    static Optional<InetAddress> firstHost(InetAddress address, int prefix) {
        byte[] bytes = address.getAddress();
        int bits = bytes.length * 8;
        if (prefix < 0 || prefix >= bits - 1) {
            return Optional.empty();
        }
        for (int bit = prefix; bit < bits; bit++) {
            bytes[bit / 8] &= (byte) ~(0x80 >>> (bit % 8));
        }
        bytes[bytes.length - 1] |= 1;
        try {
            return Optional.of(InetAddress.getByAddress(bytes));
        } catch (UnknownHostException impossible) {
            return Optional.empty();
        }
    }
}
