package dev.linkforge.shortener.web;

import static org.assertj.core.api.Assertions.assertThat;

import dev.linkforge.shortener.ServiceTest;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class OperabilityTest extends ServiceTest {

    @Test
    @Tag("GF-7")
    void reportsLivenessAndReadiness() {
        assertThat(get("/actuator/health/liveness").body()).contains("UP");
        assertThat(get("/actuator/health/readiness").body()).contains("UP");
    }

    @Test
    @Tag("GF-7")
    void everyResponseCarriesARequestIdAndOnlySafeOnesAreEchoed() {
        assertThat(get("/Zz9Zz9Z", "X-Request-Id", "trace-1").headers().firstValue("X-Request-Id"))
                .contains("trace-1");
        assertThat(get("/Zz9Zz9Z", "X-Request-Id", "bad id <x>").headers().firstValue("X-Request-Id"))
                .hasValueSatisfying(id -> assertThat(id).matches("[0-9a-f-]{36}"));
    }
}
