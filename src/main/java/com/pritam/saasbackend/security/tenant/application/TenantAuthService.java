package com.pritam.saasbackend.security.tenant.application;

import com.pritam.saasbackend.audit.application.AuditEvent;
import com.pritam.saasbackend.audit.application.AuditService;
import com.pritam.saasbackend.audit.domain.ActorType;
import com.pritam.saasbackend.audit.domain.AuditAction;
import com.pritam.saasbackend.common.api.ApiException;
import com.pritam.saasbackend.common.api.ErrorCode;
import com.pritam.saasbackend.common.validation.Emails;
import com.pritam.saasbackend.security.password.PasswordVerifier;
import com.pritam.saasbackend.security.session.api.dto.TokenResponse;
import com.pritam.saasbackend.security.session.application.SessionService;
import com.pritam.saasbackend.security.tenant.api.dto.TenantLoginRequest;
import com.pritam.saasbackend.tenant.application.TenantRegistry;
import com.pritam.saasbackend.tenant.context.TenantContext;
import com.pritam.saasbackend.tenantuser.domain.TenantUser;
import com.pritam.saasbackend.tenantuser.persistence.TenantUserRepository;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.UUID;

/**
 * Tenant login (spec 8.4): the slug selects the tenant, and the password is checked inside that
 * tenant's schema only, so credentials of one tenant are meaningless in another.
 * <p>
 * An unknown slug, an unknown email and a wrong password look the same and cost the same.
 * Not {@code @Transactional}, for the reason given in {@code PlatformAuthService}.
 */
@Service
public class TenantAuthService {

    private final TenantRegistry tenantRegistry;
    private final TenantUserRepository tenantUserRepository;
    private final PasswordVerifier passwordVerifier;
    private final SessionService sessionService;
    private final AuditService auditService;

    public TenantAuthService(
            TenantRegistry tenantRegistry,
            TenantUserRepository tenantUserRepository,
            PasswordVerifier passwordVerifier,
            SessionService sessionService,
            AuditService auditService
    ) {
        this.tenantRegistry = tenantRegistry;
        this.tenantUserRepository = tenantUserRepository;
        this.passwordVerifier = passwordVerifier;
        this.sessionService = sessionService;
        this.auditService = auditService;
    }

    public TokenResponse login(String tenantSlug, TenantLoginRequest request) {
        String email = Emails.normalize(request.email());
        TenantRegistry.Entry tenant = tenantRegistry.findBySlug(tenantSlug).orElse(null);

        if (tenant == null) {
            passwordVerifier.matches(request.password(), null);
            throw failure(null, null, email, FailureReason.UNKNOWN_TENANT, ErrorCode.INVALID_CREDENTIALS);
        }
        return switch (tenant.status()) {
            case ACTIVE -> TenantContext.call(tenant.context(), () -> login(tenant.id(), email, request.password()));
            case SUSPENDED -> throw failure(tenant.id(), null, email,
                    FailureReason.TENANT_SUSPENDED, ErrorCode.TENANT_SUSPENDED);
            case PROVISIONING, PROVISIONING_FAILED, MIGRATION_FAILED -> throw failure(tenant.id(), null, email,
                    FailureReason.TENANT_UNAVAILABLE, ErrorCode.TENANT_UNAVAILABLE);
        };
    }

    private TokenResponse login(UUID tenantId, String email, String password) {
        TenantUser user = tenantUserRepository.findByEmailIgnoringCase(email).orElse(null);
        boolean passwordMatches = passwordVerifier.matches(password, user == null ? null : user.getPasswordHash());

        if (user == null) {
            throw failure(tenantId, null, email, FailureReason.UNKNOWN_EMAIL, ErrorCode.INVALID_CREDENTIALS);
        }
        if (!passwordMatches) {
            throw failure(tenantId, user.getId(), email, FailureReason.BAD_PASSWORD, ErrorCode.INVALID_CREDENTIALS);
        }
        if (!user.isActive()) {
            throw failure(tenantId, user.getId(), email, FailureReason.DISABLED, ErrorCode.INVALID_CREDENTIALS);
        }
        return sessionService.startTenantSession(user).orElseThrow(() -> failure(
                tenantId, user.getId(), email, FailureReason.ACCOUNT_CHANGED, ErrorCode.INVALID_CREDENTIALS));
    }

    /** The precise reason goes to the audit log only. */
    private ApiException failure(UUID tenantId, UUID userId, String email, FailureReason reason, ErrorCode code) {
        auditService.recordIndependently(new AuditEvent(
                ActorType.TENANT_USER, userId, email, tenantId,
                AuditAction.TENANT_USER_LOGIN_FAILURE, null, null,
                Map.of("reason", reason.name()), null));
        return new ApiException(code);
    }

    private enum FailureReason {
        UNKNOWN_TENANT,
        TENANT_SUSPENDED,
        TENANT_UNAVAILABLE,
        UNKNOWN_EMAIL,
        BAD_PASSWORD,
        DISABLED,
        ACCOUNT_CHANGED
    }
}
