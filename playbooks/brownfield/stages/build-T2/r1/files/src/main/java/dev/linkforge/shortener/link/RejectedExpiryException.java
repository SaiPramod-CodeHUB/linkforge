package dev.linkforge.shortener.link;

public class RejectedExpiryException extends RuntimeException {

    public RejectedExpiryException(String reason) {
        super(reason);
    }
}
