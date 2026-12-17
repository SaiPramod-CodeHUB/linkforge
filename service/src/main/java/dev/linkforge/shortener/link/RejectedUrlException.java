package dev.linkforge.shortener.link;

public class RejectedUrlException extends RuntimeException {

    public RejectedUrlException(String reason) {
        super(reason);
    }
}
