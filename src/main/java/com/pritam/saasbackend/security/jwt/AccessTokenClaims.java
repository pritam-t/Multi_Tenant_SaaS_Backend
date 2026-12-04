package com.pritam.saasbackend.security.jwt;

import java.time.Instant;
import java.util.UUID;

/**
 * The verified contents of an access token. {@code tenantId} is set only for
 * {@link TokenType#TENANT} tokens; it is the tenant UUID, never a schema name.
 */
public record AccessTokenClaims(
        UUID userId,
        TokenType type,
        UUID tenantId,
        String jti,
        Instant issuedAt,
        Instant expiresAt
) {
}
