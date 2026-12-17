package dev.linkforge.shortener.link;

import static org.assertj.core.api.Assertions.assertThat;

import dev.linkforge.shortener.ServiceTest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LinkExpiryApiTest extends ServiceTest {

    @Test
    @Tag("BF-1")
    void acceptsAndReturnsAnExpiry() {
        HttpResponse<String> response = shortenUntil("2026-02-01T00:00:00Z");

        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(read(response).get("expiresAt").asString()).isEqualTo("2026-02-01T00:00:00Z");
    }

    @Test
    @Tag("BF-1")
    void clientsThatSendNoExpiryKeepTheOldBehaviour() {
        String code = shorten("https://example.com/forever");
        clock.advance(Duration.ofDays(5000));

        assertThat(get("/" + code).statusCode()).isEqualTo(302);
        assertThat(read(get("/api/v1/links/" + code)).get("expiresAt").isNull()).isTrue();
    }

    @ParameterizedTest
    @Tag("BF-2")
    @ValueSource(strings = {"2026-01-15T12:00:00Z", "2020-01-01T00:00:00Z", "2027-01-15T12:00:01Z"})
    void refusesAnExpiryInThePastOrMoreThanAYearAway(String expiresAt) {
        assertThat(shortenUntil(expiresAt).statusCode()).isEqualTo(422);
    }

    @Test
    @Tag("BF-3")
    void aLinkVisitedJustBeforeItsExpiryIsGoneAfterIt() {
        String code = codeOf(shortenUntil(clock.instant().plusSeconds(60).toString()));
        clock.advance(Duration.ofSeconds(59));
        assertThat(get("/" + code).statusCode()).isEqualTo(302);

        clock.advance(Duration.ofSeconds(1));

        assertThat(get("/" + code).statusCode()).isEqualTo(410);
        assertThat(get("/api/v1/links/" + code).statusCode()).isEqualTo(410);
    }

    @Test
    @Tag("BF-6")
    void statisticsOutliveTheLink() {
        String code = codeOf(shortenUntil(clock.instant().plusSeconds(60).toString()));
        clock.advance(Duration.ofDays(1));

        assertThat(get("/api/v1/links/" + code + "/stats").statusCode()).isEqualTo(200);
    }

    private HttpResponse<String> shortenUntil(String expiresAt) {
        Instant.parse(expiresAt);
        return post("{\"url\":\"https://example.com/sale\",\"expiresAt\":\"" + expiresAt + "\"}");
    }

    private String codeOf(HttpResponse<String> response) {
        return read(response).get("code").asString();
    }
}
