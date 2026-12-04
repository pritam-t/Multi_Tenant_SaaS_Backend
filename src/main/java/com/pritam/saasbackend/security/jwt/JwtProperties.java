package com.pritam.saasbackend.security.jwt;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * JWT settings. The two HMAC secrets come from environment variables
 * ({@code JWT_PLATFORM_SECRET}, {@code JWT_TENANT_SECRET}); they must differ so a token
 * signed for one realm can never verify in the other. Validated at startup.
 */
@ConfigurationProperties(prefix = "security.jwt")
public record JwtProperties(
        String issuer,
        Duration accessTokenTtl,
        String platformSecret,
        String tenantSecret
) {

    /** HS256 needs a key of at least 256 bits. */
    public static final int MIN_SECRET_BYTES = 32;

    public JwtProperties {
        if (issuer == null || issuer.isBlank()) {
            throw new IllegalArgumentException("security.jwt.issuer is required");
        }
        if (accessTokenTtl == null || accessTokenTtl.isNegative() || accessTokenTtl.isZero()) {
            throw new IllegalArgumentException("security.jwt.access-token-ttl must be positive");
        }
        requireStrong(platformSecret, "security.jwt.platform-secret", "JWT_PLATFORM_SECRET");
        requireStrong(tenantSecret, "security.jwt.tenant-secret", "JWT_TENANT_SECRET");
        if (platformSecret.equals(tenantSecret)) {
            throw new IllegalArgumentException(
                    "security.jwt.platform-secret and security.jwt.tenant-secret must differ");
        }
    }

    // Never put the secret itself in the message: startup errors end up in logs.
    private static void requireStrong(String secret, String property, String environmentVariable) {
        // An unset ${VAR} placeholder reaches us as its literal text, not as null.
        if (secret == null || secret.isBlank() || secret.startsWith("${")) {
            throw new IllegalArgumentException(environmentVariable + " is not set (" + property
                    + "). Generate one with: openssl rand -base64 48");
        }
        if (secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalArgumentException(property + " (" + environmentVariable + ") must be at least "
                    + MIN_SECRET_BYTES + " bytes (256 bits). Generate one with: openssl rand -base64 48");
        }
    }
}
