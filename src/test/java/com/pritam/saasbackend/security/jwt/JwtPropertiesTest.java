package com.pritam.saasbackend.security.jwt;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Startup must fail fast on weak or shared signing keys. */
class JwtPropertiesTest {

    private static final String PLATFORM = "p".repeat(32);
    private static final String TENANT = "t".repeat(32);
    private static final Duration TTL = Duration.ofMinutes(15);

    @Test
    void acceptsTwoDistinctKeysOfAtLeast256Bits() {
        assertThatCode(() -> new JwtProperties("saas-backend", TTL, PLATFORM, TENANT))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsShortPlatformKey() {
        assertThatThrownBy(() -> new JwtProperties("saas-backend", TTL, "p".repeat(31), TENANT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("platform-secret")
                .hasMessageNotContaining("ppp");
    }

    @Test
    void rejectsShortTenantKey() {
        assertThatThrownBy(() -> new JwtProperties("saas-backend", TTL, PLATFORM, "t".repeat(31)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("tenant-secret");
    }

    @Test
    void namesTheEnvironmentVariableWhenTheSecretIsTooShort() {
        assertThatThrownBy(() -> new JwtProperties("saas-backend", TTL, "p".repeat(31), TENANT))
                .hasMessageContaining("JWT_PLATFORM_SECRET");
    }

    @Test
    void reportsUnresolvedPlaceholderAsNotSet() {
        // An unset ${JWT_PLATFORM_SECRET} is bound as the literal placeholder text.
        assertThatThrownBy(() -> new JwtProperties("saas-backend", TTL, "${JWT_PLATFORM_SECRET}", TENANT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("JWT_PLATFORM_SECRET is not set");
        assertThatThrownBy(() -> new JwtProperties("saas-backend", TTL, PLATFORM, "${JWT_TENANT_SECRET}"))
                .hasMessageContaining("JWT_TENANT_SECRET is not set");
    }

    @Test
    void rejectsMissingKey() {
        assertThatThrownBy(() -> new JwtProperties("saas-backend", TTL, null, TENANT))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsTheSameKeyForBothRealms() {
        assertThatThrownBy(() -> new JwtProperties("saas-backend", TTL, PLATFORM, PLATFORM))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must differ");
    }

    @Test
    void rejectsMissingIssuerAndNonPositiveTtl() {
        assertThatThrownBy(() -> new JwtProperties(" ", TTL, PLATFORM, TENANT))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JwtProperties("saas-backend", Duration.ZERO, PLATFORM, TENANT))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
