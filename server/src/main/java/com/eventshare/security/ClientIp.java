package com.eventshare.security;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Collections;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class ClientIp {
    private final Pattern trustedProxies;

    public ClientIp(@Value("${app.trusted-proxy-regex}") String trustedProxies) {
        this.trustedProxies = Pattern.compile(trustedProxies);
    }

    public String resolve(HttpServletRequest request) {
        String peer = request.getRemoteAddr();
        if (!trustedProxies.matcher(peer).matches()) return peer;

        // The closest proxy appends to XFF. Anything left of the first untrusted hop is untrusted.
        var headers = Collections.list(request.getHeaders("X-Forwarded-For"));
        for (int header = headers.size() - 1; header >= 0; header--) {
            String[] hops = headers.get(header).split(",", -1);
            for (int hop = hops.length - 1; hop >= 0; hop--) {
                String address = hops[hop].strip();
                String canonical = canonicalAddress(address);
                if (canonical == null) return peer;
                if (!trustedProxies.matcher(address).matches() && !trustedProxies.matcher(canonical).matches()) {
                    return canonical;
                }
            }
        }
        return peer;
    }

    private static String canonicalAddress(String address) {
        boolean ipv6 = address.indexOf(':') >= 0;
        if (address.length() > 45 || !(ipv6 ? address.matches("[0-9a-fA-F:.]+")
                : address.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))) {
            return null;
        }
        try {
            return InetAddress.getByName(address).getHostAddress();
        } catch (UnknownHostException ex) {
            return null;
        }
    }
}
