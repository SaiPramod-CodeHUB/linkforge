package dev.linkforge.shortener.analytics;

import java.time.Instant;

record Click(String code, Instant at, String referrerHost) {
}
