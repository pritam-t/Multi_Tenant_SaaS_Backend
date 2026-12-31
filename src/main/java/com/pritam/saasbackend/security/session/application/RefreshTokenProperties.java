package com.pritam.saasbackend.security.session.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** {@code security.refresh-token.ttl}: how long one login lasts, however often it is refreshed. */
@ConfigurationProperties(prefix = "security.refresh-token")
public record RefreshTokenProperties(Duration ttl) {

    public RefreshTokenProperties {
        if (ttl == null || ttl.isNegative() || ttl.isZero()) {
            throw new IllegalArgumentException("security.refresh-token.ttl must be positive");
        }
    }
}
