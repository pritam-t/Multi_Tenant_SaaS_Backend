package com.pritam.saasbackend.ratelimit;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Keeps one busy tenant from slowing down all the others: they share the application and its
 * connection pool, so each tenant gets the same request budget, shared by its users.
 * <p>
 * Call it only with a tenant id from a token that has been fully accepted. Otherwise a stranger
 * could use up a tenant's budget. Same limits as {@link LoginRateLimiter}: this process only.
 */
@Component
@EnableConfigurationProperties(TenantRateLimitProperties.class)
public class TenantRateLimiter {

    private final KeyedBuckets<UUID> buckets;

    public TenantRateLimiter(TenantRateLimitProperties properties) {
        this.buckets = new KeyedBuckets<>(properties.requests(), properties.window());
    }

    public void check(UUID tenantId) {
        buckets.consume(tenantId);
    }
}
