package dev.linkforge.shortener.link;

import dev.linkforge.shortener.ShortenerProperties;
import java.security.SecureRandom;
import org.springframework.stereotype.Component;

/** Random base62 codes: not guessable from each other, unlike an encoded sequence number. */
@Component
public class CodeGenerator {

    private static final String ALPHABET =
            "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";

    private final SecureRandom random = new SecureRandom();
    private final int length;

    CodeGenerator(ShortenerProperties properties) {
        this.length = properties.codeLength();
    }

    public String next() {
        StringBuilder code = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }
}
