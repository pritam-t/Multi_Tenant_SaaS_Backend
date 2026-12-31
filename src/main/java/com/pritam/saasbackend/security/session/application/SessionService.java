package com.pritam.saasbackend.security.session.application;

import com.pritam.saasbackend.audit.application.AuditService;
import com.pritam.saasbackend.audit.domain.AuditAction;
import com.pritam.saasbackend.common.api.ApiException;
import com.pritam.saasbackend.common.api.ErrorCode;
import com.pritam.saasbackend.platformuser.domain.PlatformUser;
import com.pritam.saasbackend.platformuser.domain.PlatformUserStatus;
import com.pritam.saasbackend.platformuser.persistence.PlatformUserRepository;
import com.pritam.saasbackend.security.Actor;
import com.pritam.saasbackend.security.jwt.JwtProperties;
import com.pritam.saasbackend.security.jwt.JwtService;
import com.pritam.saasbackend.security.jwt.TokenType;
import com.pritam.saasbackend.security.platform.PlatformPrincipal;
import com.pritam.saasbackend.security.session.api.dto.TokenResponse;
import com.pritam.saasbackend.security.session.application.RefreshTokenService.IssuedToken;
import com.pritam.saasbackend.security.session.application.RefreshTokenService.Rotation;
import com.pritam.saasbackend.security.session.persistence.RefreshTokenRepository;
import com.pritam.saasbackend.security.tenant.TenantPrincipal;
import com.pritam.saasbackend.tenant.application.TenantRegistry;
import com.pritam.saasbackend.tenant.context.TenantContext;
import com.pritam.saasbackend.tenant.domain.TenantStatus;
import com.pritam.saasbackend.tenantuser.application.TenantUserAccess;
import com.pritam.saasbackend.tenantuser.domain.TenantUser;
import com.pritam.saasbackend.tenantuser.persistence.TenantUserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * A login from start to end, for both realms: password already checked, then refresh, then logout.
 * <p>
 * Every method first locks the user's row and re-reads the user, so it always decides on the
 * current status and always serializes with other changes to the same user's sessions.
 */
@Service
public class SessionService {

    private final PlatformUserRepository platformUserRepository;
    private final TenantUserRepository tenantUserRepository;
    private final TenantUserAccess tenantUserAccess;
    private final TenantRegistry tenantRegistry;
    private final RefreshTokenService refreshTokenService;
    private final JwtService jwtService;
    private final JwtProperties jwtProperties;
    private final AuditService auditService;
    private final TransactionTemplate transactionTemplate;

    public SessionService(
            PlatformUserRepository platformUserRepository,
            TenantUserRepository tenantUserRepository,
            TenantUserAccess tenantUserAccess,
            TenantRegistry tenantRegistry,
            RefreshTokenService refreshTokenService,
            JwtService jwtService,
            JwtProperties jwtProperties,
            AuditService auditService,
            TransactionTemplate transactionTemplate
    ) {
        this.platformUserRepository = platformUserRepository;
        this.tenantUserRepository = tenantUserRepository;
        this.tenantUserAccess = tenantUserAccess;
        this.tenantRegistry = tenantRegistry;
        this.refreshTokenService = refreshTokenService;
        this.jwtService = jwtService;
        this.jwtProperties = jwtProperties;
        this.auditService = auditService;
        this.transactionTemplate = transactionTemplate;
    }

    // ---- login ----

    /**
     * @param verified the user whose password was just checked, outside any transaction
     * @return empty if the account was disabled or its password changed in the meantime
     */
    public Optional<TokenResponse> startPlatformSession(PlatformUser verified) {
        return transactionTemplate.execute(status -> lockActivePlatformUser(verified.getId())
                .filter(user -> user.getPasswordHash().equals(verified.getPasswordHash()))
                .map(user -> {
                    IssuedToken token = refreshTokenService.startFamily(TokenType.PLATFORM, user.getId(), null);
                    auditService.record(actor(user).event(AuditAction.PLATFORM_LOGIN_SUCCESS, null, null, null, null));
                    return tokens(user, token);
                }));
    }

    /** As above, for a user of the current tenant. */
    public Optional<TokenResponse> startTenantSession(TenantUser verified) {
        UUID tenantId = TenantContext.require().id();
        return transactionTemplate.execute(status -> lockActiveTenantUser(verified.getId())
                .filter(user -> user.getPasswordHash().equals(verified.getPasswordHash()))
                .map(user -> {
                    IssuedToken token = refreshTokenService.startFamily(TokenType.TENANT, user.getId(), tenantId);
                    auditService.record(actor(user, tenantId)
                            .event(AuditAction.TENANT_USER_LOGIN_SUCCESS, tenantId, null, null, null));
                    return tokens(user, tenantId, token);
                }));
    }

    // ---- refresh ----

