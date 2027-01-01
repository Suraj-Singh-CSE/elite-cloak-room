package com.elitecloakroom.api.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

class ClientIpTest {

    @Test
    void usesTheAddressOfTheConnectionAndIgnoresForwardedHeaders() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("203.0.113.7");
        request.addHeader("X-Forwarded-For", "198.51.100.1");
        request.addHeader("X-Real-IP", "198.51.100.2");
        request.addHeader("Forwarded", "for=198.51.100.3");
        request.addHeader("CF-Connecting-IP", "198.51.100.4");

        assertThat(ClientIp.of(request).getHostAddress()).isEqualTo("203.0.113.7");
    }

    @Test
    void ofOrNullGivesNullForAnUnknownAddress() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("2001:db8::1");
        assertThat(ClientIp.ofOrNull(request)).isEqualTo(ClientIp.parse("2001:db8::1"));
        for (String unknown : new String[] {null, "", "unknown", "example.com"}) {
            request.setRemoteAddr(unknown);
            assertThat(ClientIp.ofOrNull(request)).as(String.valueOf(unknown)).isNull();
        }
    }

    @Test
    void anIpv4AddressIsItsOwnSubject() {
        assertThat(ClientIp.rateLimitSubject(ClientIp.parse("203.0.113.7")))
                .isEqualTo("ip4:203.0.113.7");
        assertThat(ClientIp.rateLimitSubject(ClientIp.parse("::ffff:203.0.113.7")))
                .isEqualTo("ip4:203.0.113.7");
    }

    @Test
    void anIpv6AddressCountsByItsSlash64() {
        String first = ClientIp.rateLimitSubject(ClientIp.parse("2001:db8:1:2:aaaa::1"));
        String second = ClientIp.rateLimitSubject(ClientIp.parse("2001:db8:1:2:ffff:1:2:3"));
        String other = ClientIp.rateLimitSubject(ClientIp.parse("2001:db8:1:3::1"));

        assertThat(first).isEqualTo("ip6:20010db800010002/64").isEqualTo(second);
        assertThat(other).isNotEqualTo(first);
        assertThat(ClientIp.rateLimitSubject(ClientIp.parse("::1")))
                .isEqualTo("ip6:0000000000000000/64");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(
            strings = {"", "localhost", "example.com", "unknown", "1.2.3.4, 5.6.7.8", " 1.2.3.4"})
    void refusesAnythingButAnAddress(String address) {
        assertThatIllegalArgumentException().isThrownBy(() -> ClientIp.parse(address));
    }
}
