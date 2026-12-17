package dev.linkforge.shortener.abuse;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** @param createLimitPerMinute links one client may create per minute */
@ConfigurationProperties("shortener.abuse")
record AbuseProperties(int createLimitPerMinute) {

    AbuseProperties {
        if (createLimitPerMinute < 1) {
            throw new IllegalArgumentException("shortener.abuse.create-limit-per-minute must be positive");
        }
    }
}
