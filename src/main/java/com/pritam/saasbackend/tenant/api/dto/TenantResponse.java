package com.pritam.saasbackend.tenant.api.dto;

import com.pritam.saasbackend.tenant.domain.Tenant;
import com.pritam.saasbackend.tenant.domain.TenantStatus;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Without the schema name and the last error: both are internal. */
public record TenantResponse(
        UUID id,
        String name,
        String slug,
        TenantStatus status,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {

    public static TenantResponse of(Tenant tenant) {
        return new TenantResponse(tenant.getId(), tenant.getName(), tenant.getSlug(), tenant.getStatus(),
                tenant.getCreatedAt(), tenant.getUpdatedAt());
    }
}
