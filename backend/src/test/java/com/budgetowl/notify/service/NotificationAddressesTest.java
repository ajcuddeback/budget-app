package com.budgetowl.notify.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class NotificationAddressesTest {

    private static InetAddress at(String literal) throws UnknownHostException {
        return InetAddress.getByName(literal);
    }

    /**
     * Named outright, not left to this machine's routes: on a host whose routing table happens to
     * cover these, the listed-address test would pass without the rule (it did, in 0.7.0's gate).
     */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "169.254.169.254",
                "168.63.129.16",
                "100.100.100.200",
                "fd00:ec2::254",
                "fd20:ce::254"
            })
    void knowsEachCloudMetadataServiceByAddress(String literal) throws Exception {
        assertThat(NotificationAddresses.isMetadata(at(literal))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"fd00:ec2::253", "fd20:ce::253", "fd20:cf::254", "192.168.1.10"})
    void aNeighbourOfAMetadataAddressIsNotOne(String literal) throws Exception {
        assertThat(NotificationAddresses.isMetadata(at(literal))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "127.0.0.1",
                "127.1.2.3",
                "::1",
                "0.0.0.0",
                "169.254.169.254",
                "169.254.1.1",
                "fe80::1",
                "168.63.129.16",
                "100.100.100.200",
                "fd00:ec2::254",
                "fd20:ce::254",
                "224.0.0.1",
                "255.255.255.255",
                "240.0.0.1",
                "192.0.2.10",
                "198.18.0.1",
                "2001:db8::1",
                "2002:7f00:1::",
                "ff02::1",
                "192.0.0.192",
                "172.17.0.1"
            })
    void refusesLoopbackLinkLocalMetadataTheDockerGatewayAndReservedAddressesEvenWhenListed(
            String literal) throws Exception {
        InetAddress address = at(literal);

        assertThat(NotificationAddresses.acceptable(address, true, false)).isFalse();
        assertThat(NotificationAddresses.acceptable(address, true, true)).isFalse();
        assertThat(NotificationAddresses.acceptable(address, false, false)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "10.0.0.5",
                "172.16.0.1",
                "172.31.255.254",
                "192.168.1.10",
                "100.64.0.1",
                "100.127.255.1"
            })
    void refusesPrivateAddressesUnlessTheDestinationIsListed(String literal) throws Exception {
        InetAddress address = at(literal);

        assertThat(NotificationAddresses.acceptable(address, false, false)).isFalse();
        assertThat(NotificationAddresses.acceptable(address, true, false)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"10.0.0.5", "192.168.1.10"})
    void acceptsPlainHttpToAPrivateAddressOnlyForAListedDestination(String literal)
            throws Exception {
        InetAddress address = at(literal);

        assertThat(NotificationAddresses.acceptable(address, true, true)).isTrue();
        assertThat(NotificationAddresses.acceptable(address, false, true)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"93.184.216.34", "2606:4700::1111", "1.1.1.1"})
    void acceptsAPublicAddressOverHttpsAndNeverOverPlainHttp(String literal) throws Exception {
        InetAddress address = at(literal);

        assertThat(NotificationAddresses.acceptable(address, false, false)).isTrue();
        assertThat(NotificationAddresses.acceptable(address, true, true))
                .as("a message or a token never crosses the internet in clear")
                .isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"172.15.0.1", "172.32.0.1", "100.63.0.1", "100.128.0.1"})
    void treatsTheNeighboursOfPrivateRangesAsPublic(String literal) throws Exception {
        InetAddress address = at(literal);

        assertThat(NotificationAddresses.isPrivate(address)).isFalse();
    }

    @Test
    void refusesEveryAddressOfThisServersOwnInterfacesEvenWhenListed() throws Exception {
        List<InetAddress> own = new ArrayList<>();
        for (NetworkInterface face : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            own.addAll(Collections.list(face.getInetAddresses()));
        }

        assertThat(own).isNotEmpty();
        for (InetAddress address : own) {
            assertThat(NotificationAddresses.acceptable(address, true, false))
                    .as(address.getHostAddress())
                    .isFalse();
        }
    }

    @Test
    void aPrivateIpv6AddressIsAllowedWhenListedOnlyIfTheRoutingTableCanBeRead() throws Exception {
        InetAddress address = at("fd12:3456::1");
        boolean readable =
                java.nio.file.Files.isReadable(java.nio.file.Path.of("/proc/net/ipv6_route"));

        assertThat(NotificationAddresses.acceptable(address, true, false))
                .as("fails closed when this server's IPv6 gateways cannot be known")
                .isEqualTo(readable);
        assertThat(NotificationAddresses.acceptable(address, false, false)).isFalse();
    }

    @Test
    void refusesThisServersRealDefaultGatewayEvenWhenListed() throws Exception {
        java.nio.file.Path table = java.nio.file.Path.of("/proc/net/route");
        org.junit.jupiter.api.Assumptions.assumeTrue(java.nio.file.Files.isReadable(table));

        for (InetAddress gateway : HostNetwork.gatewaysV4(java.nio.file.Files.readString(table))) {
            assertThat(NotificationAddresses.acceptable(gateway, true, false))
                    .as(gateway.getHostAddress())
                    .isFalse();
        }
    }
}