    public TokenResponse refresh(String rawRefreshToken) {
        RefreshTokenRepository.Owner owner = refreshTokenService.findOwner(rawRefreshToken)
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_REFRESH_TOKEN));

        Optional<TokenResponse> tokens = switch (owner.type()) {
            case PLATFORM -> refreshPlatformSession(rawRefreshToken, owner.subjectId());
            case TENANT -> refreshTenantSession(rawRefreshToken, owner.subjectId(), owner.tenantId());
        };

        // Thrown only here, after the transaction: revoking a stolen login must commit, not roll back.
        return tokens.orElseThrow(() -> new ApiException(ErrorCode.INVALID_REFRESH_TOKEN));
    }

    private Optional<TokenResponse> refreshPlatformSession(String rawToken, UUID userId) {
        return transactionTemplate.execute(status -> lockActivePlatformUser(userId)
                .flatMap(user -> rotate(rawToken, actor(user), null,
                        user::invalidateAccessTokens, token -> tokens(user, token))));
    }

    private Optional<TokenResponse> refreshTenantSession(String rawToken, UUID userId, UUID tenantId) {
        TenantRegistry.Entry tenant = tenantRegistry.findById(tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_REFRESH_TOKEN));
        if (tenant.status() != TenantStatus.ACTIVE) {
            // The login itself stays intact and works again once the tenant does.
            throw new ApiException(tenant.status() == TenantStatus.SUSPENDED
                    ? ErrorCode.TENANT_SUSPENDED : ErrorCode.TENANT_UNAVAILABLE);
        }
        return TenantContext.call(tenant.context(), () -> {
            Optional<TokenResponse> result = transactionTemplate.execute(status -> lockActiveTenantUser(userId)
                    .flatMap(user -> rotate(rawToken, actor(user, tenantId), tenantId,
                            user::invalidateAccessTokens, token -> tokens(user, tenantId, token))));
            if (result.isEmpty()) {
                tenantUserAccess.evict(userId);
            }
            return result;
        });
    }

    private Optional<TokenResponse> rotate(
            String rawToken,
            Actor user,
            UUID tenantId,
            Runnable invalidateAccessTokens,
            Function<IssuedToken, TokenResponse> tokens
    ) {
        return switch (refreshTokenService.rotate(rawToken)) {
            case Rotation.Rotated(IssuedToken next) -> Optional.of(tokens.apply(next));
            case Rotation.Rejected() -> Optional.empty();
            case Rotation.ReuseDetected(UUID familyId) -> {
                // The thief may hold a live access token too, so those stop working as well.
                invalidateAccessTokens.run();
                auditService.record(user.event(AuditAction.TOKEN_REFRESH_REUSE_DETECTED, tenantId,
                        "REFRESH_TOKEN_FAMILY", familyId, null));
                yield Optional.empty();
            }
        };
    }

    // ---- logout ----

    public void logoutPlatformUser(PlatformPrincipal principal, String rawRefreshToken) {
        transactionTemplate.executeWithoutResult(status -> {
            platformUserRepository.findByIdForUpdate(principal.userId());
            if (refreshTokenService.revokeFamilyOf(rawRefreshToken, TokenType.PLATFORM, principal.userId(), null)) {
                auditService.record(Actor.of(principal).event(AuditAction.LOGOUT, null, null, null, null));
            }
        });
    }

    public void logoutTenantUser(TenantPrincipal principal, String rawRefreshToken) {
        transactionTemplate.executeWithoutResult(status -> {
            tenantUserRepository.findByIdForUpdate(principal.userId());
            if (refreshTokenService.revokeFamilyOf(
                    rawRefreshToken, TokenType.TENANT, principal.userId(), principal.tenantId())) {
                auditService.record(Actor.of(principal)
                        .event(AuditAction.LOGOUT, principal.tenantId(), null, null, null));
            }
        });
    }

    // ---- helpers ----

    private Optional<PlatformUser> lockActivePlatformUser(UUID id) {
        return platformUserRepository.findByIdForUpdate(id)
                .filter(user -> user.getStatus() == PlatformUserStatus.ACTIVE);
    }

    private Optional<TenantUser> lockActiveTenantUser(UUID id) {
        return tenantUserRepository.findByIdForUpdate(id).filter(TenantUser::isActive);
    }

    private static Actor actor(PlatformUser user) {
        return Actor.of(new PlatformPrincipal(user.getId(), user.getEmail()));
    }

    private static Actor actor(TenantUser user, UUID tenantId) {
        return Actor.of(new TenantPrincipal(user.getId(), user.getEmail(), tenantId, Set.of()));
    }

    private TokenResponse tokens(PlatformUser user, IssuedToken refreshToken) {
        return response(jwtService.issuePlatformAccessToken(user.getId(), user.getTokensValidAfter()), refreshToken);
    }

    private TokenResponse tokens(TenantUser user, UUID tenantId, IssuedToken refreshToken) {
        return response(jwtService.issueTenantAccessToken(user.getId(), tenantId, user.getTokensValidAfter()),
                refreshToken);
    }

    private TokenResponse response(String accessToken, IssuedToken refreshToken) {
        return new TokenResponse(
                accessToken,
                "Bearer",
                jwtProperties.accessTokenTtl().toSeconds(),
                refreshToken.value(),
                Duration.between(OffsetDateTime.now(), refreshToken.expiresAt()).toSeconds());
    }
}
