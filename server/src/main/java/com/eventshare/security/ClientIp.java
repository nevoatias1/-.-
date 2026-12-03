package com.eventshare.security;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class ClientIp {
    private final List<Cidr> trustedProxies;

    public ClientIp(@Value("${app.trusted-proxy-cidrs}") String configuredCidrs) {
        var cidrs = new ArrayList<Cidr>();
        if (!configuredCidrs.isBlank()) {
            for (String cidr : configuredCidrs.split(",", -1)) {
                cidrs.add(Cidr.parse(cidr.strip()));
            }
        }
        trustedProxies = List.copyOf(cidrs);
    }

    public String resolve(HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();
        InetAddress peer = parseAddress(remoteAddr);
        if (peer == null) return remoteAddr;
        String peerIp = peer.getHostAddress();
        if (!trusted(peer)) return peerIp;

        // The closest proxy appends to XFF. Anything left of the first untrusted hop is untrusted.
        var headers = Collections.list(request.getHeaders("X-Forwarded-For"));
        for (int header = headers.size() - 1; header >= 0; header--) {
            String[] hops = headers.get(header).split(",", -1);
            for (int hop = hops.length - 1; hop >= 0; hop--) {
                InetAddress address = parseAddress(hops[hop].strip());
                if (address == null) return peerIp;
                if (!trusted(address)) return address.getHostAddress();
            }
        }
        return peerIp;
    }

    private boolean trusted(InetAddress address) {
        byte[] bytes = address.getAddress();
        return trustedProxies.stream().anyMatch(cidr -> cidr.contains(bytes));
    }

    private static InetAddress parseAddress(String address) {
        boolean ipv6 = address.indexOf(':') >= 0;
        if (address.length() > 45 || !(ipv6 ? address.matches("[0-9a-fA-F:.]+")
                : address.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))) {
            return null;
        }
        try {
            // Only numeric literals reach this call. Java normalizes IPv4-mapped IPv6 to IPv4.
            return InetAddress.getByName(address);
        } catch (UnknownHostException ex) {
            return null;
        }
    }

    private record Cidr(byte[] network, int prefix) {
        static Cidr parse(String cidr) {
            String[] parts = cidr.split("/", -1);
            if (parts.length != 2 || !parts[1].matches("[0-9]{1,3}")) throw invalidCidr();
            InetAddress address = parseAddress(parts[0]);
            if (address == null) throw invalidCidr();

            int prefix = Integer.parseInt(parts[1]);
            byte[] bytes = address.getAddress();
            if (parts[0].contains(":") && bytes.length == 4) prefix -= 96;
            if (prefix < 1 || prefix > bytes.length * 8) throw invalidCidr();
            return new Cidr(bytes, prefix);
        }

        boolean contains(byte[] address) {
            if (address.length != network.length) return false;
            int fullBytes = prefix / 8;
            if (!Arrays.equals(network, 0, fullBytes, address, 0, fullBytes)) return false;
            int remainingBits = prefix % 8;
            return remainingBits == 0
                    || ((network[fullBytes] ^ address[fullBytes]) & 0xff) >>> (8 - remainingBits) == 0;
        }

        private static IllegalArgumentException invalidCidr() {
            return new IllegalArgumentException("TRUSTED_PROXY_CIDRS must contain comma-separated IP CIDRs with nonzero prefixes");
        }
    }
}
