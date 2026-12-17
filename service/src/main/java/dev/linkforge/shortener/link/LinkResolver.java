package dev.linkforge.shortener.link;

import java.time.Clock;
import org.springframework.stereotype.Service;

/** The read path behind every redirect: cache first, then the database. */
@Service
public class LinkResolver {

    private final LinkRepository links;
    private final LinkCache cache;
    private final Clock clock;

    LinkResolver(LinkRepository links, LinkCache cache, Clock clock) {
        this.links = links;
        this.cache = cache;
        this.clock = clock;
    }

    /** Expiry is checked on every path, because a link can expire while it sits in the cache. */
    public Link resolve(String code) {
        Link link = cache.get(code).orElseGet(() -> load(code));
        if (link.isExpiredAt(clock.instant())) {
            cache.evict(code);
            throw new LinkExpiredException();
        }
        return link;
    }

    private Link load(String code) {
        Link link = links.findByCode(code).orElseThrow(LinkNotFoundException::new);
        cache.put(link);
        return link;
    }
}
