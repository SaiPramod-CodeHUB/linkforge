package dev.linkforge.shortener;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("shortener")
public record ShortenerProperties(String baseUrl, int codeLength, int clickQueueCapacity) {

    public ShortenerProperties {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("shortener.base-url is required");
        }
        if (codeLength < 6 || codeLength > 16) {
            throw new IllegalArgumentException("shortener.code-length must be 6 to 16");
        }
        if (clickQueueCapacity < 1) {
            throw new IllegalArgumentException("shortener.click-queue-capacity must be positive");
        }
        baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }
}
