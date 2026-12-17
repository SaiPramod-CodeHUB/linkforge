package dev.linkforge.shortener.api;

import java.time.Instant;

/** @param expiresAt optional. Leaving it out keeps the original behaviour: the link never expires */
public record CreateLinkRequest(String url, Instant expiresAt) {
}
