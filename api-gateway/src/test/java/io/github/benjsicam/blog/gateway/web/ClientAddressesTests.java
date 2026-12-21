package io.github.benjsicam.blog.gateway.web;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ClientAddressesTests {

    @Test
    void withoutTrustedProxiesTheClientIsThePeer() {
        ClientAddresses addresses = new ClientAddresses("");

        assertThat(addresses.clientAddress("10.0.0.5", "203.0.113.7")).isEqualTo("10.0.0.5");
        assertThat(new ClientAddresses("false").clientAddress("10.0.0.5", "203.0.113.7")).isEqualTo("10.0.0.5");
        assertThat(new ClientAddresses(null).clientAddress("10.0.0.5", null)).isEqualTo("10.0.0.5");
    }

    @Test
    void trustingEveryProxyTakesTheFirstForwardedAddress() {
        ClientAddresses addresses = new ClientAddresses("true");

        assertThat(addresses.clientAddress("10.0.0.5", "203.0.113.7, 10.0.0.9")).isEqualTo("203.0.113.7");
    }

    @Test
    void aHopCountTrustsThatManyProxies() {
        ClientAddresses addresses = new ClientAddresses("1");

        // The nearest proxy (the peer) is trusted: the address it appended is the client's, whatever came before it
        assertThat(addresses.clientAddress("10.0.0.5", "198.51.100.1, 203.0.113.7")).isEqualTo("203.0.113.7");
        assertThat(addresses.clientAddress("10.0.0.5", null)).isEqualTo("10.0.0.5");
    }

    @Test
    void trustedRangesAreSkippedFromThePeerBack() {
        ClientAddresses addresses = new ClientAddresses("loopback, 10.0.0.0/8");

        assertThat(addresses.clientAddress("127.0.0.1", "198.51.100.1, 203.0.113.7, 10.1.2.3"))
                .isEqualTo("203.0.113.7");
        // An untrusted peer's forwarded addresses are not believed
        assertThat(addresses.clientAddress("192.0.2.10", "203.0.113.7")).isEqualTo("192.0.2.10");
        // Something other than an IP address is never a trusted proxy
        assertThat(addresses.clientAddress("127.0.0.1", "203.0.113.7, unknown")).isEqualTo("unknown");
    }

    @Test
    void namedRangesCoverPrivateNetworks() {
        ClientAddresses addresses = new ClientAddresses("uniquelocal");

        assertThat(addresses.clientAddress("172.20.0.4", "203.0.113.7")).isEqualTo("203.0.113.7");
        assertThat(addresses.clientAddress("fd00::4", "203.0.113.7")).isEqualTo("203.0.113.7");
    }
}
