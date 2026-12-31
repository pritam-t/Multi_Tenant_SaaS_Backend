package com.pritam.saasbackend.tenant.application;

import com.pritam.saasbackend.audit.application.AuditService;
import com.pritam.saasbackend.audit.domain.AuditAction;
import com.pritam.saasbackend.common.api.ApiException;
import com.pritam.saasbackend.common.api.ErrorCode;
import com.pritam.saasbackend.security.Actor;
import com.pritam.saasbackend.tenant.context.TenantContext;
import com.pritam.saasbackend.tenant.domain.TenantStatus;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * The one door through which a SUPER_ADMIN enters a tenant (spec 8.3): the tenant is named in the
 * path, the context lasts for one call, and the access is audited.
 */
@Component
public class CrossTenantAccess {

    private final TenantRegistry tenantRegistry;
    private final AuditService auditService;

    public CrossTenantAccess(TenantRegistry tenantRegistry, AuditService auditService) {
        this.tenantRegistry = tenantRegistry;
        this.auditService = auditService;
    }

    /** Reading leaves no trace of its own, so it is audited first; if that fails, nothing is read. */
    public <T> T read(Actor actor, UUID tenantId, String operation, Supplier<T> action) {
        TenantContext.Tenant tenant = enter(tenantId);
        auditService.record(actor.event(AuditAction.CROSS_TENANT_ACCESS, tenantId, "TENANT", tenantId,
                Map.of("operation", operation)));
        return TenantContext.call(tenant, action);
    }

    /** The service audits the specific change, with the platform user as actor, in its own transaction. */
    public <T> T write(UUID tenantId, Supplier<T> action) {
        return TenantContext.call(enter(tenantId), action);
    }

    private TenantContext.Tenant enter(UUID tenantId) {
        TenantRegistry.Entry tenant = tenantRegistry.findById(tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Tenant not found"));
        // Suspended is fine: that is when the platform needs to look inside.
        if (tenant.status() != TenantStatus.ACTIVE && tenant.status() != TenantStatus.SUSPENDED) {
            throw new ApiException(ErrorCode.TENANT_STATE_CONFLICT, "The tenant is " + tenant.status());
        }
        return tenant.context();
    }
}
