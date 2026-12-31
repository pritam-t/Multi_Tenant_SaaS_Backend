package com.pritam.saasbackend.security;

import com.pritam.saasbackend.audit.application.AuditEvent;
import com.pritam.saasbackend.audit.domain.ActorType;
import com.pritam.saasbackend.audit.domain.AuditAction;
import com.pritam.saasbackend.security.platform.PlatformPrincipal;
import com.pritam.saasbackend.security.tenant.TenantPrincipal;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Who performs an action. Passed to services explicitly, so they never read the SecurityContext.
 *
 * @param permissions the actor's own permissions; empty for a SUPER_ADMIN, who is not limited by them
 */
public record Actor(ActorType type, UUID id, String email, Set<String> permissions) {

    public static Actor of(PlatformPrincipal principal) {
        return new Actor(ActorType.PLATFORM_USER, principal.userId(), principal.email(), Set.of());
    }

    public static Actor of(TenantPrincipal principal) {
        return new Actor(ActorType.TENANT_USER, principal.userId(), principal.email(), principal.permissions());
    }

    /** The core escalation rule (spec 11): nobody hands out, or takes away, more than they have. */
    public boolean covers(Collection<String> required) {
        return type == ActorType.PLATFORM_USER || permissions.containsAll(required);
    }

    public boolean is(UUID tenantUserId) {
        return type == ActorType.TENANT_USER && id.equals(tenantUserId);
    }

    public AuditEvent event(
            AuditAction action, UUID tenantId, String targetType, Object targetId, Map<String, Object> details
    ) {
        return new AuditEvent(type, id, email, tenantId, action, targetType,
                targetId == null ? null : targetId.toString(), details, null);
    }
}
