package com.budgetowl.bank.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Address literals only, so nothing is looked up. */
class PublicAddressesTest {

    @ParameterizedTest
    @ValueSource(
            strings = {
                "0.0.0.0",
                "0.1.2.3",
                "10.1.2.3",
                "100.64.0.1",
                "100.127.255.255",
                "127.0.0.1",
                "127.9.9.9",
                "169.254.169.254",
                "172.16.0.1",
                "172.31.255.255",
                "192.0.0.1",
                "192.0.2.1",
                "192.88.99.1",
                "192.168.0.1",
                "198.18.0.1",
                "198.19.255.255",
                "198.51.100.1",
                "203.0.113.1",
                "224.0.0.1",
                "239.255.255.255",
                "240.0.0.1",
                "255.255.255.255",
                "::",
                "::1",
                "::10.0.0.1",
                "fc00::1",
                "fd12:3456::1",
                "fe80::1",
                "fec0::1",
                "ff02::1",
                "64:ff9b::a00:1",
                "64:ff9b:1::1",
                "100::1",
                "2001::1",
                "2001:2::1",
                "2001:db8::1",
                "2002:a00:1::1",
                "168.63.129.16",
                "3fff::1",
                "5f00::1",
                "::ffff:127.0.0.1"
            })
    void refuses(String address) throws UnknownHostException {
        assertThat(PublicAddresses.isPublic(InetAddress.getByName(address))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "8.8.8.8",
                "93.184.215.14",
                "100.63.255.255",
                "100.128.0.1",
                "169.253.1.1",
                "172.15.0.1",
                "172.32.0.1",
                "192.0.1.1",
                "192.169.0.1",
                "198.17.0.1",
                "198.20.0.1",
                "203.0.114.1",
                "168.63.129.15",
                "223.255.255.255",
                "2606:4700:4700::1111",
                "2a00:1450:4001::200e",
                "2001:4860:4860::8888",
                "3ffe::1"
            })
    void allows(String address) throws UnknownHostException {
        assertThat(PublicAddresses.isPublic(InetAddress.getByName(address))).isTrue();
    }

    /** Java hands a resolver's mapped answer over as IPv4; a raw one is refused as IPv6. */
    @Test
    void refusesAMappedAddressKeptAsIpv6() throws UnknownHostException {
        byte[] mapped = new byte[16];
        mapped[10] = (byte) 0xff;
        mapped[11] = (byte) 0xff;
        mapped[12] = 8;
        mapped[15] = 8;

        assertThat(PublicAddresses.isPublic(Inet6Address.getByAddress(null, mapped, -1))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"10.0.0.5", "127.0.0.1", "fd00::1", "168.63.129.16"})
    void refusesTheWholeAnswerWhenAnyAddressIsNotPublic(String other) throws UnknownHostException {
        InetAddress open = InetAddress.getByName("93.184.215.14");
        InetAddress closed = InetAddress.getByName(other);

        for (InetAddress[] answer : new InetAddress[][] {{open, closed}, {closed, open}}) {
            ProviderDnsResolver resolver =
                    new ProviderDnsResolver(host -> answer, PublicAddresses::isPublic);

            assertThatThrownBy(() -> resolver.resolve("bridge.test"))
                    .isInstanceOf(UnknownHostException.class);
        }
    }

    @Test
    void returnsAPublicAnswerAsItIs() throws UnknownHostException {
        InetAddress[] answer = {InetAddress.getByName("93.184.215.14")};

        assertThat(
                        new ProviderDnsResolver(host -> answer, PublicAddresses::isPublic)
                                .resolve("bridge.test"))
                .containsExactly(answer);
    }

    @Test
    void refusesAnEmptyAnswerAndNeverRenamesAHost() {
        ProviderDnsResolver resolver =
                new ProviderDnsResolver(host -> new InetAddress[0], PublicAddresses::isPublic);

        assertThatThrownBy(() -> resolver.resolve("bridge.test"))
                .isInstanceOf(UnknownHostException.class);
        assertThat(resolver.resolveCanonicalHostname("bridge.test")).isEqualTo("bridge.test");
    }
}
