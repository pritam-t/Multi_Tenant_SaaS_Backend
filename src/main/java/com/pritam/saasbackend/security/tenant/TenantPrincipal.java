package com.pritam.saasbackend.security.tenant;

import java.util.Set;
import java.util.UUID;

/** The authenticated tenant user, as stored in the SecurityContext. */
public record TenantPrincipal(
        UUID userId,
        String email,
        UUID tenantId,
        Set<String> permissions
) {
}
