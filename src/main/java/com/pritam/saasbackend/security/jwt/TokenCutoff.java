package com.pritam.saasbackend.security.jwt;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;

/**
 * {@code tokens_valid_after}: access tokens issued before this moment are rejected.
 * <p>
 * {@code iat} has whole-second precision, so "now" is ambiguous: a token issued earlier in the
 * same second would look as new as one issued after the revocation. The cutoff is therefore the
 * <i>next</i> whole second, and a token issued right after a revocation gets the cutoff itself as
 * its {@code iat} (see {@link #issuedAt}). Every older token is strictly before the cutoff and
 * every newer one is not, with no window in between.
 */
public final class TokenCutoff {

    private TokenCutoff() {
    }

    /** @param previous the user's current cutoff, or null; the new one is always later */
    public static OffsetDateTime next(OffsetDateTime previous) {
        OffsetDateTime cutoff = OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS).plusSeconds(1);
        // Two revocations within one second must still invalidate tokens issued between them.
        return previous != null && !cutoff.isAfter(previous) ? previous.plusSeconds(1) : cutoff;
    }

    static Instant issuedAt(OffsetDateTime cutoff) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        return cutoff != null && cutoff.toInstant().isAfter(now) ? cutoff.toInstant() : now;
    }

    public static boolean isRevoked(AccessTokenClaims claims, OffsetDateTime cutoff) {
        return cutoff != null && claims.issuedAt().isBefore(cutoff.toInstant());
    }
}
