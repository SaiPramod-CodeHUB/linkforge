package dev.linkforge.shortener.link;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class LinkResolverTest {

    private final LinkRepository links = mock();
    private final LinkCache cache = new LinkCache();
    private final LinkResolver resolver = new LinkResolver(links, cache, Clock.systemUTC());

    @Test
    @Tag("BF-5")
    void repeatedRedirectsReadTheDatabaseOnce() {
        when(links.findByCode("abc1234")).thenReturn(Optional.of(link("abc1234")));

        for (int i = 0; i < 100; i++) {
            resolver.resolve("abc1234");
        }

        verify(links, times(1)).findByCode("abc1234");
    }

    @Test
    @Tag("BF-5")
    void unknownCodesAreNotCachedSoGuessingCannotFillTheCache() {
        when(links.findByCode("nope000")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> resolver.resolve("nope000")).isInstanceOf(LinkNotFoundException.class);
        assertThat(cache.size()).isZero();
    }

    @Test
    @Tag("BF-5")
    void theCacheIsBoundedAndDropsTheLeastRecentlyUsed() {
        for (int i = 0; i <= LinkCache.MAX_ENTRIES; i++) {
            cache.put(link("c" + i));
            cache.get("c0");
        }

        assertThat(cache.size()).isEqualTo(LinkCache.MAX_ENTRIES);
        assertThat(cache.get("c0")).isPresent();
        assertThat(cache.get("c1")).isEmpty();
    }

    private static Link link(String code) {
        return new Link(code, "https://example.com", Instant.EPOCH, null);
    }
}
