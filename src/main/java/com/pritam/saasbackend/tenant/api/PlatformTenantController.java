package com.pritam.saasbackend.tenant.api;

import com.pritam.saasbackend.common.api.PageResponse;
import com.pritam.saasbackend.security.Actor;
import com.pritam.saasbackend.security.platform.PlatformPrincipal;
import com.pritam.saasbackend.tenant.api.dto.CreateTenantRequest;
import com.pritam.saasbackend.tenant.api.dto.RetryProvisioningRequest;
import com.pritam.saasbackend.tenant.api.dto.TenantResponse;
import com.pritam.saasbackend.tenant.api.dto.UpdateTenantRequest;
import com.pritam.saasbackend.tenant.application.TenantProvisioningService;
import com.pritam.saasbackend.tenant.application.TenantService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Tenant administration. The /platform/** chain already requires SUPER_ADMIN. */
@RestController
@RequestMapping("/platform/tenants")
public class PlatformTenantController {

    private final TenantProvisioningService provisioningService;
    private final TenantService tenantService;

    public PlatformTenantController(TenantProvisioningService provisioningService, TenantService tenantService) {
        this.provisioningService = provisioningService;
        this.tenantService = tenantService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TenantResponse create(
            @AuthenticationPrincipal PlatformPrincipal principal, @Valid @RequestBody CreateTenantRequest request
    ) {
        return provisioningService.create(Actor.of(principal), request);
    }

    @PostMapping("/{tenantId}/retry-provisioning")
    public TenantResponse retryProvisioning(
            @AuthenticationPrincipal PlatformPrincipal principal,
            @PathVariable UUID tenantId,
            @Valid @RequestBody RetryProvisioningRequest request
    ) {
        return provisioningService.retry(Actor.of(principal), tenantId, request);
    }

    @GetMapping
    public PageResponse<TenantResponse> list(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(PageResponse.MAX_SIZE) int size
    ) {
        return tenantService.list(page, size);
    }

    @GetMapping("/{tenantId}")
    public TenantResponse get(@PathVariable UUID tenantId) {
        return tenantService.get(tenantId);
    }

    @PatchMapping("/{tenantId}")
    public TenantResponse update(
            @AuthenticationPrincipal PlatformPrincipal principal,
            @PathVariable UUID tenantId,
            @Valid @RequestBody UpdateTenantRequest request
    ) {
        return tenantService.update(Actor.of(principal), tenantId, request);
    }
}
