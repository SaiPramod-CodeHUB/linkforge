package dev.linkforge.shortener.link;

public class LinkExpiredException extends RuntimeException {

    public LinkExpiredException() {
        super("this link has expired");
    }
}
