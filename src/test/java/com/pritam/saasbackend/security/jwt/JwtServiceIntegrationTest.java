package com.pritam.saasbackend.security.jwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import com.pritam.saasbackend.support.IntegrationTest;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Spec 8.2: final claims ({@code sub, typ, tid, jti, iss, aud, iat, exp}), HS256 pinned,
 * and two realms (platform, tenant) separated by key, audience and {@code typ}.
 */
@IntegrationTest
class JwtServiceIntegrationTest {

    @Autowired
    private JwtService jwtService;

    @Autowired
    private JwtProperties jwtProperties;

    @Test
    void shouldGenerateAccessToken() {

        UUID userId = UUID.randomUUID();

        String token = jwtService.issuePlatformAccessToken(userId);

        assertThat(token).isNotBlank();
        assertThat(token.split("\\.")).hasSize(3);

        Claims claims = readWithKey(token, platformKey());
        assertThat(claims.getSubject()).isEqualTo(userId.toString());
        assertThat(claims.get("typ", String.class)).isEqualTo("PLATFORM");
        assertThat(claims).doesNotContainKey("tid");
        assertThat(claims.getId()).isNotBlank();
        assertThat(claims.getIssuer()).isEqualTo(jwtProperties.issuer());
        assertThat(claims.getAudience()).containsExactly(JwtService.PLATFORM_AUDIENCE);
        assertThat(Duration.between(claims.getIssuedAt().toInstant(), claims.getExpiration().toInstant()))
                .isEqualTo(Duration.ofMinutes(15));
    }

    @Test
    void shouldGenerateAndReadClaims() {

        UUID userId = UUID.randomUUID();

        String token = jwtService.issuePlatformAccessToken(userId);

        AccessTokenClaims claims = jwtService.verifyPlatformAccessToken(token);

        assertThat(claims.userId()).isEqualTo(userId);
        assertThat(claims.type()).isEqualTo(TokenType.PLATFORM);
        assertThat(claims.tenantId()).isNull();
        assertThat(claims.jti()).isNotBlank();
        assertThat(claims.expiresAt()).isAfter(claims.issuedAt());
    }

    @Test
    void shouldRejectTamperedToken() {

        String token = jwtService.issuePlatformAccessToken(UUID.randomUUID());

        String[] parts = token.split("\\.");

        String tamperedToken =
                parts[0] + "." +
                        parts[1] + "tampered." +
                        parts[2];

        assertThatThrownBy(() -> jwtService.verifyPlatformAccessToken(tamperedToken))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void shouldGiveEachTokenItsOwnJti() {

        UUID userId = UUID.randomUUID();

        assertThat(jwtService.verifyPlatformAccessToken(jwtService.issuePlatformAccessToken(userId)).jti())
                .isNotEqualTo(jwtService.verifyPlatformAccessToken(jwtService.issuePlatformAccessToken(userId)).jti());
    }

    @Test
    void shouldIssueTenantTokenWithTenantIdAndTenantAudience() {

        UUID userId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();

        String token = jwtService.issueTenantAccessToken(userId, tenantId);

        Claims raw = readWithKey(token, tenantKey());
        assertThat(raw.get("typ", String.class)).isEqualTo("TENANT");
        assertThat(raw.get("tid", String.class)).isEqualTo(tenantId.toString());
        assertThat(raw.getAudience()).containsExactly(JwtService.TENANT_AUDIENCE);

        AccessTokenClaims claims = jwtService.verifyTenantAccessToken(token);
        assertThat(claims.userId()).isEqualTo(userId);
        assertThat(claims.tenantId()).isEqualTo(tenantId);
        assertThat(claims.type()).isEqualTo(TokenType.TENANT);
    }

    @Test
    void shouldRejectTenantTokenAsPlatformToken() {

        String tenantToken = jwtService.issueTenantAccessToken(UUID.randomUUID(), UUID.randomUUID());

        assertThatThrownBy(() -> jwtService.verifyPlatformAccessToken(tenantToken))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void shouldRejectPlatformTokenAsTenantToken() {

        String platformToken = jwtService.issuePlatformAccessToken(UUID.randomUUID());

        assertThatThrownBy(() -> jwtService.verifyTenantAccessToken(platformToken))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void shouldRejectPlatformKeyTokenClaimingTenantType() {

        String forged = forgePlatform(builder -> builder.claim("typ", "TENANT"));

        assertThatThrownBy(() -> jwtService.verifyPlatformAccessToken(forged))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void shouldRejectPlatformTokenCarryingTenantId() {

        String forged = forgePlatform(builder -> builder.claim("tid", UUID.randomUUID().toString()));

        assertThatThrownBy(() -> jwtService.verifyPlatformAccessToken(forged))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void shouldRejectWrongAudience() {

        String forged = forgePlatform(builder -> builder.audience().clear().add(JwtService.TENANT_AUDIENCE).and());

        assertThatThrownBy(() -> jwtService.verifyPlatformAccessToken(forged))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void shouldRejectWrongIssuer() {

        String forged = forgePlatform(builder -> builder.issuer("someone-else"));

        assertThatThrownBy(() -> jwtService.verifyPlatformAccessToken(forged))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void shouldRejectExpiredToken() {

        Instant past = Instant.now().minus(Duration.ofHours(1));
        String forged = forgePlatform(builder -> builder
                .issuedAt(Date.from(past))
                .expiration(Date.from(past.plus(Duration.ofMinutes(15)))));

        assertThatThrownBy(() -> jwtService.verifyPlatformAccessToken(forged))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void shouldRejectNonUuidSubject() {

        String forged = forgePlatform(builder -> builder.subject("admin"));

        assertThatThrownBy(() -> jwtService.verifyPlatformAccessToken(forged))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void shouldRejectUnsignedToken() {

        String unsigned = validPlatformClaims(Jwts.builder()).compact();

        assertThat(unsigned).endsWith(".");
        assertThatThrownBy(() -> jwtService.verifyPlatformAccessToken(unsigned))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void shouldRejectOtherHmacAlgorithmEvenWithTheRightKey() {

        String hs512 = validPlatformClaims(Jwts.builder())
                .signWith(platformKey(), Jwts.SIG.HS512)
                .compact();

        assertThatThrownBy(() -> jwtService.verifyPlatformAccessToken(hs512))
                .isInstanceOf(JwtException.class);
    }

    private String forgePlatform(UnaryOperator<JwtBuilder> change) {
        return change.apply(validPlatformClaims(Jwts.builder()))
                .signWith(platformKey(), Jwts.SIG.HS256)
                .compact();
    }

    /** Everything a valid platform token carries, so each test changes exactly one thing. */
    private JwtBuilder validPlatformClaims(JwtBuilder builder) {
        Instant now = Instant.now();
        return builder
                .id(UUID.randomUUID().toString())
                .issuer(jwtProperties.issuer())
                .subject(UUID.randomUUID().toString())
                .audience().add(JwtService.PLATFORM_AUDIENCE).and()
                .claim("typ", "PLATFORM")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(Duration.ofMinutes(15))));
    }

    private Claims readWithKey(String token, SecretKey key) {
        return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
    }

    private SecretKey platformKey() {
        return Keys.hmacShaKeyFor(jwtProperties.platformSecret().getBytes(StandardCharsets.UTF_8));
    }

    private SecretKey tenantKey() {
        return Keys.hmacShaKeyFor(jwtProperties.tenantSecret().getBytes(StandardCharsets.UTF_8));
    }
}
