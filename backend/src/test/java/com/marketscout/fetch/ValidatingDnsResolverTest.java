package com.marketscout.fetch;

import org.apache.hc.client5.http.DnsResolver;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ValidatingDnsResolverTest {

    private final IpBlocklist ipBlocklist = new IpBlocklist();
    private final DnsResolver delegate = mock(DnsResolver.class);

    @Test
    @DisplayName("Should resolve and allow all-public IP addresses")
    void shouldAllowAllPublicAddresses() throws UnknownHostException {
        var resolver = new ValidatingDnsResolver(ipBlocklist, Set.of(), delegate);
        InetAddress[] addresses = new InetAddress[] {
            InetAddress.getByName("93.184.216.34"),
            InetAddress.getByName("2606:4700:4700::1111")
        };
        when(delegate.resolve("example.com")).thenReturn(addresses);

        InetAddress[] resolved = resolver.resolve("example.com");
        assertThat(resolved).containsExactly(addresses);
    }

    @Test
    @DisplayName("Should reject if ANY address in multi-A record is private")
    void shouldRejectIfAnyAddressIsPrivate() throws UnknownHostException {
        var resolver = new ValidatingDnsResolver(ipBlocklist, Set.of(), delegate);
        InetAddress[] addresses = new InetAddress[] {
            InetAddress.getByName("93.184.216.34"),
            InetAddress.getByName("127.0.0.1")
        };
        when(delegate.resolve("split-brain.com")).thenReturn(addresses);

        assertThatThrownBy(() -> resolver.resolve("split-brain.com"))
            .isInstanceOf(UrlBlockedException.class)
            .hasMessageContaining("blocked range");
    }

    @Test
    @DisplayName("Should reject single private IP resolution")
    void shouldRejectSinglePrivateAddress() throws UnknownHostException {
        var resolver = new ValidatingDnsResolver(ipBlocklist, Set.of(), delegate);
        InetAddress[] addresses = new InetAddress[] {
            InetAddress.getByName("169.254.169.254")
        };
        when(delegate.resolve("metadata.google.internal")).thenReturn(addresses);

        assertThatThrownBy(() -> resolver.resolve("metadata.google.internal"))
            .isInstanceOf(UrlBlockedException.class);
    }

    @Test
    @DisplayName("Should allow exact host in SSRF_ALLOWED_PRIVATE_HOSTS bypass")
    void shouldAllowBypassForAllowedHost() throws UnknownHostException {
        var resolver = new ValidatingDnsResolver(ipBlocklist, Set.of("mock-competitor:4000", "localhost"), delegate);
        InetAddress[] addresses = new InetAddress[] {
            InetAddress.getByName("127.0.0.1")
        };
        when(delegate.resolve("localhost")).thenReturn(addresses);

        InetAddress[] resolved = resolver.resolve("localhost");
        assertThat(resolved).containsExactly(addresses);
    }

    @Test
    @DisplayName("Should reject blank host or empty resolution")
    void shouldRejectBlankOrEmpty() throws UnknownHostException {
        var resolver = new ValidatingDnsResolver(ipBlocklist, Set.of(), delegate);
        assertThatThrownBy(() -> resolver.resolve("  "))
            .isInstanceOf(UnknownHostException.class);

        when(delegate.resolve("unresolvable.com")).thenReturn(new InetAddress[0]);
        assertThatThrownBy(() -> resolver.resolve("unresolvable.com"))
            .isInstanceOf(UnknownHostException.class);
    }

    @Test
    @DisplayName("Should resolve canonical hostname via delegate")
    void shouldResolveCanonicalHostname() throws UnknownHostException {
        var resolver = new ValidatingDnsResolver(ipBlocklist, Set.of(), delegate);
        when(delegate.resolveCanonicalHostname("example.com")).thenReturn("canonical.example.com");
        assertThat(resolver.resolveCanonicalHostname("example.com")).isEqualTo("canonical.example.com");
    }
}
