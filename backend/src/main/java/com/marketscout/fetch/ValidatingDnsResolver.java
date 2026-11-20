package com.marketscout.fetch;

import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.SystemDefaultDnsResolver;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.Set;

public class ValidatingDnsResolver implements DnsResolver {

    private final IpBlocklist ipBlocklist;
    private final Set<String> allowedPrivateHosts;
    private final DnsResolver delegate;

    public ValidatingDnsResolver(IpBlocklist ipBlocklist, Set<String> allowedPrivateHosts, DnsResolver delegate) {
        this.ipBlocklist = ipBlocklist != null ? ipBlocklist : new IpBlocklist();
        this.allowedPrivateHosts = allowedPrivateHosts != null ? allowedPrivateHosts : Set.of();
        this.delegate = delegate != null ? delegate : SystemDefaultDnsResolver.INSTANCE;
    }

    @Override
    public InetAddress[] resolve(String host) throws UnknownHostException {
        if (host == null || host.isBlank()) {
            throw new UnknownHostException("Host is blank");
        }

        String hostLower = host.toLowerCase(Locale.ROOT);
        boolean isBypassed = allowedPrivateHosts.contains(hostLower) ||
            allowedPrivateHosts.stream().anyMatch(allowed -> allowed.startsWith(hostLower + ":") || allowed.equalsIgnoreCase(hostLower));

        InetAddress[] addresses = delegate.resolve(host);
        if (addresses == null || addresses.length == 0) {
            throw new UnknownHostException("Unable to resolve host: " + host);
        }

        if (isBypassed) {
            return addresses;
        }

        for (InetAddress address : addresses) {
            if (ipBlocklist.isBlocked(address)) {
                throw new UrlBlockedException("Resolved IP " + address.getHostAddress() + " for host " + host + " is in blocked range");
            }
        }

        return addresses;
    }

    @Override
    public String resolveCanonicalHostname(String host) throws UnknownHostException {
        return delegate.resolveCanonicalHostname(host);
    }
}
