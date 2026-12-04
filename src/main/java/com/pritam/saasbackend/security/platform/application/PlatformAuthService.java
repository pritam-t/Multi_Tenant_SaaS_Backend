package com.pritam.saasbackend.security.platform.application;

import com.pritam.saasbackend.audit.application.AuditEvent;
import com.pritam.saasbackend.audit.application.AuditService;
import com.pritam.saasbackend.audit.domain.ActorType;
import com.pritam.saasbackend.audit.domain.AuditAction;
import com.pritam.saasbackend.common.api.ApiException;
import com.pritam.saasbackend.common.api.ErrorCode;
import com.pritam.saasbackend.platformuser.application.PlatformUserService;
import com.pritam.saasbackend.platformuser.domain.PlatformUser;
import com.pritam.saasbackend.platformuser.domain.PlatformUserStatus;
import com.pritam.saasbackend.platformuser.persistence.PlatformUserRepository;
import com.pritam.saasbackend.security.jwt.JwtProperties;
import com.pritam.saasbackend.security.jwt.JwtService;
import com.pritam.saasbackend.security.platform.api.dto.PlatformLoginRequest;
import com.pritam.saasbackend.security.platform.api.dto.PlatformLoginResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Platform login (spec 11): one generic error for every failure, the same BCrypt cost
 * whether or not the account exists, and an audit entry for every attempt.
 */
@Service
public class PlatformAuthService {

    /** BCrypt only reads the first 72 bytes; longer passwords are never accepted. */
    private static final int MAX_BCRYPT_BYTES = 72;

    private final PlatformUserRepository platformUserRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final JwtProperties jwtProperties;
    private final AuditService auditService;

    /**
     * Compared against when the email is unknown, so that path costs one BCrypt check
     * like the others. Encoded at startup with the real encoder: same algorithm and cost.
     */
    private final String dummyHash;

    public PlatformAuthService(
            PlatformUserRepository platformUserRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            JwtProperties jwtProperties,
            AuditService auditService
    ) {
        this.platformUserRepository = platformUserRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.jwtProperties = jwtProperties;
        this.auditService = auditService;
        this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    @Transactional
    public PlatformLoginResponse login(PlatformLoginRequest request) {
        String email = PlatformUserService.normalizeEmail(request.email());
        Optional<PlatformUser> found = platformUserRepository.findByEmailIgnoringCase(email);

        if (found.isEmpty()) {
            passwordMatches(request.password(), dummyHash);
            throw failure(null, email, FailureReason.UNKNOWN_EMAIL);
        }

        PlatformUser user = found.get();

        // Status is checked only after the hash comparison: a disabled account costs the
        // same and gets the same answer as a wrong password.
        if (!passwordMatches(request.password(), user.getPasswordHash())) {
            throw failure(user.getId(), email, FailureReason.BAD_PASSWORD);
        }
        if (user.getStatus() != PlatformUserStatus.ACTIVE) {
            throw failure(user.getId(), email, FailureReason.DISABLED);
        }

        String accessToken = jwtService.issuePlatformAccessToken(user.getId());

        auditService.record(new AuditEvent(
                ActorType.PLATFORM_USER, user.getId(), user.getEmail(), null,
                AuditAction.PLATFORM_LOGIN_SUCCESS, null, null, null, null));

        return PlatformLoginResponse.bearer(accessToken, jwtProperties.accessTokenTtl().toSeconds());
    }

    private boolean passwordMatches(String rawPassword, String hash) {
        if (rawPassword.getBytes(StandardCharsets.UTF_8).length > MAX_BCRYPT_BYTES) {
            // Same cost as a real check, never a match (and no encoder exception).
            passwordEncoder.matches("", dummyHash);
            return false;
        }
        return passwordEncoder.matches(rawPassword, hash);
    }

    /**
     * The reason goes to the audit log only; the client always sees INVALID_CREDENTIALS.
     * Recorded independently: the login transaction rolls back when the exception leaves it.
     */
    private ApiException failure(UUID userId, String email, FailureReason reason) {
        auditService.recordIndependently(new AuditEvent(
                ActorType.PLATFORM_USER, userId, email, null,
                AuditAction.PLATFORM_LOGIN_FAILURE, null, null,
                Map.of("reason", reason.name()), null));
        return new ApiException(ErrorCode.INVALID_CREDENTIALS);
    }

    private enum FailureReason {
        UNKNOWN_EMAIL,
        BAD_PASSWORD,
        DISABLED
    }
}
