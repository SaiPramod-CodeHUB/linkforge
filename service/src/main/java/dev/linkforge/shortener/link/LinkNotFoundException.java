package dev.linkforge.shortener.link;

public class LinkNotFoundException extends RuntimeException {

    public LinkNotFoundException() {
        super("no link has this code");
    }
}
