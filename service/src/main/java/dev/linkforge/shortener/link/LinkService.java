package dev.linkforge.shortener.link;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.stereotype.Service;

@Service
public class LinkService {

    private static final int MAX_CODE_ATTEMPTS = 5;
    private static final Duration MAX_LIFETIME = Duration.ofDays(365);

    private final LinkRepository links;
    private final CodeGenerator codes;
    private final UrlRules rules;
    private final Clock clock;

    LinkService(LinkRepository links, CodeGenerator codes, UrlRules rules, Clock clock) {
        this.links = links;
        this.codes = codes;
        this.rules = rules;
        this.clock = clock;
    }

    /** @param expiresAt when the link stops working, or null for never */
    public Link create(String url, Instant expiresAt) {
        String target = rules.requireAcceptable(url);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        Instant expiry = requireAcceptableExpiry(expiresAt, now);
        for (int attempt = 1; attempt <= MAX_CODE_ATTEMPTS; attempt++) {
            Link link = new Link(codes.next(), target, now, expiry);
            if (links.insertIfCodeIsFree(link)) {
                return link;
            }
        }
        throw new IllegalStateException("no free code after " + MAX_CODE_ATTEMPTS + " attempts");
    }

    private static Instant requireAcceptableExpiry(Instant expiresAt, Instant now) {
        if (expiresAt == null) {
            return null;
        }
        Instant expiry = expiresAt.truncatedTo(ChronoUnit.MILLIS);
        if (!expiry.isAfter(now)) {
            throw new RejectedExpiryException("expiresAt must be in the future");
        }
        if (expiry.isAfter(now.plus(MAX_LIFETIME))) {
            throw new RejectedExpiryException("expiresAt can be at most 365 days away");
        }
        return expiry;
    }
}
