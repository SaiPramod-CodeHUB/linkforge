package dev.linkforge.shortener.link;

import java.time.Instant;

/** @param expiresAt null when the link never expires */
public record Link(String code, String targetUrl, Instant createdAt, Instant expiresAt) {

    public boolean isExpiredAt(Instant now) {
        return expiresAt != null && !now.isBefore(expiresAt);
    }
}
