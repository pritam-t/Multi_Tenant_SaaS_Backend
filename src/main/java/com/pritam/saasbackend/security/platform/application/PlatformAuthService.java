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
import com.pritam.saasbackend.security.password.PasswordVerifier;
import com.pritam.saasbackend.security.platform.api.dto.PlatformLoginRequest;
import com.pritam.saasbackend.security.session.api.dto.TokenResponse;
import com.pritam.saasbackend.security.session.application.SessionService;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.UUID;

/**
 * Platform login (spec 11): one generic error for every failure, the same BCrypt cost
 * whether or not the account exists, and an audit entry for every attempt.
 * <p>
 * Deliberately not {@code @Transactional}: BCrypt is slow by design, and a transaction would
 * hold a pool connection during it and then need a second one for the failure audit. A few
 * parallel failed logins could then exhaust the pool.
 */
@Service
public class PlatformAuthService {

    private final PlatformUserRepository platformUserRepository;
    private final PasswordVerifier passwordVerifier;
    private final SessionService sessionService;
    private final AuditService auditService;

    public PlatformAuthService(
            PlatformUserRepository platformUserRepository,
            PasswordVerifier passwordVerifier,
            SessionService sessionService,
            AuditService auditService
    ) {
        this.platformUserRepository = platformUserRepository;
        this.passwordVerifier = passwordVerifier;
        this.sessionService = sessionService;
        this.auditService = auditService;
    }

    public TokenResponse login(PlatformLoginRequest request) {
        String email = PlatformUserService.normalizeEmail(request.email());
        PlatformUser user = platformUserRepository.findByEmailIgnoringCase(email).orElse(null);

        boolean passwordMatches =
                passwordVerifier.matches(request.password(), user == null ? null : user.getPasswordHash());

        if (user == null) {
            throw failure(null, email, FailureReason.UNKNOWN_EMAIL);
        }
        if (!passwordMatches) {
            throw failure(user.getId(), email, FailureReason.BAD_PASSWORD);
        }
        // Checked only after the hash comparison: a disabled account costs the same and gets
        // the same answer as a wrong password.
        if (user.getStatus() != PlatformUserStatus.ACTIVE) {
            throw failure(user.getId(), email, FailureReason.DISABLED);
        }

        return sessionService.startPlatformSession(user)
                .orElseThrow(() -> failure(user.getId(), email, FailureReason.ACCOUNT_CHANGED));
    }

    /** The reason goes to the audit log only; the client always sees INVALID_CREDENTIALS. */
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
        DISABLED,
        ACCOUNT_CHANGED
    }
}
