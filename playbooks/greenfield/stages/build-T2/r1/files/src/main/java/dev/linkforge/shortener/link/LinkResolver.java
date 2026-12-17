package dev.linkforge.shortener.link;

import org.springframework.stereotype.Service;

/** The read path behind every redirect. */
@Service
public class LinkResolver {

    private final LinkRepository links;

    LinkResolver(LinkRepository links) {
        this.links = links;
    }

    public Link resolve(String code) {
        return links.findByCode(code).orElseThrow(LinkNotFoundException::new);
    }
}
