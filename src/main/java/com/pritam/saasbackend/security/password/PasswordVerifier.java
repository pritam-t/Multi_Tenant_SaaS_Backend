package com.pritam.saasbackend.security.password;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Password check for both login realms. Every call costs one BCrypt comparison, whether or not
 * the account exists, so response time does not reveal which emails are registered.
 */
@Component
public class PasswordVerifier {

    /** BCrypt only reads the first 72 bytes; longer passwords are never accepted. */
    private static final int MAX_BCRYPT_BYTES = 72;

    private final PasswordEncoder passwordEncoder;

    /** Encoded at startup with the real encoder, so it has the same algorithm and cost. */
    private final String dummyHash;

    public PasswordVerifier(PasswordEncoder passwordEncoder) {
        this.passwordEncoder = passwordEncoder;
        this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    /** @param hash the stored hash, or null when there is no such account */
    public boolean matches(String rawPassword, String hash) {
        if (rawPassword.getBytes(StandardCharsets.UTF_8).length > MAX_BCRYPT_BYTES) {
            // Same cost as a real check, never a match (and no encoder exception).
            passwordEncoder.matches("", dummyHash);
            return false;
        }
        boolean matches = passwordEncoder.matches(rawPassword, hash == null ? dummyHash : hash);
        return hash != null && matches;
    }
}
