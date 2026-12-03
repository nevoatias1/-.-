package com.eventshare;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.eventshare.security.ClientIp;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;

class ClientIpTest {
    private final ClientIp resolver = new ClientIp("127.0.0.1/32, ::1/128, 10.0.0.0/8, 172.64.0.0/13, 2a06:98c0::/29");

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
        0:0:0:0:0:0:0:1 | 212.29.210.228, 172.68.192.235, 10.31.51.227 | 212.29.210.228
        0:0:0:0:0:0:0:1 | 212.29.210.228, 172.70.242.3, 10.31.51.227 | 212.29.210.228
        ::1 | 1.2.3.4, 212.29.210.228, 172.70.242.3, 10.31.51.227 | 212.29.210.228
        192.0.2.1 | 212.29.210.228, 172.70.242.3, 10.31.51.227 | 192.0.2.1
        ::1 | 192.0.2.2, 172.70.242.3, 10.31.51.227 | 192.0.2.2
        ::1 | 2001:db8::2, 2a06:98c7::1, 10.31.51.227 | 2001:db8:0:0:0:0:0:2
        ::1 | 192.0.2.2, 2a06:98c8::1, 10.31.51.227 | 2a06:98c8:0:0:0:0:0:1
        ::ffff:127.0.0.1 | ::ffff:212.29.210.228, ::ffff:172.70.242.3, ::ffff:10.31.51.227 | 212.29.210.228
        ::ffff:192.0.2.1 | 212.29.210.228, 172.70.242.3, 10.31.51.227 | 192.0.2.1
        ::1 | 212.29.210.228, invalid, 10.31.51.227 | 0:0:0:0:0:0:0:1
        """)
    void resolvesTrustedChainsAndIgnoresUntrustedPeers(String peer, String forwarded, String expected) {
        assertThat(resolver.resolve(request(peer, forwarded))).isEqualTo(expected);
    }

    @Test
    void mappedCidrMatchesNativeIpv4() {
        var mappedResolver = new ClientIp("::ffff:127.0.0.1/128, ::ffff:10.0.0.0/104");
        assertThat(mappedResolver.resolve(request("127.0.0.1", "192.0.2.2, 10.31.51.227"))).isEqualTo("192.0.2.2");
    }

    @Test
    void rejectsInvalidTrustSettings() {
        for (String value : new String[] {"localhost/32", "1.2.3.4/33", "::1/129", "::/0", "127.0.0.1/32,"}) {
            assertThatIllegalArgumentException().isThrownBy(() -> new ClientIp(value))
                    .withMessageContaining("TRUSTED_PROXY_CIDRS");
        }
    }

    private static MockHttpServletRequest request(String peer, String forwarded) {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr(peer);
        request.addHeader("X-Forwarded-For", forwarded);
        return request;
    }
}
