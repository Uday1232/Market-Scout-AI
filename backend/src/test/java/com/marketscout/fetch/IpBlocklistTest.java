package com.marketscout.fetch;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.InetAddress;
import java.net.UnknownHostException;

import static org.assertj.core.api.Assertions.assertThat;

class IpBlocklistTest {

    private final IpBlocklist blocklist = new IpBlocklist();

    @ParameterizedTest(name = "Blocked IP: {0}")
    @ValueSource(strings = {
        // 0.0.0.0/8
        "0.0.0.0", "0.255.255.255",
        // 10.0.0.0/8
        "10.0.0.1", "10.254.254.254",
        // 100.64.0.0/10 (CGNAT)
        "100.64.0.1", "100.127.255.254",
        // 127.0.0.0/8 (Loopback)
        "127.0.0.1", "127.255.255.255",
        // 169.254.0.0/16 (Link local / AWS metadata)
        "169.254.169.254", "169.254.1.1",
        // 172.16.0.0/12 (Private)
        "172.16.0.1", "172.31.255.254",
        // 192.0.0.0/24 (IETF protocol assignments)
        "192.0.0.1", "192.0.0.254",
        // 192.0.2.0/24 (TEST-NET-1)
        "192.0.2.1", "192.0.2.254",
        // 192.168.0.0/16 (Private)
        "192.168.1.1", "192.168.254.254",
        // 198.18.0.0/15 (Benchmarking)
        "198.18.0.1", "198.19.255.254",
        // 198.51.100.0/24 (TEST-NET-2)
        "198.51.100.1",
        // 203.0.113.0/24 (TEST-NET-3)
        "203.0.113.1",
        // 224.0.0.0/4 (Multicast)
        "224.0.0.1", "239.255.255.255",
        // 240.0.0.0/4 (Reserved)
        "240.0.0.1", "255.255.255.255",
        // IPv6 unspecified & loopback
        "::", "::1",
        // IPv4-mapped IPv6 (should unwrap to private/loopback)
        "::ffff:127.0.0.1",
        "::ffff:169.254.169.254",
        "::ffff:10.0.0.1",
        "::ffff:192.168.1.1",
        // fc00::/7 (IPv6 ULA)
        "fc00::1", "fd00:ec2::254", "fd12:3456:789a:1::1",
        // fe80::/10 (IPv6 link-local)
        "fe80::1", "febf::1",
        // ff00::/8 (IPv6 multicast)
        "ff02::1",
        // 64:ff9b::/96 (NAT64 with private target, e.g. 192.0.2.1, 127.0.0.1, 169.254.169.254)
        "64:ff9b::192.0.2.1",
        "64:ff9b::127.0.0.1",
        "64:ff9b::169.254.169.254"
    })
    @DisplayName("Should detect blocked IPs across all Section 9.1 A3 CIDR ranges")
    void shouldBlockForbiddenAddresses(String ip) throws UnknownHostException {
        InetAddress address = InetAddress.getByName(ip);
        assertThat(blocklist.isBlocked(address))
            .as("IP %s must be blocked", ip)
            .isTrue();
    }

    @ParameterizedTest(name = "Allowed public IP: {0}")
    @ValueSource(strings = {
        "8.8.8.8",
        "1.1.1.1",
        "93.184.216.34",
        "142.250.190.46",
        "2606:4700:4700::1111",
        "2001:4860:4860::8888",
        // NAT64 mapping for public addresses
        "64:ff9b::93.184.216.34",
        "64:ff9b::4c4c:1516"
    })
    @DisplayName("Should allow valid public IPs")
    void shouldAllowPublicAddresses(String ip) throws UnknownHostException {
        InetAddress address = InetAddress.getByName(ip);
        assertThat(blocklist.isBlocked(address))
            .as("Public IP %s must be allowed", ip)
            .isFalse();
    }

    @Test
    @DisplayName("Should block null address")
    void shouldBlockNullAddress() {
        assertThat(blocklist.isBlocked(null)).isTrue();
    }
}
