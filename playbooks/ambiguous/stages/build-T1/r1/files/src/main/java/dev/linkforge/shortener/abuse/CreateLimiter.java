package dev.linkforge.shortener.abuse;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * One token bucket per client. A bucket holds a minute's allowance and refills steadily, so a
 * client cannot double its rate around a window boundary. Clients are tracked in memory only,
 * and their number is bounded so that the limiter cannot itself be used to exhaust memory.
 */
@Component
class CreateLimiter {

    static final int MAX_CLIENTS = 50_000;

    private final double capacity;
    private final double tokensPerNano;
    private final Clock clock;
    private final Map<String, Bucket> buckets = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Bucket> eldest) {
            return size() > MAX_CLIENTS;
        }
    };

    CreateLimiter(AbuseProperties properties, Clock clock) {
        this.capacity = properties.createLimitPerMinute();
        this.tokensPerNano = capacity / Duration.ofMinutes(1).toNanos();
        this.clock = clock;
    }

    /** Takes one token. Returns zero when allowed, otherwise how long to wait for the next one. */
    synchronized Duration tryAcquire(String client) {
        long now = Duration.between(Instant.EPOCH, clock.instant()).toNanos();
        Bucket bucket = buckets.computeIfAbsent(client, unseen -> new Bucket(capacity, now));
        bucket.tokens = Math.min(capacity, bucket.tokens + Math.max(0, now - bucket.refilledAt) * tokensPerNano);
        bucket.refilledAt = now;
        if (bucket.tokens >= 1) {
            bucket.tokens -= 1;
            return Duration.ZERO;
        }
        return Duration.ofNanos((long) Math.ceil((1 - bucket.tokens) / tokensPerNano));
    }

    private static final class Bucket {
        private double tokens;
        private long refilledAt;

        private Bucket(double tokens, long refilledAt) {
            this.tokens = tokens;
            this.refilledAt = refilledAt;
        }
    }
}
