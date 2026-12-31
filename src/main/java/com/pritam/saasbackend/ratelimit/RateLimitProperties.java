package com.pritam.saasbackend.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** {@code ratelimit.login}: how many attempts are allowed per window, per IP and per account. */
@ConfigurationProperties(prefix = "ratelimit.login")
public record RateLimitProperties(int perIp, int perAccount, Duration window) {

    public RateLimitProperties {
        if (perIp < 1 || perAccount < 1 || window == null || window.isNegative() || window.isZero()) {
            throw new IllegalArgumentException("ratelimit.login needs positive per-ip, per-account and window");
        }
    }
}
