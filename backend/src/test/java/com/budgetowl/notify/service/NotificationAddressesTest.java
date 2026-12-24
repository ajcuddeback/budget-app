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
                "224.0.0.1",
                "255.255.255.255",
                "240.0.0.1",
                "192.0.2.10",
                "198.18.0.1",
                "2001:db8::1",
                "2002:7f00:1::",
                "ff02::1",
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
                "100.127.255.1",
                "fd12:3456::1"
            })
    void refusesPrivateAddressesUnlessTheDestinationIsListed(String literal) throws Exception {
        InetAddress address = at(literal);

        assertThat(NotificationAddresses.acceptable(address, false, false)).isFalse();
        assertThat(NotificationAddresses.acceptable(address, true, false)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"10.0.0.5", "192.168.1.10", "fd12:3456::1"})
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
}
