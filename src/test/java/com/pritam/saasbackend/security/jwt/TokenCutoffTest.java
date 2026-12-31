package com.pritam.saasbackend.security.jwt;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** iat has whole-second precision; revocation must still be exact within one second. */
class TokenCutoffTest {

    private final JwtService jwtService = new JwtService(
            new JwtProperties("saas-backend", Duration.ofMinutes(15), "p".repeat(32), "t".repeat(32)));

    @Test
    void tokenIssuedBeforeTheCutoffInTheSameSecondIsRevoked() {
        AccessTokenClaims before = issue(null);
        assertThat(TokenCutoff.isRevoked(before, TokenCutoff.next(null))).isTrue();
    }

    @Test
    void tokenIssuedRightAfterTheCutoffIsAccepted() {
        OffsetDateTime cutoff = TokenCutoff.next(null);
        assertThat(TokenCutoff.isRevoked(issue(cutoff), cutoff)).isFalse();
    }

    @Test
    void secondRevocationWithinTheSameSecondAlsoRevokesTokensIssuedInBetween() {
        OffsetDateTime first = TokenCutoff.next(null);
        AccessTokenClaims between = issue(first);
        OffsetDateTime second = TokenCutoff.next(first);

        assertThat(second).isAfter(first);
        assertThat(TokenCutoff.isRevoked(between, second)).isTrue();
        assertThat(TokenCutoff.isRevoked(issue(second), second)).isFalse();
    }

    @Test
    void anOldCutoffDoesNotChangeTheIssueTime() {
        assertThat(issue(OffsetDateTime.now().minusDays(1)).issuedAt())
                .isBetween(Instant.now().minusSeconds(5), Instant.now());
    }

    @Test
    void noCutoffMeansNothingIsRevoked() {
        assertThat(TokenCutoff.isRevoked(issue(null), null)).isFalse();
    }

    private AccessTokenClaims issue(OffsetDateTime cutoff) {
        return jwtService.verifyPlatformAccessToken(
                jwtService.issuePlatformAccessToken(UUID.randomUUID(), cutoff));
    }
}
