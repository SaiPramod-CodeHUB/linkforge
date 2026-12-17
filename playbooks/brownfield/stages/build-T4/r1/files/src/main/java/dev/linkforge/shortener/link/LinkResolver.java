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

    public Link resolve(String code) {
        return cache.get(code).orElseGet(() -> load(code));
    }

    private Link load(String code) {
        Link link = links.findByCode(code).orElseThrow(LinkNotFoundException::new);
        if (link.isExpiredAt(clock.instant())) {
            throw new LinkExpiredException();
        }
        cache.put(link);
        return link;
    }
}
