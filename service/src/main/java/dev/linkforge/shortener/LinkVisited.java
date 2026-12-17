package dev.linkforge.shortener;

import java.time.Instant;

/**
 * Published after a successful redirect decision. It is the only contract between the link
 * and analytics packages, so neither depends on the other.
 */
public record LinkVisited(String code, Instant at, String referrerHeader) {
}
