package com.pritam.saasbackend.security.password;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pure logic: every login attempt pays for exactly one BCrypt comparison, so response time
 * does not reveal whether the account exists.
 */
class PasswordVerifierTest {

    private static final String DUMMY_HASH = "dummy-hash";

    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private PasswordVerifier verifier;

    @BeforeEach
    void setUp() {
        when(encoder.encode(anyString())).thenReturn(DUMMY_HASH);
        verifier = new PasswordVerifier(encoder);
    }

    @Test
    void unknownAccountStillComparesAgainstTheDummyHash() {
        assertThat(verifier.matches("some-password", null)).isFalse();
        verify(encoder).matches("some-password", DUMMY_HASH);
    }

    @Test
    void unknownAccountNeverMatchesEvenIfTheDummyHashDoes() {
        when(encoder.matches("lucky-guess", DUMMY_HASH)).thenReturn(true);
        assertThat(verifier.matches("lucky-guess", null)).isFalse();
    }

    @Test
    void passwordOver72BytesNeverMatchesButCostsTheSame() {
        when(encoder.matches(anyString(), anyString())).thenReturn(true);
        assertThat(verifier.matches("x".repeat(73), "real-hash")).isFalse();
        verify(encoder).matches("", DUMMY_HASH);
    }

    @Test
    void realAccountUsesItsOwnHash() {
        when(encoder.matches("right", "real-hash")).thenReturn(true);
        assertThat(verifier.matches("right", "real-hash")).isTrue();
        assertThat(verifier.matches("wrong", "real-hash")).isFalse();
    }
}
