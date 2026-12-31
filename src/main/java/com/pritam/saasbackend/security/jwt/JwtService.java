package com.pritam.saasbackend.security.jwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.UnsupportedJwtException;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Date;
import java.util.Objects;
import java.util.UUID;

/**
 * Issues and verifies access tokens for the two realms (spec 8.2).
 * <p>
 * A token is accepted by a realm only if all three match: the realm's signing key,
 * its audience, and its {@code typ}. Any one of them alone would already stop a tenant
 * token on platform endpoints; together they also survive a leaked or reused key.
 * The algorithm is pinned to HS256, so neither {@code alg=none} nor another HMAC
 * variant is accepted. Permissions are never put in the token.
 */
@Service
public class JwtService {

    public static final String PLATFORM_AUDIENCE = "saas-platform";
    public static final String TENANT_AUDIENCE = "saas-tenant";

    static final String TYPE_CLAIM = "typ";
    static final String TENANT_ID_CLAIM = "tid";

    private final JwtProperties jwtProperties;
    private final SecretKey platformKey;
    private final SecretKey tenantKey;
    private final JwtParser platformParser;
    private final JwtParser tenantParser;

    public JwtService(JwtProperties jwtProperties) {
        this.jwtProperties = jwtProperties;
        this.platformKey = hmacKey(jwtProperties.platformSecret());
        this.tenantKey = hmacKey(jwtProperties.tenantSecret());
        this.platformParser = parser(platformKey, PLATFORM_AUDIENCE, TokenType.PLATFORM);
        this.tenantParser = parser(tenantKey, TENANT_AUDIENCE, TokenType.TENANT);
    }

    public String issuePlatformAccessToken(UUID userId) {
        return issuePlatformAccessToken(userId, null);
    }

    /** @param tokensValidAfter the user's revocation cutoff, or null (see {@link TokenCutoff}) */
    public String issuePlatformAccessToken(UUID userId, OffsetDateTime tokensValidAfter) {
        return issue(userId, TokenType.PLATFORM, null, platformKey, PLATFORM_AUDIENCE, tokensValidAfter);
    }

    public String issueTenantAccessToken(UUID userId, UUID tenantId) {
        return issueTenantAccessToken(userId, tenantId, null);
    }

    /** @param tokensValidAfter the user's revocation cutoff, or null (see {@link TokenCutoff}) */
    public String issueTenantAccessToken(UUID userId, UUID tenantId, OffsetDateTime tokensValidAfter) {
        Objects.requireNonNull(tenantId, "tenantId is required for a tenant token");
        return issue(userId, TokenType.TENANT, tenantId, tenantKey, TENANT_AUDIENCE, tokensValidAfter);
    }

    /** @throws io.jsonwebtoken.JwtException if the token is not a valid platform access token */
    public AccessTokenClaims verifyPlatformAccessToken(String token) {
        Claims claims = parse(platformParser, token);
        if (claims.containsKey(TENANT_ID_CLAIM)) {
            throw new MalformedJwtException("A platform token must not carry a tenant id");
        }
        return toAccessTokenClaims(claims, TokenType.PLATFORM, null);
    }

    /** @throws io.jsonwebtoken.JwtException if the token is not a valid tenant access token */
    public AccessTokenClaims verifyTenantAccessToken(String token) {
        Claims claims = parse(tenantParser, token);
        UUID tenantId = uuid(claims.get(TENANT_ID_CLAIM, String.class), TENANT_ID_CLAIM);
        return toAccessTokenClaims(claims, TokenType.TENANT, tenantId);
    }

    private String issue(
            UUID userId, TokenType type, UUID tenantId, SecretKey key, String audience, OffsetDateTime tokensValidAfter
    ) {
        Objects.requireNonNull(userId, "userId is required");

        // JWT timestamps are whole seconds.
        Instant now = TokenCutoff.issuedAt(tokensValidAfter);
        Instant expiration = now.plus(jwtProperties.accessTokenTtl());

        var builder = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer(jwtProperties.issuer())
                .subject(userId.toString())
                .audience().add(audience).and()
                .claim(TYPE_CLAIM, type.name())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiration));

        if (tenantId != null) {
            builder.claim(TENANT_ID_CLAIM, tenantId.toString());
        }

        return builder.signWith(key, Jwts.SIG.HS256).compact();
    }

    /**
     * The parser verifies the signature (rejecting {@code alg=none}), issuer, audience,
     * {@code typ} and expiry; the header check then pins the algorithm to HS256.
     * (jjwt 0.12.6 refuses {@code sig().clear()}, so the pin is an explicit check.)
     */
    private static Claims parse(JwtParser parser, String token) {
        Jws<Claims> jws = parser.parseSignedClaims(token);
        if (!Jwts.SIG.HS256.getId().equals(jws.getHeader().getAlgorithm())) {
            throw new UnsupportedJwtException("Only HS256 tokens are accepted");
        }
        return jws.getPayload();
    }

    private JwtParser parser(SecretKey key, String audience, TokenType type) {
        return Jwts.parser()
                .verifyWith(key)
                .requireIssuer(jwtProperties.issuer())
                .requireAudience(audience)
                .require(TYPE_CLAIM, type.name())
                .build();
    }

    private static AccessTokenClaims toAccessTokenClaims(Claims claims, TokenType type, UUID tenantId) {
        if (claims.getId() == null || claims.getIssuedAt() == null) {
            throw new MalformedJwtException("Token is missing jti or iat");
        }
        return new AccessTokenClaims(
                uuid(claims.getSubject(), "sub"),
                type,
                tenantId,
                claims.getId(),
                claims.getIssuedAt().toInstant(),
                claims.getExpiration().toInstant()
        );
    }

    private static UUID uuid(String value, String claim) {
        if (value == null) {
            throw new MalformedJwtException("Missing claim " + claim);
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException exception) {
            throw new MalformedJwtException("Claim " + claim + " is not a UUID");
        }
    }

    private static SecretKey hmacKey(String secret) {
        return Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }
}
