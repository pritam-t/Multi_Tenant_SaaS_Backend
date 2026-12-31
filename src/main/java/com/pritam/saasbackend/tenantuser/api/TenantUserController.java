package com.pritam.saasbackend.tenantuser.api;

import com.pritam.saasbackend.common.api.PageResponse;
import com.pritam.saasbackend.security.Actor;
import com.pritam.saasbackend.security.tenant.TenantPrincipal;
import com.pritam.saasbackend.tenantuser.api.dto.ChangeUserStatusRequest;
import com.pritam.saasbackend.tenantuser.api.dto.CreateUserRequest;
import com.pritam.saasbackend.tenantuser.api.dto.SetRolesRequest;
import com.pritam.saasbackend.tenantuser.api.dto.UserResponse;
import com.pritam.saasbackend.tenantuser.application.TenantUserService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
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

import java.util.UUID;

/** Users of the caller's own tenant. There is no tenant in the path: it comes from the token. */
@RestController
@RequestMapping("/t/users")
public class TenantUserController {

    private final TenantUserService tenantUserService;

    public TenantUserController(TenantUserService tenantUserService) {
        this.tenantUserService = tenantUserService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('USER_READ')")
    public PageResponse<UserResponse> list(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(PageResponse.MAX_SIZE) int size
    ) {
        return tenantUserService.list(page, size);
    }

    @GetMapping("/{userId}")
    @PreAuthorize("hasAuthority('USER_READ')")
    public UserResponse get(@PathVariable UUID userId) {
        return tenantUserService.get(userId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('USER_CREATE')")
    public UserResponse create(
            @AuthenticationPrincipal TenantPrincipal principal, @Valid @RequestBody CreateUserRequest request
    ) {
        return tenantUserService.create(Actor.of(principal), request);
    }

    @PatchMapping("/{userId}")
    @PreAuthorize("hasAuthority('USER_UPDATE')")
    public UserResponse changeStatus(
            @AuthenticationPrincipal TenantPrincipal principal,
            @PathVariable UUID userId,
            @Valid @RequestBody ChangeUserStatusRequest request
    ) {
        return tenantUserService.changeStatus(Actor.of(principal), userId, request.status());
    }

    @PutMapping("/{userId}/roles")
    @PreAuthorize("hasAuthority('ROLE_ASSIGN')")
    public UserResponse setRoles(
            @AuthenticationPrincipal TenantPrincipal principal,
            @PathVariable UUID userId,
            @Valid @RequestBody SetRolesRequest request
    ) {
        return tenantUserService.setRoles(Actor.of(principal), userId, request.roleIds());
    }

    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('USER_DELETE')")
    public void delete(@AuthenticationPrincipal TenantPrincipal principal, @PathVariable UUID userId) {
        tenantUserService.delete(Actor.of(principal), userId);
    }
}
