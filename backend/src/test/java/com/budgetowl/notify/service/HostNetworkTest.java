package com.budgetowl.notify.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetAddress;
import org.junit.jupiter.api.Test;

/** Reading this server's gateways and subnets (ADR-0074 decision 3). */
class HostNetworkTest {

    @Test
    void readsTheIpv4DefaultGatewayInLittleEndianAndSkipsDirectRoutes() throws Exception {
        String table =
                """
                Iface\tDestination\tGateway \tFlags\tRefCnt\tUse\tMetric\tMask\t\tMTU\tWindow\tIRTT
                eth0\t00000000\t0112A8C0\t0003\t0\t0\t0\t00000000\t0\t0\t0
                eth0\t0012A8C0\t00000000\t0001\t0\t0\t0\t00FFFFFF\t0\t0\t0
                br-1\t000012AC\t00000000\t0001\t0\t0\t0\t0000FFFF\t0\t0\t0
                """;

        assertThat(HostNetwork.gatewaysV4(table))
                .containsExactly(InetAddress.getByName("192.168.18.1"));
    }

    @Test
    void readsAnIpv6NextHop() throws Exception {
        String table =
                "00000000000000000000000000000000 00 00000000000000000000000000000000 00"
                        + " fd000000000000000000000000000001 00000400 00000001 00000000 00000003"
                        + " eth0\n"
                        + "fd000000000000000000000000000000 40 00000000000000000000000000000000 00"
                        + " 00000000000000000000000000000000 00000100 00000001 00000000 00000001"
                        + " eth0\n";

        assertThat(HostNetwork.gatewaysV6(table)).containsExactly(InetAddress.getByName("fd00::1"));
    }

    @Test
    void theFirstHostOfASubnetIsTheNetworkPlusOne() throws Exception {
        assertThat(HostNetwork.firstHost(InetAddress.getByName("172.19.0.7"), 16))
                .contains(InetAddress.getByName("172.19.0.1"));
        assertThat(HostNetwork.firstHost(InetAddress.getByName("192.168.1.77"), 24))
                .contains(InetAddress.getByName("192.168.1.1"));
        assertThat(HostNetwork.firstHost(InetAddress.getByName("fd00::5"), 64))
                .contains(InetAddress.getByName("fd00::1"));
        assertThat(HostNetwork.firstHost(InetAddress.getByName("10.0.0.5"), 32)).isEmpty();
    }

    @Test
    void theFirstHostOfEachOfThisServersSubnetsIsRefusedEvenWhenListed() {
        for (InetAddress first : HostNetwork.subnetFirstHosts()) {
            assertThat(NotificationAddresses.acceptable(first, true, false))
                    .as(first.getHostAddress())
                    .isFalse();
        }
    }
}
