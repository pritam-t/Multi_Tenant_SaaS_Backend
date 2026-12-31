package com.pritam.saasbackend.tenant.api.dto;

import com.pritam.saasbackend.tenant.domain.TenantStatus;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Absent fields stay unchanged. {@code status} may be ACTIVE or SUSPENDED. */
public record UpdateTenantRequest(
        @Size(max = 100) @Pattern(regexp = "(?s).*\\S.*", message = "must not be blank") String name,
        TenantStatus status
) {
}
