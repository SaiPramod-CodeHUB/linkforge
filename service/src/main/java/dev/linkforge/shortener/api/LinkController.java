package dev.linkforge.shortener.api;

import dev.linkforge.shortener.ShortenerProperties;
import dev.linkforge.shortener.link.LinkResolver;
import dev.linkforge.shortener.link.LinkService;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/links")
class LinkController {

    private final LinkService service;
    private final LinkResolver resolver;
    private final String baseUrl;

    LinkController(LinkService service, LinkResolver resolver, ShortenerProperties properties) {
        this.service = service;
        this.resolver = resolver;
        this.baseUrl = properties.baseUrl();
    }

    @PostMapping
    ResponseEntity<LinkResponse> create(@RequestBody CreateLinkRequest request) {
        LinkResponse body = LinkResponse.of(service.create(request.url(), request.expiresAt()), baseUrl);
        return ResponseEntity.created(URI.create("/api/v1/links/" + body.code())).body(body);
    }

    @GetMapping("/{code}")
    LinkResponse get(@PathVariable String code) {
        return LinkResponse.of(resolver.resolve(code), baseUrl);
    }
}
