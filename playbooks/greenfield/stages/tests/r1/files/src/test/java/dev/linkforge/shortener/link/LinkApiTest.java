package dev.linkforge.shortener.link;

import static org.assertj.core.api.Assertions.assertThat;

import dev.linkforge.shortener.ServiceTest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

class LinkApiTest extends ServiceTest {

    @Test
    @Tag("GF-1")
    void createsALinkAndReturnsItsShortUrl() {
        HttpResponse<String> response = post("{\"url\":\"https://example.com/a?b=c\"}");

        assertThat(response.statusCode()).isEqualTo(201);
        JsonNode body = read(response);
        String code = body.get("code").asString();
        assertThat(code).matches("[0-9A-Za-z]{7}");
        assertThat(body.get("shortUrl").asString()).isEqualTo("http://sho.rt/" + code);
        assertThat(response.headers().firstValue("Location")).contains("/api/v1/links/" + code);
        assertThat(read(get("/api/v1/links/" + code)).get("targetUrl").asString())
                .isEqualTo("https://example.com/a?b=c");
    }

    @Test
    @Tag("GF-2")
    void redirectsWithoutLettingBrowsersCacheTheAnswer() {
        String code = shorten("https://example.com/landing");

        HttpResponse<String> response = get("/" + code);

        assertThat(response.statusCode()).isEqualTo(302);
        assertThat(response.headers().firstValue("Location")).contains("https://example.com/landing");
        assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
    }

    @Test
    @Tag("GF-2")
    void unknownCodeIsNotFound() {
        assertThat(get("/Zz9Zz9Z").statusCode()).isEqualTo(404);
        assertThat(get("/api/v1/links/Zz9Zz9Z").statusCode()).isEqualTo(404);
    }

    @ParameterizedTest
    @Tag("GF-3")
    @ValueSource(strings = {
        "", "not a url", "ftp://example.com/x", "javascript:alert(1)", "https://", "http://sho.rt/abc1234"
    })
    void refusesUnsafeOrMalformedUrls(String url) {
        HttpResponse<String> response = post("{\"url\":\"" + url + "\"}");

        assertThat(response.statusCode()).isEqualTo(422);
        assertThat(read(response).get("detail").asString()).isNotBlank();
    }

    @Test
    @Tag("GF-3")
    void refusesOverlongUrlsMissingUrlsAndBrokenJson() {
        assertThat(post("{\"url\":\"https://example.com/" + "a".repeat(2048) + "\"}").statusCode()).isEqualTo(422);
        assertThat(post("{}").statusCode()).isEqualTo(422);
        assertThat(post("{oops").statusCode()).isEqualTo(400);
    }
}
