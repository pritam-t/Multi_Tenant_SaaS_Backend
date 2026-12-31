package com.pritam.saasbackend.security.session.domain;

import com.pritam.saasbackend.security.jwt.TokenType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;

import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * One refresh token of one login ("family"). Only the SHA-256 hash is stored, so a
 * database leak does not leak usable tokens.
 */
@Entity
@Table(name = "refresh_tokens", schema = "public")
public class RefreshToken implements Persistable<UUID> {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "subject_type", nullable = false, length = 30)
    private TokenType subjectType;

    @Column(name = "subject_id", nullable = false)
    private UUID subjectId;

    @Column(name = "tenant_id")
    private UUID tenantId;

    @Column(name = "token_hash", nullable = false, length = 64)
    private String tokenHash;

    @Column(name = "family_id", nullable = false)
    private UUID familyId;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    @Column(name = "revoked_at")
    private OffsetDateTime revokedAt;

    @Column(name = "replaced_by")
    private UUID replacedBy;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    @Transient
    private boolean isNew = true;

    protected RefreshToken() {
    }

    private RefreshToken(
            UUID id,
            TokenType subjectType,
            UUID subjectId,
            UUID tenantId,
            String tokenHash,
            UUID familyId,
            OffsetDateTime expiresAt,
            OffsetDateTime createdAt
    ) {
        this.id = id;
        this.subjectType = subjectType;
        this.subjectId = subjectId;
        this.tenantId = tenantId;
        this.tokenHash = tokenHash;
        this.familyId = familyId;
        this.expiresAt = expiresAt;
        this.createdAt = createdAt;
    }

    /** First token of a new login. */
    public static RefreshToken firstOf(
            TokenType subjectType,
            UUID subjectId,
            UUID tenantId,
            String tokenHash,
            OffsetDateTime expiresAt,
            OffsetDateTime now
    ) {
        return new RefreshToken(UUID.randomUUID(), subjectType, subjectId, tenantId, tokenHash,
                UUID.randomUUID(), expiresAt, now);
    }

    /** Uses this token up and returns its successor, with the same family and the same expiry. */
    public RefreshToken replaceWith(String newTokenHash, OffsetDateTime now) {
        RefreshToken successor = new RefreshToken(UUID.randomUUID(), subjectType, subjectId, tenantId,
                newTokenHash, familyId, expiresAt, now);
        this.revokedAt = now;
        this.replacedBy = successor.id;
        return successor;
    }

    public boolean isExpired(OffsetDateTime now) {
        return !expiresAt.isAfter(now);
    }

    public boolean isRevoked() {
        return revokedAt != null;
    }

    public boolean wasRotated() {
        return replacedBy != null;
    }

    public boolean belongsTo(TokenType type, UUID subject, UUID tenant) {
        return subjectType == type && subjectId.equals(subject) && Objects.equals(tenantId, tenant);
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    public UUID getFamilyId() {
        return familyId;
    }

    public OffsetDateTime getExpiresAt() {
        return expiresAt;
    }
}
