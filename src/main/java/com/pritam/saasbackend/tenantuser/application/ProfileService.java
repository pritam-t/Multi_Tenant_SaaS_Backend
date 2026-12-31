package com.pritam.saasbackend.tenantuser.application;

import com.pritam.saasbackend.audit.application.AuditService;
import com.pritam.saasbackend.audit.domain.AuditAction;
import com.pritam.saasbackend.common.api.ApiException;
import com.pritam.saasbackend.common.api.ErrorCode;
import com.pritam.saasbackend.security.Actor;
import com.pritam.saasbackend.security.password.PasswordVerifier;
import com.pritam.saasbackend.security.session.application.RefreshTokenService;
import com.pritam.saasbackend.security.tenant.TenantPrincipal;
import com.pritam.saasbackend.tenantuser.api.dto.ChangePasswordRequest;
import com.pritam.saasbackend.tenantuser.api.dto.ProfileResponse;
import com.pritam.saasbackend.tenantuser.domain.TenantUser;
import com.pritam.saasbackend.tenantuser.persistence.TenantUserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** A tenant user's own account. Needs no permission: the id always comes from the token. */
@Service
public class ProfileService {

    private final TenantUserRepository tenantUserRepository;
    private final TenantUserAccess tenantUserAccess;
    private final PasswordVerifier passwordVerifier;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenService refreshTokenService;
    private final AuditService auditService;
    private final TransactionTemplate transactionTemplate;

    public ProfileService(
            TenantUserRepository tenantUserRepository,
            TenantUserAccess tenantUserAccess,
            PasswordVerifier passwordVerifier,
            PasswordEncoder passwordEncoder,
            RefreshTokenService refreshTokenService,
            AuditService auditService,
            TransactionTemplate transactionTemplate
    ) {
        this.tenantUserRepository = tenantUserRepository;
        this.tenantUserAccess = tenantUserAccess;
        this.passwordVerifier = passwordVerifier;
        this.passwordEncoder = passwordEncoder;
        this.refreshTokenService = refreshTokenService;
        this.auditService = auditService;
        this.transactionTemplate = transactionTemplate;
    }

    @Transactional(readOnly = true)
    public ProfileResponse get(TenantPrincipal principal) {
        return tenantUserRepository.findWithPermissionsById(principal.userId())
                .map(ProfileResponse::of).orElseThrow(ProfileService::gone);
    }

    @Transactional
    public ProfileResponse rename(TenantPrincipal principal, String displayName) {
        TenantUser user = tenantUserRepository.findByIdForUpdate(principal.userId()).orElseThrow(ProfileService::gone);
        user.rename(displayName.strip());
        return ProfileResponse.of(user);
    }

    /** Ends every login of this user, including the current one: whoever knew the old password is out. */
    public void changePassword(TenantPrincipal principal, ChangePasswordRequest request) {
        // BCrypt runs before the transaction, so no pool connection is held during it.
        String oldHash = tenantUserRepository.findById(principal.userId())
                .map(TenantUser::getPasswordHash).orElseThrow(ProfileService::gone);
        if (!passwordVerifier.matches(request.currentPassword(), oldHash)) {
            throw wrongPassword();
        }
        String newHash = passwordEncoder.encode(request.newPassword());

        transactionTemplate.executeWithoutResult(status -> {
            TenantUser user = tenantUserRepository.findByIdForUpdate(principal.userId())
                    .filter(current -> current.getPasswordHash().equals(oldHash))
                    .orElseThrow(ProfileService::wrongPassword);
            user.changePassword(newHash);
            refreshTokenService.revokeAllOfTenantUser(principal.tenantId(), user.getId());
            auditService.record(Actor.of(principal).event(AuditAction.PASSWORD_CHANGED, principal.tenantId(),
                    "USER", user.getId(), null));
        });
        tenantUserAccess.evict(principal.userId());
    }

    private static ApiException wrongPassword() {
        return new ApiException(ErrorCode.INVALID_CREDENTIALS, "The current password is wrong");
    }

    /** Deleted between authentication and this query. */
    private static ApiException gone() {
        return new ApiException(ErrorCode.NOT_FOUND, "User not found");
    }
}
