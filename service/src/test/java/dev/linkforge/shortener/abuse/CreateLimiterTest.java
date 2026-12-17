package dev.linkforge.shortener.abuse;

import static org.assertj.core.api.Assertions.assertThat;

import dev.linkforge.shortener.MutableClock;
import java.time.Duration;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class CreateLimiterTest {

    private final MutableClock clock = new MutableClock();
    private final CreateLimiter limiter = new CreateLimiter(new AbuseProperties(6), clock);

    @Test
    @Tag("AM-2")
    void refillsSteadilyInsteadOfAllAtOnce() {
        drain("a", 6);
        assertThat(limiter.tryAcquire("a")).isEqualTo(Duration.ofSeconds(10));

        clock.advance(Duration.ofSeconds(10));

        assertThat(limiter.tryAcquire("a")).isZero();
        assertThat(limiter.tryAcquire("a")).isPositive();
    }

    @Test
    @Tag("AM-3")
    void clientsDoNotShareAnAllowance() {
        drain("a", 6);

        assertThat(limiter.tryAcquire("a")).isPositive();
        assertThat(limiter.tryAcquire("b")).isZero();
    }

    @Test
    @Tag("AM-3")
    void anIpv6SubscriberCannotRotateAddressesWithinItsNetwork() {
        assertThat(ClientKey.of("2001:db8:1:2::1")).isEqualTo(ClientKey.of("2001:db8:1:2:ffff::9"));
        assertThat(ClientKey.of("2001:db8:1:2::1")).isNotEqualTo(ClientKey.of("2001:db8:1:3::1"));
        assertThat(ClientKey.of("203.0.113.1")).isNotEqualTo(ClientKey.of("203.0.113.2"));
    }

    private void drain(String client, int tokens) {
        for (int i = 0; i < tokens; i++) {
            assertThat(limiter.tryAcquire(client)).isZero();
        }
    }
}
