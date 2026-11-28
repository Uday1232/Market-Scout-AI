package com.marketscout.fetch;

import java.math.BigInteger;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class IpBlocklist {

    private record CidrRange(BigInteger network, BigInteger netmask, int bitLength) {
        boolean matches(BigInteger ip, int ipBitLength) {
            if (this.bitLength != ipBitLength) {
                return false;
            }
            return ip.and(netmask).equals(network);
        }
    }

    private final List<CidrRange> ipv4Ranges = new ArrayList<>();
    private final List<CidrRange> ipv6Ranges = new ArrayList<>();

    public IpBlocklist() {
        // Section 9.1 A3 CIDRs
        // IPv4 ranges:
        addIpv4Cidr("0.0.0.0/8");
        addIpv4Cidr("10.0.0.0/8");
        addIpv4Cidr("100.64.0.0/10");
        addIpv4Cidr("127.0.0.0/8");
        addIpv4Cidr("169.254.0.0/16");
        addIpv4Cidr("172.16.0.0/12");
        addIpv4Cidr("192.0.0.0/24");
        addIpv4Cidr("192.0.2.0/24");
        addIpv4Cidr("192.168.0.0/16");
        addIpv4Cidr("198.18.0.0/15");
        addIpv4Cidr("198.51.100.0/24");
        addIpv4Cidr("203.0.113.0/24");
        addIpv4Cidr("224.0.0.0/4");
        addIpv4Cidr("240.0.0.0/4");

        // IPv6 ranges:
        addIpv6Cidr("::/128");
        addIpv6Cidr("::1/128");
        addIpv6Cidr("fc00::/7");
        addIpv6Cidr("fe80::/10");
        addIpv6Cidr("ff00::/8");
        // Note: 64:ff9b::/96 (NAT64 WKP) is unwrapped and evaluated against IPv4 CIDR ranges below
    }

    private void addIpv4Cidr(String cidr) {
        ipv4Ranges.add(parseCidr(cidr, 32));
    }

    private void addIpv6Cidr(String cidr) {
        ipv6Ranges.add(parseCidr(cidr, 128));
    }

    private CidrRange parseCidr(String cidr, int bitLength) {
        String[] parts = cidr.split("/");
        String ipStr = parts[0];
        int prefix = Integer.parseInt(parts[1]);

        try {
            InetAddress addr = InetAddress.getByName(ipStr);
            BigInteger ipVal = new BigInteger(1, addr.getAddress());
            BigInteger mask = BigInteger.valueOf(2).pow(bitLength).subtract(BigInteger.ONE)
                .shiftLeft(bitLength - prefix)
                .and(BigInteger.valueOf(2).pow(bitLength).subtract(BigInteger.ONE));
            BigInteger network = ipVal.and(mask);
            return new CidrRange(network, mask, bitLength);
        } catch (UnknownHostException e) {
            throw new IllegalArgumentException("Invalid CIDR: " + cidr, e);
        }
    }

    public boolean isBlocked(InetAddress address) {
        if (address == null) {
            return true;
        }

        if (address.isAnyLocalAddress() || address.isLoopbackAddress() ||
            address.isLinkLocalAddress() || address.isSiteLocalAddress() ||
            address.isMulticastAddress()) {
            return true;
        }

        byte[] rawBytes = address.getAddress();

        // IPv4
        if (address instanceof Inet4Address) {
            BigInteger ipVal = new BigInteger(1, rawBytes);
            for (CidrRange range : ipv4Ranges) {
                if (range.matches(ipVal, 32)) {
                    return true;
                }
            }
            return false;
        }

        // IPv6
        if (address instanceof Inet6Address) {
            // Check for IPv4-mapped IPv6 (::ffff:0:0/96 or ::ffff:x.x.x.x)
            if (isIpv4MappedIpv6(rawBytes)) {
                byte[] ipv4Bytes = Arrays.copyOfRange(rawBytes, 12, 16);
                try {
                    InetAddress unwrapped = InetAddress.getByAddress(ipv4Bytes);
                    return isBlocked(unwrapped);
                } catch (UnknownHostException e) {
                    return true;
                }
            }

            // Check for NAT64 Well-Known Prefix (64:ff9b::/96) per RFC 6052
            // Unpack and validate the underlying IPv4 address against IPv4 blocked ranges
            if (isNat64WellKnownPrefix(rawBytes)) {
                byte[] ipv4Bytes = Arrays.copyOfRange(rawBytes, 12, 16);
                try {
                    InetAddress unwrapped = InetAddress.getByAddress(ipv4Bytes);
                    return isBlocked(unwrapped);
                } catch (UnknownHostException e) {
                    return true;
                }
            }

            BigInteger ipVal = new BigInteger(1, rawBytes);
            for (CidrRange range : ipv6Ranges) {
                if (range.matches(ipVal, 128)) {
                    return true;
                }
            }
            return false;
        }

        return true;
    }

    private boolean isIpv4MappedIpv6(byte[] bytes) {
        if (bytes.length != 16) {
            return false;
        }
        for (int i = 0; i < 10; i++) {
            if (bytes[i] != 0) {
                return false;
            }
        }
        return bytes[10] == (byte) 0xff && bytes[11] == (byte) 0xff;
    }

    private boolean isNat64WellKnownPrefix(byte[] bytes) {
        if (bytes.length != 16) {
            return false;
        }
        // 64:ff9b::/96 => bytes 0..11 are: 0x00, 0x64, 0xff, 0x9b, followed by 8 zero bytes
        if (bytes[0] != 0x00 || bytes[1] != 0x64 || bytes[2] != (byte) 0xff || bytes[3] != (byte) 0x9b) {
            return false;
        }
        for (int i = 4; i < 12; i++) {
            if (bytes[i] != 0) {
                return false;
            }
        }
        return true;
    }
}
