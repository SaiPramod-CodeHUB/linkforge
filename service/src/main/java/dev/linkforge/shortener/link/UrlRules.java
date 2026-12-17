package dev.linkforge.shortener.link;

import dev.linkforge.shortener.ShortenerProperties;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Decides which destinations may be shortened. Pure: no I/O and no DNS. */
@Component
public class UrlRules {

    static final int MAX_LENGTH = 2048;
    private static final Set<String> SCHEMES = Set.of("http", "https");

    private final String ownAuthority;

    UrlRules(ShortenerProperties properties) {
        this.ownAuthority = URI.create(properties.baseUrl()).getAuthority().toLowerCase(Locale.ROOT);
    }

    /** Returns the accepted URL, or throws with a reason that is safe to show the caller. */
    public String requireAcceptable(String candidate) {
        if (candidate == null || candidate.isBlank()) {
            throw new RejectedUrlException("url is required");
        }
        String url = candidate.strip();
        if (url.length() > MAX_LENGTH) {
            throw new RejectedUrlException("url is longer than " + MAX_LENGTH + " characters");
        }
        URI uri = parse(url);
        if (uri.getScheme() == null || !SCHEMES.contains(uri.getScheme().toLowerCase(Locale.ROOT))) {
            throw new RejectedUrlException("only http and https URLs can be shortened");
        }
        if (uri.getHost() == null) {
            throw new RejectedUrlException("url has no valid host");
        }
        if (uri.getAuthority().toLowerCase(Locale.ROOT).equals(ownAuthority)) {
            throw new RejectedUrlException("links back to this service would loop");
        }
        if (uri.getUserInfo() != null) {
            throw new RejectedUrlException("urls with embedded credentials cannot be shortened");
        }
        if (!PublicHosts.isPublic(uri.getHost())) {
            throw new RejectedUrlException("only public internet hosts can be shortened");
        }
        return uri.toASCIIString();
    }

    private static URI parse(String url) {
        try {
            return new URI(url);
        } catch (URISyntaxException e) {
            throw new RejectedUrlException("url is malformed");
        }
    }
}
