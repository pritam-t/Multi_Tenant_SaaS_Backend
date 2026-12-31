package com.pritam.saasbackend.tenantuser.application;

import com.pritam.saasbackend.audit.application.AuditService;
import com.pritam.saasbackend.audit.domain.AuditAction;
import com.pritam.saasbackend.common.api.ApiException;
import com.pritam.saasbackend.common.api.ErrorCode;
import com.pritam.saasbackend.common.api.PageResponse;
import com.pritam.saasbackend.common.validation.Emails;
import com.pritam.saasbackend.role.domain.Role;
import com.pritam.saasbackend.role.persistence.RoleRepository;
import com.pritam.saasbackend.security.Actor;
import com.pritam.saasbackend.security.session.application.RefreshTokenService;
import com.pritam.saasbackend.tenant.context.TenantContext;
import com.pritam.saasbackend.tenantuser.api.dto.CreateUserRequest;
import com.pritam.saasbackend.tenantuser.api.dto.UserResponse;
import com.pritam.saasbackend.tenantuser.domain.TenantUser;
import com.pritam.saasbackend.tenantuser.domain.TenantUserStatus;
import com.pritam.saasbackend.tenantuser.persistence.TenantUserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * User administration inside the current tenant, for tenant administrators and, through
 * {@code /platform/tenants/{id}/users}, for the platform. The endpoint checks the permission;
 * this class enforces the rules a permission alone cannot express (spec 11):
 * <ul>
 *   <li>nobody gives or takes a role that holds permissions they do not have themselves;</li>
 *   <li>nobody disables or deletes a user with more permissions than their own;</li>
 *   <li>nobody disables or deletes themselves;</li>
 *   <li>the tenant always keeps one active TENANT_ADMIN.</li>
 * </ul>
 */
@Service
public class TenantUserService {

    private static final String TARGET = "USER";

    private final TenantUserRepository tenantUserRepository;
    private final RoleRepository roleRepository;
    private final TenantUserAccess tenantUserAccess;
    private final RefreshTokenService refreshTokenService;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final TransactionTemplate transactionTemplate;

    public TenantUserService(
            TenantUserRepository tenantUserRepository,
            RoleRepository roleRepository,
            TenantUserAccess tenantUserAccess,
            RefreshTokenService refreshTokenService,
            PasswordEncoder passwordEncoder,
            AuditService auditService,
            TransactionTemplate transactionTemplate
    ) {
        this.tenantUserRepository = tenantUserRepository;
        this.roleRepository = roleRepository;
        this.tenantUserAccess = tenantUserAccess;
        this.refreshTokenService = refreshTokenService;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
        this.transactionTemplate = transactionTemplate;
    }

    @Transactional(readOnly = true)
    public PageResponse<UserResponse> list(int page, int size) {
        Sort byEmail = Sort.by("email");
        return PageResponse.of(tenantUserRepository.findAll(PageRequest.of(page, size, byEmail))
                .map(UserResponse::of));
    }

    @Transactional(readOnly = true)
    public UserResponse get(UUID userId) {
        return tenantUserRepository.findWithPermissionsById(userId)
                .map(UserResponse::of).orElseThrow(TenantUserService::notFound);
    }

    public UserResponse create(Actor actor, CreateUserRequest request) {
        // BCrypt runs before the transaction, so no pool connection is held during it.
        String passwordHash = passwordEncoder.encode(request.password());
        try {
            return transactionTemplate.execute(status -> {
                Role role = roleRepository.findByName(Role.TENANT_USER).orElseThrow();
                TenantUser user = tenantUserRepository.saveAndFlush(new TenantUser(
                        Emails.normalize(request.email()), request.displayName(), passwordHash, role));
                audit(actor, AuditAction.USER_CREATED, user, Map.of("email", user.getEmail()));
                return UserResponse.of(user);
            });
        } catch (DataIntegrityViolationException exception) {
            if (String.valueOf(exception.getMostSpecificCause().getMessage()).contains("uk_users_email_lower")) {
                throw new ApiException(ErrorCode.EMAIL_TAKEN);
            }
            throw exception;
        }
    }

