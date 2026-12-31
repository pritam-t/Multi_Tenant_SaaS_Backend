package com.pritam.saasbackend.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** {@code ratelimit.tenant}: requests per window for each tenant; the same for all of them (spec 17, Q5). */
@ConfigurationProperties(prefix = "ratelimit.tenant")
public record TenantRateLimitProperties(int requests, Duration window) {

    public TenantRateLimitProperties {
        if (requests < 1 || window == null || window.isNegative() || window.isZero()) {
            throw new IllegalArgumentException("ratelimit.tenant needs positive requests and window");
        }
    }
}
