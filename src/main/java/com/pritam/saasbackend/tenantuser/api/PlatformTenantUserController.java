package com.pritam.saasbackend.tenantuser.api;

import com.pritam.saasbackend.common.api.PageResponse;
import com.pritam.saasbackend.role.api.dto.RoleRequest;
import com.pritam.saasbackend.role.api.dto.RoleResponse;
import com.pritam.saasbackend.role.application.RoleService;
import com.pritam.saasbackend.security.Actor;
import com.pritam.saasbackend.security.platform.PlatformPrincipal;
import com.pritam.saasbackend.tenant.application.CrossTenantAccess;
import com.pritam.saasbackend.tenantuser.api.dto.ChangeUserStatusRequest;
import com.pritam.saasbackend.tenantuser.api.dto.CreateUserRequest;
import com.pritam.saasbackend.tenantuser.api.dto.SetRolesRequest;
import com.pritam.saasbackend.tenantuser.api.dto.UserResponse;
import com.pritam.saasbackend.tenantuser.application.TenantUserService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Users and roles of any tenant, for SUPER_ADMIN. Same services and rules as the tenant's own
 * endpoints; {@link CrossTenantAccess} selects the tenant and audits.
 */
@RestController
@RequestMapping("/platform/tenants/{tenantId}")
public class PlatformTenantUserController {

    private final CrossTenantAccess tenants;
    private final TenantUserService tenantUserService;
    private final RoleService roleService;

    public PlatformTenantUserController(
            CrossTenantAccess tenants, TenantUserService tenantUserService, RoleService roleService
    ) {
        this.tenants = tenants;
        this.tenantUserService = tenantUserService;
        this.roleService = roleService;
    }

    @GetMapping("/users")
    public PageResponse<UserResponse> listUsers(
            @AuthenticationPrincipal PlatformPrincipal principal,
            @PathVariable UUID tenantId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(PageResponse.MAX_SIZE) int size
    ) {
        return tenants.read(Actor.of(principal), tenantId, "LIST_USERS", () -> tenantUserService.list(page, size));
    }

    @GetMapping("/users/{userId}")
    public UserResponse getUser(
            @AuthenticationPrincipal PlatformPrincipal principal,
            @PathVariable UUID tenantId, @PathVariable UUID userId
    ) {
        return tenants.read(Actor.of(principal), tenantId, "READ_USER", () -> tenantUserService.get(userId));
    }

    @PostMapping("/users")
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse createUser(
            @AuthenticationPrincipal PlatformPrincipal principal,
            @PathVariable UUID tenantId, @Valid @RequestBody CreateUserRequest request
    ) {
        return tenants.write(tenantId, () -> tenantUserService.create(Actor.of(principal), request));
    }

    @PatchMapping("/users/{userId}")
    public UserResponse changeUserStatus(
            @AuthenticationPrincipal PlatformPrincipal principal,
            @PathVariable UUID tenantId, @PathVariable UUID userId,
            @Valid @RequestBody ChangeUserStatusRequest request
    ) {
        return tenants.write(tenantId,
                () -> tenantUserService.changeStatus(Actor.of(principal), userId, request.status()));
    }

    @PutMapping("/users/{userId}/roles")
    public UserResponse setUserRoles(
            @AuthenticationPrincipal PlatformPrincipal principal,
            @PathVariable UUID tenantId, @PathVariable UUID userId, @Valid @RequestBody SetRolesRequest request
    ) {
        return tenants.write(tenantId,
                () -> tenantUserService.setRoles(Actor.of(principal), userId, request.roleIds()));
    }

    @DeleteMapping("/users/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteUser(
            @AuthenticationPrincipal PlatformPrincipal principal,
            @PathVariable UUID tenantId, @PathVariable UUID userId
    ) {
        tenants.write(tenantId, () -> {
            tenantUserService.delete(Actor.of(principal), userId);
            return null;
        });
    }

    @GetMapping("/roles")
    public List<RoleResponse> listRoles(
            @AuthenticationPrincipal PlatformPrincipal principal, @PathVariable UUID tenantId
    ) {
        return tenants.read(Actor.of(principal), tenantId, "LIST_ROLES", roleService::list);
    }

    @PostMapping("/roles")
    @ResponseStatus(HttpStatus.CREATED)
    public RoleResponse createRole(
            @AuthenticationPrincipal PlatformPrincipal principal,
            @PathVariable UUID tenantId, @Valid @RequestBody RoleRequest request
    ) {
        return tenants.write(tenantId, () -> roleService.create(Actor.of(principal), request));
    }

    @PutMapping("/roles/{roleId}")
    public RoleResponse updateRole(
            @AuthenticationPrincipal PlatformPrincipal principal,
            @PathVariable UUID tenantId, @PathVariable UUID roleId, @Valid @RequestBody RoleRequest request
    ) {
        return tenants.write(tenantId, () -> roleService.update(Actor.of(principal), roleId, request));
    }

    @DeleteMapping("/roles/{roleId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteRole(
            @AuthenticationPrincipal PlatformPrincipal principal,
            @PathVariable UUID tenantId, @PathVariable UUID roleId
    ) {
        tenants.write(tenantId, () -> {
            roleService.delete(Actor.of(principal), roleId);
            return null;
        });
    }
}
