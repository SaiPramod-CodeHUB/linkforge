package dev.linkforge.shortener.analytics;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record LinkStats(
        String code, long totalClicks, Instant lastClickAt, List<Daily> daily, List<Referrer> topReferrers) {

    public record Daily(LocalDate day, long clicks) {
    }

    public record Referrer(String host, long clicks) {
    }
}
