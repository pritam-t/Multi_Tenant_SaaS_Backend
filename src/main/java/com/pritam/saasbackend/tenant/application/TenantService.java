package com.pritam.saasbackend.tenant.application;

import com.pritam.saasbackend.audit.application.AuditService;
import com.pritam.saasbackend.audit.domain.AuditAction;
import com.pritam.saasbackend.common.api.ApiException;
import com.pritam.saasbackend.common.api.ErrorCode;
import com.pritam.saasbackend.common.api.PageResponse;
import com.pritam.saasbackend.security.Actor;
import com.pritam.saasbackend.tenant.api.dto.TenantResponse;
import com.pritam.saasbackend.tenant.api.dto.UpdateTenantRequest;
import com.pritam.saasbackend.tenant.domain.Tenant;
import com.pritam.saasbackend.tenant.domain.TenantStatus;
import com.pritam.saasbackend.tenant.migration.TenantSchemaMigrator;
import com.pritam.saasbackend.tenant.persistence.TenantRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.UUID;

/** Platform view of the tenant registry: list, read, rename, suspend and activate. */
@Service
public class TenantService {

    private static final String TARGET = "TENANT";

    private final TenantRepository tenantRepository;
    private final TenantRegistry tenantRegistry;
    private final TenantSchemaMigrator schemaMigrator;
    private final AuditService auditService;
    private final TransactionTemplate transactionTemplate;

    public TenantService(
            TenantRepository tenantRepository,
            TenantRegistry tenantRegistry,
            TenantSchemaMigrator schemaMigrator,
            AuditService auditService,
            TransactionTemplate transactionTemplate
    ) {
        this.tenantRepository = tenantRepository;
        this.tenantRegistry = tenantRegistry;
        this.schemaMigrator = schemaMigrator;
        this.auditService = auditService;
        this.transactionTemplate = transactionTemplate;
    }

    public PageResponse<TenantResponse> list(int page, int size) {
        Sort newestFirst = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id"));
        return PageResponse.of(tenantRepository.findAll(PageRequest.of(page, size, newestFirst))
                .map(TenantResponse::of));
    }

    public TenantResponse get(UUID tenantId) {
        return TenantResponse.of(find(tenantId));
    }

    public TenantResponse update(Actor actor, UUID tenantId, UpdateTenantRequest request) {
        Tenant before = find(tenantId);
        if (request.status() == TenantStatus.ACTIVE && before.getStatus() == TenantStatus.SUSPENDED) {
            // Startup skips suspended tenants, so catch up on migrations before letting anyone in.
            schemaMigrator.migrate(before.getSchemaName());
        }
        try {
            return transactionTemplate.execute(status -> {
                Tenant tenant = tenantRepository.findByIdForUpdate(tenantId).orElseThrow(TenantService::notFound);
                rename(actor, tenant, request.name());
                changeStatus(actor, tenant, request.status());
                return TenantResponse.of(tenant);
            });
        } finally {
            tenantRegistry.evict(tenantId);
        }
    }

    private void rename(Actor actor, Tenant tenant, String newName) {
        if (newName == null || newName.strip().equals(tenant.getName())) {
            return;
        }
        String oldName = tenant.getName();
        tenant.rename(newName.strip());
        auditService.record(actor.event(AuditAction.TENANT_UPDATED, tenant.getId(), TARGET, tenant.getId(),
                Map.of("oldName", oldName, "newName", tenant.getName())));
    }

    /** Only ACTIVE and SUSPENDED can be set by hand; the other states belong to provisioning and migration. */
    private void changeStatus(Actor actor, Tenant tenant, TenantStatus newStatus) {
        if (newStatus == null || newStatus == tenant.getStatus()) {
            return;
        }
        AuditAction action;
        if (tenant.getStatus() == TenantStatus.ACTIVE && newStatus == TenantStatus.SUSPENDED) {
            action = AuditAction.TENANT_SUSPENDED;
        } else if (tenant.getStatus() == TenantStatus.SUSPENDED && newStatus == TenantStatus.ACTIVE) {
            action = AuditAction.TENANT_ACTIVATED;
        } else {
            throw new ApiException(ErrorCode.TENANT_STATE_CONFLICT,
                    "A tenant that is " + tenant.getStatus() + " cannot be set to " + newStatus);
        }
        tenant.changeStatus(newStatus);
        auditService.record(actor.event(action, tenant.getId(), TARGET, tenant.getId(), null));
    }

    private Tenant find(UUID tenantId) {
        return tenantRepository.findById(tenantId).orElseThrow(TenantService::notFound);
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.NOT_FOUND, "Tenant not found");
    }
}
