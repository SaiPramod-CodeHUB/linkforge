package dev.linkforge.shortener.link;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PublicHostsTest {

    @ParameterizedTest
    @Tag("AM-4")
    @ValueSource(strings = {
        "localhost", "app.localhost", "printer.local", "vault.internal", "intranet",
        "127.0.0.1", "10.1.2.3", "172.16.0.1", "192.168.1.1", "169.254.169.254", "100.64.0.1", "0.0.0.0",
        "255.255.255.255", "224.0.0.1", "localhost.", "127.0.0.1.",
        "2130706433", "0x7f.1", "0x7f000001", "0177.0.0.1", "127.1",
        "[::1]", "[::]", "[fe80::1]", "[fd00::1]", "[::ffff:127.0.0.1]", "[::ffff:10.0.0.1]"
    })
    void refusesInternalHostsHoweverTheyAreWritten(String host) {
        assertThat(PublicHosts.isPublic(host)).isFalse();
    }

    @ParameterizedTest
    @Tag("AM-5")
    @ValueSource(strings = {
        "example.com", "EXAMPLE.COM", "example.com.", "xn--bcher-kva.example", "8.8.8.8", "100.128.0.1",
        "172.32.0.1", "[2606:4700::1111]", "mylocal.com", "10.example.org"
    })
    void acceptsPublicHosts(String host) {
        assertThat(PublicHosts.isPublic(host)).isTrue();
    }
}
