package dev.linkforge.shortener.link;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Bounded in-process cache of links, least recently used out first. Links never change after
 * creation, so entries need no invalidation. They can still expire: callers must check that.
 */
@Component
class LinkCache {

    static final int MAX_ENTRIES = 10_000;

    private final Map<String, Link> entries = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Link> eldest) {
            return size() > MAX_ENTRIES;
        }
    };

    synchronized Optional<Link> get(String code) {
        return Optional.ofNullable(entries.get(code));
    }

    synchronized void put(Link link) {
        entries.put(link.code(), link);
    }

    synchronized void evict(String code) {
        entries.remove(code);
    }

    synchronized int size() {
        return entries.size();
    }
}
