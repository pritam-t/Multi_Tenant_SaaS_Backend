package com.pritam.saasbackend.tenant.application;

import com.pritam.saasbackend.audit.application.AuditService;
import com.pritam.saasbackend.audit.domain.AuditAction;
import com.pritam.saasbackend.common.api.ApiException;
import com.pritam.saasbackend.common.api.ErrorCode;
import com.pritam.saasbackend.security.Actor;
import com.pritam.saasbackend.tenant.api.dto.CreateTenantRequest;
import com.pritam.saasbackend.tenant.api.dto.RetryProvisioningRequest;
import com.pritam.saasbackend.tenant.api.dto.TenantResponse;
import com.pritam.saasbackend.tenant.context.TenantContext;
import com.pritam.saasbackend.tenant.domain.Tenant;
import com.pritam.saasbackend.tenant.domain.TenantStatus;
import com.pritam.saasbackend.tenant.migration.TenantSchemaMigrator;
import com.pritam.saasbackend.tenant.persistence.TenantRepository;
import com.pritam.saasbackend.tenantuser.application.TenantAdminFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * Creates tenants (spec 8.5). Creating a schema, migrating it and filling it cannot be one
 * transaction, so the status column is a state machine that makes a half-finished tenant visible
 * and repairable:
 * <ol>
 *   <li>Transaction 1: registry row with status PROVISIONING. The unique slug settles races.</li>
 *   <li>Create and migrate the schema, including the default roles. Repeatable.</li>
 *   <li>Transaction 2: first admin + status ACTIVE + audit entry, all or nothing. So a tenant
 *       has an admin exactly when it was activated, and a retry can never create a second one.</li>
 * </ol>
 * Any failure in step 2 or 3 sets PROVISIONING_FAILED, and {@link #retry} starts again at step 2.
 */
@Service
public class TenantProvisioningService {

    private static final Logger log = LoggerFactory.getLogger(TenantProvisioningService.class);
    private static final Duration STUCK_AFTER = Duration.ofMinutes(5);
    private static final String TARGET = "TENANT";

    private final TenantRepository tenantRepository;
    private final TenantRegistry tenantRegistry;
    private final TenantSchemaMigrator schemaMigrator;
    private final TenantAdminFactory adminFactory;
    private final AuditService auditService;
    private final TransactionTemplate transactionTemplate;

    public TenantProvisioningService(
            TenantRepository tenantRepository,
            TenantRegistry tenantRegistry,
            TenantSchemaMigrator schemaMigrator,
            TenantAdminFactory adminFactory,
            AuditService auditService,
            TransactionTemplate transactionTemplate
    ) {
        this.tenantRepository = tenantRepository;
        this.tenantRegistry = tenantRegistry;
        this.schemaMigrator = schemaMigrator;
        this.adminFactory = adminFactory;
        this.auditService = auditService;
        this.transactionTemplate = transactionTemplate;
    }

    public TenantResponse create(Actor actor, CreateTenantRequest request) {
        Tenant tenant = register(request);
        return provision(actor, tenant.getId(), tenant.getSchemaName(),
                request.adminEmail(), request.initialPassword());
    }

    public TenantResponse retry(Actor actor, UUID tenantId, RetryProvisioningRequest request) {
        Tenant tenant = tenantRepository.findById(tenantId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Tenant not found"));

        OffsetDateTime now = OffsetDateTime.now();
        Integer claimed = transactionTemplate.execute(status ->
                tenantRepository.claimForRetry(tenantId, now, now.minus(STUCK_AFTER)));
        if (claimed == null || claimed == 0) {
            throw new ApiException(ErrorCode.TENANT_STATE_CONFLICT, "Only a failed provisioning can be retried");
        }
        return provision(actor, tenantId, tenant.getSchemaName(), request.adminEmail(), request.initialPassword());
    }

    private Tenant register(CreateTenantRequest request) {
        try {
            return tenantRepository.saveAndFlush(new Tenant(request.name().strip(), request.slug()));
        } catch (DataIntegrityViolationException exception) {
            if (String.valueOf(exception.getMostSpecificCause().getMessage()).contains("uk_tenants_slug")) {
                throw new ApiException(ErrorCode.TENANT_SLUG_TAKEN);
            }
            throw exception;
        }
    }

    private TenantResponse provision(
            Actor actor, UUID tenantId, String schemaName, String adminEmail, String adminPassword
    ) {
        try {
            schemaMigrator.migrate(schemaName);
            return TenantContext.call(new TenantContext.Tenant(tenantId, schemaName),
                    () -> transactionTemplate.execute(status -> activate(actor, tenantId, adminEmail, adminPassword)));
        } catch (RuntimeException exception) {
            log.error("Provisioning failed for tenant {}", tenantId, exception);
            markFailed(actor, tenantId, exception);
            throw new ApiException(ErrorCode.PROVISIONING_FAILED,
                    "Provisioning failed for tenant " + tenantId + "; it can be retried");
        } finally {
            tenantRegistry.evict(tenantId);
        }
    }

    /** Public and tenant tables in one transaction: public entities name their schema explicitly. */
    private TenantResponse activate(Actor actor, UUID tenantId, String adminEmail, String adminPassword) {
        Tenant tenant = tenantRepository.findByIdForUpdate(tenantId).orElseThrow();
        if (tenant.getStatus() != TenantStatus.PROVISIONING) {
            throw new IllegalStateException("Tenant is " + tenant.getStatus() + ", not PROVISIONING");
        }
        UUID adminId = adminFactory.createFirstAdmin(adminEmail, adminPassword);
        tenant.changeStatus(TenantStatus.ACTIVE);
        auditService.record(actor.event(AuditAction.TENANT_CREATED, tenantId, TARGET, tenantId,
                Map.of("slug", tenant.getSlug(), "adminId", adminId.toString())));
        return TenantResponse.of(tenant);
    }

    private void markFailed(Actor actor, UUID tenantId, RuntimeException cause) {
        transactionTemplate.executeWithoutResult(status ->
                tenantRepository.findByIdForUpdate(tenantId)
                        .filter(tenant -> tenant.getStatus() == TenantStatus.PROVISIONING)
                        .ifPresent(tenant -> {
                            tenant.failProvisioning(cause.getMessage());
                            auditService.record(actor.event(AuditAction.TENANT_PROVISIONING_FAILED, tenantId,
                                    TARGET, tenantId, Map.of("error", cause.getClass().getSimpleName())));
                        }));
    }
}
