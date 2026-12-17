package dev.linkforge.shortener.analytics;

import static org.assertj.core.api.Assertions.assertThat;

import dev.linkforge.shortener.ServiceTest;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class StatsApiTest extends ServiceTest {

    @Test
    @Tag("GF-5")
    void countsClicksByDayAndByReferrerHost() throws InterruptedException {
        String code = shorten("https://example.com/stats");
        get("/" + code, "Referer", "https://News.example.org/story?user=42");
        get("/" + code, "Referer", "https://news.example.org/other");
        clock.advance(Duration.ofDays(1));
        get("/" + code);

        JsonNode stats = awaitClicks(code, 3);

        assertThat(stats.get("daily")).hasSize(2);
        assertThat(stats.get("daily").get(0).get("day").asString()).isEqualTo("2026-01-16");
        assertThat(stats.get("lastClickAt").asString()).startsWith("2026-01-16T12:00:00");
        assertThat(stats.get("topReferrers").get(0).get("host").asString()).isEqualTo("news.example.org");
        assertThat(stats.get("topReferrers").get(0).get("clicks").asLong()).isEqualTo(2);
        assertThat(stats.toString()).doesNotContain("user=42");
    }

    @Test
    @Tag("GF-5")
    void newLinksHaveEmptyStatsAndUnknownLinksHaveNone() {
        assertThat(read(get("/api/v1/links/" + shorten("https://example.com/new") + "/stats"))
                .get("totalClicks").asLong()).isZero();
        assertThat(get("/api/v1/links/Zz9Zz9Z/stats").statusCode()).isEqualTo(404);
    }

    private JsonNode awaitClicks(String code, long expected) throws InterruptedException {
        Instant deadline = Instant.now().plusSeconds(5);
        JsonNode stats;
        do {
            stats = read(get("/api/v1/links/" + code + "/stats"));
            if (stats.get("totalClicks").asLong() == expected) {
                return stats;
            }
            Thread.sleep(25);
        } while (Instant.now().isBefore(deadline));
        throw new AssertionError("expected " + expected + " clicks, got " + stats);
    }
}
