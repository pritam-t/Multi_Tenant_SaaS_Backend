package com.pritam.saasbackend.tenant.api;

import com.pritam.saasbackend.security.tenant.TenantPrincipal;
import com.pritam.saasbackend.tenant.api.dto.TenantResponse;
import com.pritam.saasbackend.tenant.application.TenantService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** A tenant may look at its own registry entry, but only the platform may change it. */
@RestController
public class OwnTenantController {

    private final TenantService tenantService;

    public OwnTenantController(TenantService tenantService) {
        this.tenantService = tenantService;
    }

    @GetMapping("/t/tenant")
    @PreAuthorize("hasAuthority('TENANT_READ')")
    public TenantResponse get(@AuthenticationPrincipal TenantPrincipal principal) {
        return tenantService.get(principal.tenantId());
    }
}
