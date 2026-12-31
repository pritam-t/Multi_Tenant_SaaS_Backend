package com.pritam.saasbackend.ratelimit;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.pritam.saasbackend.common.api.ApiException;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Slows down password guessing (spec 11). Two token buckets per attempt: one per client address
 * (one attacker, many accounts) and one per account (many attackers, one account).
 * <p>
 * Runs before BCrypt, so rejected attempts are also cheap. Known limits, on purpose:
 * the buckets live in this process only, so N instances allow N times as much; behind a proxy all
 * clients share one address until forwarded headers are configured; and somebody can keep an
 * account's bucket empty, which delays that user's login but never locks the account.
 */
@Component
@EnableConfigurationProperties(RateLimitProperties.class)
public class LoginRateLimiter {

    /** Bounds the memory an attacker can use by inventing addresses or accounts. */
    private static final int MAX_BUCKETS = 100_000;

    private final RateLimitProperties properties;
    private final Cache<String, Bucket> byIp;
    private final Cache<String, Bucket> byAccount;

    public LoginRateLimiter(RateLimitProperties properties) {
        this.properties = properties;
        this.byIp = newCache(properties.window());
        this.byAccount = newCache(properties.window());
    }

    /** @param account realm, tenant and email; the same email in two tenants is two accounts */
    public void checkLogin(String ip, String account) {
        checkIp(ip);
        checkAccount(account);
    }

    public void checkIp(String ip) {
        consume(byIp, ip, properties.perIp());
    }

    public void checkAccount(String account) {
        consume(byAccount, account, properties.perAccount());
    }

    private void consume(Cache<String, Bucket> buckets, String key, int capacity) {
        ConsumptionProbe probe = buckets.get(key, ignored -> newBucket(capacity)).tryConsumeAndReturnRemaining(1);
        if (!probe.isConsumed()) {
            throw ApiException.rateLimited(Duration.ofNanos(probe.getNanosToWaitForRefill()));
        }
    }

    private Bucket newBucket(int capacity) {
        return Bucket.builder()
                .addLimit(limit -> limit.capacity(capacity).refillGreedy(capacity, properties.window()))
                .build();
    }

    /** A bucket untouched for a whole window is full again, so forgetting it changes nothing. */
    private static Cache<String, Bucket> newCache(Duration window) {
        return Caffeine.newBuilder().expireAfterAccess(window).maximumSize(MAX_BUCKETS).build();
    }
}
