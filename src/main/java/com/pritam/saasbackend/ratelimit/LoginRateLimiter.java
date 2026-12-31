package com.pritam.saasbackend.ratelimit;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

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

    private final KeyedBuckets<String> byIp;
    private final KeyedBuckets<String> byAccount;

    public LoginRateLimiter(RateLimitProperties properties) {
        this.byIp = new KeyedBuckets<>(properties.perIp(), properties.window());
        this.byAccount = new KeyedBuckets<>(properties.perAccount(), properties.window());
    }

    /** @param account realm, tenant and email; the same email in two tenants is two accounts */
    public void checkLogin(String ip, String account) {
        checkIp(ip);
        checkAccount(account);
    }

    public void checkIp(String ip) {
        byIp.consume(ip);
    }

    public void checkAccount(String account) {
        byAccount.consume(account);
    }
}
