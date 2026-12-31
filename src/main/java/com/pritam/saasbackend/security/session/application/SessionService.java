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
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * A login from start to end: password already checked, then refresh, then logout.
 * <p>
 * Every method first locks the user's row and re-reads the user, so it always decides on the
 * current status and always serializes with other changes to the same user's sessions.
 */
@Service
public class SessionService {

    private final PlatformUserRepository platformUserRepository;
    private final RefreshTokenService refreshTokenService;
    private final JwtService jwtService;
    private final JwtProperties jwtProperties;
    private final AuditService auditService;
    private final TransactionTemplate transactionTemplate;

    public SessionService(
            PlatformUserRepository platformUserRepository,
            RefreshTokenService refreshTokenService,
            JwtService jwtService,
            JwtProperties jwtProperties,
            AuditService auditService,
            TransactionTemplate transactionTemplate
    ) {
        this.platformUserRepository = platformUserRepository;
        this.refreshTokenService = refreshTokenService;
        this.jwtService = jwtService;
        this.jwtProperties = jwtProperties;
        this.auditService = auditService;
        this.transactionTemplate = transactionTemplate;
    }

    /**
     * @param verified the user whose password was just checked, outside any transaction
     * @return empty if the account was disabled or its password changed in the meantime
     */
    public Optional<TokenResponse> startPlatformSession(PlatformUser verified) {
        return transactionTemplate.execute(status -> {
            PlatformUser user = lockActivePlatformUser(verified.getId())
                    .filter(current -> current.getPasswordHash().equals(verified.getPasswordHash()))
                    .orElse(null);
            if (user == null) {
                return Optional.empty();
            }
            IssuedToken refreshToken = refreshTokenService.startFamily(TokenType.PLATFORM, user.getId(), null);
            auditService.record(actor(user).event(AuditAction.PLATFORM_LOGIN_SUCCESS, null, null, null, null));
            return Optional.of(platformTokens(user, refreshToken));
        });
    }

    public TokenResponse refresh(String rawRefreshToken) {
        RefreshTokenRepository.Owner owner = refreshTokenService.findOwner(rawRefreshToken)
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_REFRESH_TOKEN));

        Optional<TokenResponse> tokens = switch (owner.type()) {
            case PLATFORM -> refreshPlatformSession(rawRefreshToken, owner);
            case TENANT -> Optional.empty();
        };

        // Thrown only here, after the transaction: revoking a stolen login must commit, not roll back.
        return tokens.orElseThrow(() -> new ApiException(ErrorCode.INVALID_REFRESH_TOKEN));
    }

    public void logoutPlatform(PlatformPrincipal principal, String rawRefreshToken) {
        transactionTemplate.executeWithoutResult(status -> {
            platformUserRepository.findByIdForUpdate(principal.userId());
            if (refreshTokenService.revokeFamilyOf(rawRefreshToken, TokenType.PLATFORM, principal.userId(), null)) {
                auditService.record(Actor.of(principal).event(AuditAction.LOGOUT, null, null, null, null));
            }
        });
    }

    private Optional<TokenResponse> refreshPlatformSession(String rawToken, RefreshTokenRepository.Owner owner) {
        return transactionTemplate.execute(status -> {
            PlatformUser user = lockActivePlatformUser(owner.subjectId()).orElse(null);
            if (user == null) {
                return Optional.empty();
            }
            return switch (refreshTokenService.rotate(rawToken)) {
                case Rotation.Rotated(IssuedToken next) -> Optional.of(platformTokens(user, next));
                case Rotation.Rejected() -> Optional.empty();
                case Rotation.ReuseDetected(var familyId) -> {
                    // The thief may hold a live access token too, so those stop working as well.
                    platformUserRepository.findByIdForUpdate(user.getId())
                            .ifPresent(PlatformUser::invalidateAccessTokens);
                    auditService.record(actor(user).event(AuditAction.TOKEN_REFRESH_REUSE_DETECTED, null,
                            "REFRESH_TOKEN_FAMILY", familyId, Map.of()));
                    yield Optional.empty();
                }
            };
        });
    }

    private Optional<PlatformUser> lockActivePlatformUser(UUID id) {
        return platformUserRepository.findByIdForUpdate(id)
                .filter(user -> user.getStatus() == PlatformUserStatus.ACTIVE);
    }

    private static Actor actor(PlatformUser user) {
        return Actor.of(new PlatformPrincipal(user.getId(), user.getEmail()));
    }

    private TokenResponse platformTokens(PlatformUser user, IssuedToken refreshToken) {
        return response(jwtService.issuePlatformAccessToken(user.getId(), user.getTokensValidAfter()), refreshToken);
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
