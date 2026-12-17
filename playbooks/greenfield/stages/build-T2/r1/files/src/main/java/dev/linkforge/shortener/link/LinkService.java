package dev.linkforge.shortener.link;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.stereotype.Service;

@Service
public class LinkService {

    private static final int MAX_CODE_ATTEMPTS = 5;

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

    public Link create(String url) {
        String target = rules.requireAcceptable(url);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        for (int attempt = 1; attempt <= MAX_CODE_ATTEMPTS; attempt++) {
            Link link = new Link(codes.next(), target, now);
            if (links.insertIfCodeIsFree(link)) {
                return link;
            }
        }
        throw new IllegalStateException("no free code after " + MAX_CODE_ATTEMPTS + " attempts");
    }
}
