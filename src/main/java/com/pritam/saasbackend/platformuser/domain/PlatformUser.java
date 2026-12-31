package com.pritam.saasbackend.platformuser.domain;

import com.pritam.saasbackend.security.jwt.TokenCutoff;
import jakarta.persistence.*;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "platform_users", schema = "public")
public class PlatformUser {

    @Id
    private UUID id;

    // Unique ignoring case: enforced by the uk_platform_users_email_lower index (V5).
    @Column(nullable = false, length = 255)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private PlatformUserStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "platform_role", nullable = false, length = 30)
    private PlatformRole platformRole;

    // Access tokens issued before this are rejected; null means none were ever revoked.
    @Column(name = "tokens_valid_after")
    private OffsetDateTime tokensValidAfter;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected PlatformUser() {
    }

    public PlatformUser(
            UUID id,
            String email,
            String passwordHash,
            PlatformUserStatus status,
            PlatformRole platformRole,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {
        this.id = id;
        this.email = email;
        this.passwordHash = passwordHash;
        this.status = status;
        this.platformRole = platformRole;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    /** Rejects every access token issued so far. Refresh tokens are handled separately. */
    public void invalidateAccessTokens() {
        this.tokensValidAfter = TokenCutoff.next(tokensValidAfter);
        this.updatedAt = OffsetDateTime.now();
    }

    public UUID getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public PlatformUserStatus getStatus() {
        return status;
    }

    public PlatformRole getPlatformRole() {
        return platformRole;
    }

    public OffsetDateTime getTokensValidAfter() {
        return tokensValidAfter;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }
}