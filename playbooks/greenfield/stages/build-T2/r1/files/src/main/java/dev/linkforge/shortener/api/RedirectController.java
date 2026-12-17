package dev.linkforge.shortener.api;

import dev.linkforge.shortener.LinkVisited;
import dev.linkforge.shortener.link.Link;
import dev.linkforge.shortener.link.LinkResolver;
import java.net.URI;
import java.time.Clock;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
class RedirectController {

    private final LinkResolver resolver;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    RedirectController(LinkResolver resolver, ApplicationEventPublisher events, Clock clock) {
        this.resolver = resolver;
        this.events = events;
        this.clock = clock;
    }

    /** 302 with no-store, not 301: a cached permanent redirect would hide later clicks from us. */
    @GetMapping("/{code:[0-9A-Za-z]{6,16}}")
    ResponseEntity<Void> redirect(
            @PathVariable String code,
            @RequestHeader(name = HttpHeaders.REFERER, required = false) String referrer) {
        Link link = resolver.resolve(code);
        events.publishEvent(new LinkVisited(link.code(), clock.instant(), referrer));
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(link.targetUrl()))
                .cacheControl(CacheControl.noStore())
                .build();
    }
}
