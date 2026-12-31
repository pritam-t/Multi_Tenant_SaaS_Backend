package com.pritam.saasbackend.role.application;

import com.pritam.saasbackend.audit.application.AuditService;
import com.pritam.saasbackend.audit.domain.AuditAction;
import com.pritam.saasbackend.common.api.ApiException;
import com.pritam.saasbackend.common.api.ErrorCode;
import com.pritam.saasbackend.permission.persistence.PermissionRepository;
import com.pritam.saasbackend.role.api.dto.RoleRequest;
import com.pritam.saasbackend.role.api.dto.RoleResponse;
import com.pritam.saasbackend.role.domain.Role;
import com.pritam.saasbackend.role.persistence.RoleRepository;
import com.pritam.saasbackend.security.Actor;
import com.pritam.saasbackend.tenant.context.TenantContext;
import com.pritam.saasbackend.tenantuser.application.TenantUserAccess;
import com.pritam.saasbackend.tenantuser.persistence.TenantUserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Custom roles of the current tenant. System roles are read-only, and nobody can create, change or
 * delete a role holding permissions they do not have. Without that rule for <i>changes</i>, a user
 * with ROLE_MANAGE could simply add every permission to a role they already hold.
 */
@Service
public class RoleService {

    private static final String TARGET = "ROLE";

    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final TenantUserRepository tenantUserRepository;
    private final TenantUserAccess tenantUserAccess;
    private final AuditService auditService;
    private final TransactionTemplate transactionTemplate;

    public RoleService(
            RoleRepository roleRepository,
            PermissionRepository permissionRepository,
            TenantUserRepository tenantUserRepository,
            TenantUserAccess tenantUserAccess,
            AuditService auditService,
            TransactionTemplate transactionTemplate
    ) {
        this.roleRepository = roleRepository;
        this.permissionRepository = permissionRepository;
        this.tenantUserRepository = tenantUserRepository;
        this.tenantUserAccess = tenantUserAccess;
        this.auditService = auditService;
        this.transactionTemplate = transactionTemplate;
    }

    @Transactional(readOnly = true)
    public List<RoleResponse> list() {
        return roleRepository.findAll(Sort.by("name")).stream().map(RoleResponse::of).toList();
    }

    public RoleResponse create(Actor actor, RoleRequest request) {
        return withUniqueName(() -> transactionTemplate.execute(status -> {
            requireGrantable(actor, request.permissions());
            Role role = roleRepository.saveAndFlush(
                    new Role(request.name(), request.description(), request.permissions()));
            audit(actor, AuditAction.ROLE_CREATED, role);
            return RoleResponse.of(role);
        }));
    }

    public RoleResponse update(Actor actor, UUID roleId, RoleRequest request) {
        record Change(RoleResponse role, List<UUID> holders) {
        }
        Change change = withUniqueName(() -> transactionTemplate.execute(status -> {
            Role role = lockCustomRole(actor, roleId);
            requireGrantable(actor, request.permissions());
            role.change(request.name(), request.description(), request.permissions());
            roleRepository.flush();
            audit(actor, AuditAction.ROLE_UPDATED, role);
            return new Change(RoleResponse.of(role), tenantUserRepository.findIdsByRoleId(roleId));
        }));
        // Permissions are resolved per request, so holders get the new ones at once; no new login needed.
        tenantUserAccess.evictAll(change.holders());
        return change.role();
    }

    public void delete(Actor actor, UUID roleId) {
        transactionTemplate.executeWithoutResult(status -> {
            Role role = lockCustomRole(actor, roleId);
            if (!tenantUserRepository.findIdsByRoleId(roleId).isEmpty()) {
                throw new ApiException(ErrorCode.ROLE_IN_USE);
            }
            audit(actor, AuditAction.ROLE_DELETED, role);
            roleRepository.delete(role);
        });
    }

    private Role lockCustomRole(Actor actor, UUID roleId) {
        Role role = roleRepository.findByIdForUpdate(roleId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Role not found"));
        if (role.isSystemRole()) {
            throw new ApiException(ErrorCode.SYSTEM_ROLE_IMMUTABLE);
        }
        requireCovers(actor, role.getPermissions());
        return role;
    }

    private void requireGrantable(Actor actor, Set<String> permissions) {
        if (permissionRepository.countByCodeIn(permissions) != permissions.size()) {
            throw new ApiException(ErrorCode.UNKNOWN_PERMISSION);
        }
        requireCovers(actor, permissions);
    }

    private static void requireCovers(Actor actor, Set<String> permissions) {
        if (!actor.covers(permissions)) {
            throw new ApiException(ErrorCode.PRIVILEGE_ESCALATION);
        }
    }

    private static <T> T withUniqueName(Supplier<T> change) {
        try {
            return change.get();
        } catch (DataIntegrityViolationException exception) {
            if (String.valueOf(exception.getMostSpecificCause().getMessage()).contains("uk_roles_name")) {
                throw new ApiException(ErrorCode.ROLE_NAME_TAKEN);
            }
            throw exception;
        }
    }

    private void audit(Actor actor, AuditAction action, Role role) {
        auditService.record(actor.event(action, TenantContext.require().id(), TARGET, role.getId(),
                Map.of("name", role.getName(), "permissions", role.getPermissions().stream().sorted().toList())));
    }
}
