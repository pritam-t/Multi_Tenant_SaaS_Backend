package com.pritam.saasbackend.security.session.persistence;

import com.pritam.saasbackend.security.jwt.TokenType;
import com.pritam.saasbackend.security.session.domain.RefreshToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    /** Who a token belongs to. A projection, so nothing stale is cached before the owner is locked. */
    record Owner(TokenType type, UUID subjectId, UUID tenantId) {
    }

    @Query("""
            select new com.pritam.saasbackend.security.session.persistence.RefreshTokenRepository$Owner(
                t.subjectType, t.subjectId, t.tenantId)
            from RefreshToken t where t.tokenHash = :tokenHash
            """)
    Optional<Owner> findOwner(@Param("tokenHash") String tokenHash);

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update RefreshToken t set t.revokedAt = :now where t.familyId = :familyId and t.revokedAt is null")
    int revokeFamily(@Param("familyId") UUID familyId, @Param("now") OffsetDateTime now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update RefreshToken t set t.revokedAt = :now
            where t.subjectType = com.pritam.saasbackend.security.jwt.TokenType.TENANT
              and t.tenantId = :tenantId and t.subjectId = :userId and t.revokedAt is null
            """)
    int revokeAllOfTenantUser(
            @Param("tenantId") UUID tenantId, @Param("userId") UUID userId, @Param("now") OffsetDateTime now);

    @Modifying
    @Query("delete from RefreshToken t where t.expiresAt < :cutoff")
    int deleteExpiredBefore(@Param("cutoff") OffsetDateTime cutoff);
}
