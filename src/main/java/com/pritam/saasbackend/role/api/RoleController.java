package com.pritam.saasbackend.role.api;

import com.pritam.saasbackend.role.api.dto.RoleRequest;
import com.pritam.saasbackend.role.api.dto.RoleResponse;
import com.pritam.saasbackend.role.application.RoleService;
import com.pritam.saasbackend.security.Actor;
import com.pritam.saasbackend.security.tenant.TenantPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/t/roles")
public class RoleController {

    private final RoleService roleService;

    public RoleController(RoleService roleService) {
        this.roleService = roleService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('ROLE_READ')")
    public List<RoleResponse> list() {
        return roleService.list();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('ROLE_MANAGE')")
    public RoleResponse create(
            @AuthenticationPrincipal TenantPrincipal principal, @Valid @RequestBody RoleRequest request
    ) {
        return roleService.create(Actor.of(principal), request);
    }

    @PutMapping("/{roleId}")
    @PreAuthorize("hasAuthority('ROLE_MANAGE')")
    public RoleResponse update(
            @AuthenticationPrincipal TenantPrincipal principal,
            @PathVariable UUID roleId,
            @Valid @RequestBody RoleRequest request
    ) {
        return roleService.update(Actor.of(principal), roleId, request);
    }

    @DeleteMapping("/{roleId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('ROLE_MANAGE')")
    public void delete(@AuthenticationPrincipal TenantPrincipal principal, @PathVariable UUID roleId) {
        roleService.delete(Actor.of(principal), roleId);
    }
}
