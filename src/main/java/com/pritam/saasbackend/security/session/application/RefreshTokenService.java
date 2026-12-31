package com.pritam.saasbackend.security.session.application;

import com.pritam.saasbackend.security.jwt.TokenType;
import com.pritam.saasbackend.security.session.domain.RefreshToken;
import com.pritam.saasbackend.security.session.persistence.RefreshTokenRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

/**
 * Refresh-token rotation and reuse detection (spec 8.8).
 * <p>
 * A token is an opaque 256-bit random value, usable once. Using it returns a successor in the
 * same family. If a used token shows up again, two parties hold the same login and we cannot
 * tell which one is the thief, so the whole family is revoked.
 * <p>
 * <b>Locking:</b> callers must hold a lock on the owner's user row for the whole transaction
 * (hence {@code MANDATORY}). That row is the single mutex for everything about a user's
 * sessions, so two parallel refreshes, or a refresh racing a password change, run one after
 * the other and never interleave.
 */
@Service
public class RefreshTokenService {

    private static final int TOKEN_BYTES = 32;

    private final RefreshTokenRepository repository;
    private final RefreshTokenProperties properties;
    private final SecureRandom random = new SecureRandom();

    public RefreshTokenService(RefreshTokenRepository repository, RefreshTokenProperties properties) {
        this.repository = repository;
        this.properties = properties;
    }

    /** The raw token: returned to the client once and never stored. */
    public record IssuedToken(String value, OffsetDateTime expiresAt) {

        @Override
        public String toString() {
            return "IssuedToken[value=***, expiresAt=" + expiresAt + "]";
        }
    }

    public sealed interface Rotation {

        record Rotated(IssuedToken token) implements Rotation {
        }

        /** Unknown, expired, logged out, or from a family that is already dead. */
        record Rejected() implements Rotation {
        }

        /** A used token was presented again while its login was still alive; the login is now revoked. */
        record ReuseDetected(UUID familyId) implements Rotation {
        }
    }

    @Transactional(readOnly = true)
    public Optional<RefreshTokenRepository.Owner> findOwner(String rawToken) {
        return repository.findOwner(hash(rawToken));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public IssuedToken startFamily(TokenType type, UUID subjectId, UUID tenantId) {
        String rawToken = newRawToken();
        OffsetDateTime now = OffsetDateTime.now();
        RefreshToken token = repository.save(RefreshToken.firstOf(
                type, subjectId, tenantId, hash(rawToken), now.plus(properties.ttl()), now));
        return new IssuedToken(rawToken, token.getExpiresAt());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Rotation rotate(String rawToken) {
        OffsetDateTime now = OffsetDateTime.now();
        RefreshToken token = repository.findByTokenHash(hash(rawToken)).orElse(null);

        if (token == null || token.isExpired(now)) {
            return new Rotation.Rejected();
        }
        if (token.wasRotated()) {
            UUID familyId = token.getFamilyId();
            // Nothing left to revoke means this was already handled (or logged out). Without this
            // check, one old stolen token could be replayed to keep kicking the user out.
            return repository.revokeFamily(familyId, now) > 0
                    ? new Rotation.ReuseDetected(familyId)
                    : new Rotation.Rejected();
        }
        if (token.isRevoked()) {
            return new Rotation.Rejected();
        }

        String newRawToken = newRawToken();
        RefreshToken successor = repository.save(token.replaceWith(hash(newRawToken), now));
        return new Rotation.Rotated(new IssuedToken(newRawToken, successor.getExpiresAt()));
    }

    /** Logout. @return false if the token is not a live login of this user */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean revokeFamilyOf(String rawToken, TokenType type, UUID subjectId, UUID tenantId) {
        return repository.findByTokenHash(hash(rawToken))
                .filter(token -> token.belongsTo(type, subjectId, tenantId))
                .map(token -> repository.revokeFamily(token.getFamilyId(), OffsetDateTime.now()) > 0)
                .orElse(false);
    }

    /** Ends every login of a tenant user: password change, disable, delete. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void revokeAllOfTenantUser(UUID tenantId, UUID userId) {
        repository.revokeAllOfTenantUser(tenantId, userId, OffsetDateTime.now());
    }

    /** Expired tokens are useless even for reuse detection: the whole family expires together. */
    @Scheduled(initialDelayString = "PT10M", fixedDelayString = "PT1H")
    @Transactional
    public void deleteExpired() {
        repository.deleteExpiredBefore(OffsetDateTime.now());
    }

    private String newRawToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** Plain SHA-256 is enough here (unlike for passwords): the input already has 256 bits of entropy. */
    static String hash(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", exception);
        }
    }
}
