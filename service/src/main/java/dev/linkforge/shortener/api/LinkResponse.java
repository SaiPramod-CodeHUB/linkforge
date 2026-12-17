package dev.linkforge.shortener.api;

import dev.linkforge.shortener.link.Link;
import java.time.Instant;

/** @param expiresAt null when the link never expires */
public record LinkResponse(
        String code, String shortUrl, String targetUrl, Instant createdAt, Instant expiresAt) {

    static LinkResponse of(Link link, String baseUrl) {
        return new LinkResponse(
                link.code(), baseUrl + "/" + link.code(), link.targetUrl(), link.createdAt(), link.expiresAt());
    }
}