    public UserResponse changeStatus(Actor actor, UUID userId, TenantUserStatus newStatus) {
        return changeUser(userId, () -> {
            TenantUser user = lock(userId);
            if (user.getStatus() == newStatus) {
                return UserResponse.of(user);
            }
            requireMayManage(actor, user);
            if (newStatus == TenantUserStatus.DISABLED) {
                requireAnotherAdmin(user);
                refreshTokenService.revokeAllOfTenantUser(TenantContext.require().id(), userId);
            }
            user.changeStatus(newStatus);
            audit(actor, newStatus == TenantUserStatus.DISABLED
                    ? AuditAction.USER_DISABLED : AuditAction.USER_ENABLED, user, Map.of("email", user.getEmail()));
            return UserResponse.of(user);
        });
    }

    public UserResponse setRoles(Actor actor, UUID userId, Set<UUID> roleIds) {
        return changeUser(userId, () -> {
            TenantUser user = lock(userId);
            Set<Role> newRoles = new HashSet<>(roleRepository.findAllById(roleIds));
            if (newRoles.size() != roleIds.size()) {
                throw new ApiException(ErrorCode.NOT_FOUND, "Role not found");
            }
            Set<Role> added = new HashSet<>(newRoles);
            added.removeAll(user.getRoles());
            Set<Role> removed = new HashSet<>(user.getRoles());
            removed.removeAll(newRoles);
            if (added.isEmpty() && removed.isEmpty()) {
                return UserResponse.of(user);
            }

            added.forEach(role -> requireCovers(actor, role.getPermissions()));
            removed.forEach(role -> requireCovers(actor, role.getPermissions()));
            if (removed.stream().anyMatch(role -> role.getName().equals(Role.TENANT_ADMIN))) {
                requireAnotherAdmin(user);
            }

            user.changeRoles(newRoles);
            added.forEach(role -> audit(actor, AuditAction.ROLE_ASSIGNED, user, Map.of("role", role.getName())));
            removed.forEach(role -> audit(actor, AuditAction.ROLE_REVOKED, user, Map.of("role", role.getName())));
            return UserResponse.of(user);
        });
    }

    public void delete(Actor actor, UUID userId) {
        changeUser(userId, () -> {
            TenantUser user = lock(userId);
            requireMayManage(actor, user);
            requireAnotherAdmin(user);
            refreshTokenService.revokeAllOfTenantUser(TenantContext.require().id(), userId);
            audit(actor, AuditAction.USER_DELETED, user, Map.of("email", user.getEmail()));
            tenantUserRepository.delete(user);
            return null;
        });
    }

    /** Runs the change in a transaction, then makes it effective for the user's next request. */
    private <T> T changeUser(UUID userId, Supplier<T> change) {
        try {
            return transactionTemplate.execute(status -> change.get());
        } finally {
            tenantUserAccess.evict(userId);
        }
    }

    /**
     * Locks the TENANT_ADMIN role before the user. That one row is the tenant-wide mutex for user
     * administration: without it, two admins demoting each other at the same moment would each
     * see the other as "still there", and the tenant would end up with none.
     */
    private TenantUser lock(UUID userId) {
        roleRepository.findByNameForUpdate(Role.TENANT_ADMIN).orElseThrow();
        return tenantUserRepository.findByIdForUpdate(userId).orElseThrow(TenantUserService::notFound);
    }

    private static void requireMayManage(Actor actor, TenantUser user) {
        if (actor.is(user.getId())) {
            throw new ApiException(ErrorCode.SELF_ACTION_FORBIDDEN);
        }
        requireCovers(actor, user.permissions());
    }

    private static void requireCovers(Actor actor, Set<String> permissions) {
        if (!actor.covers(permissions)) {
            throw new ApiException(ErrorCode.PRIVILEGE_ESCALATION);
        }
    }

    private void requireAnotherAdmin(TenantUser user) {
        if (user.isActive() && user.hasRole(Role.TENANT_ADMIN)
                && tenantUserRepository.countOtherActiveHolders(Role.TENANT_ADMIN, user.getId()) == 0) {
            throw new ApiException(ErrorCode.LAST_TENANT_ADMIN);
        }
    }

    private void audit(Actor actor, AuditAction action, TenantUser user, Map<String, Object> details) {
        auditService.record(actor.event(action, TenantContext.require().id(), TARGET, user.getId(), details));
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.NOT_FOUND, "User not found");
    }
}
