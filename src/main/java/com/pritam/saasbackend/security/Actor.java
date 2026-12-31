package com.pritam.saasbackend.security;

import com.pritam.saasbackend.audit.application.AuditEvent;
import com.pritam.saasbackend.audit.domain.ActorType;
import com.pritam.saasbackend.audit.domain.AuditAction;
import com.pritam.saasbackend.security.platform.PlatformPrincipal;

import java.util.Map;
import java.util.UUID;

/** Who performs an action. Passed to services explicitly, so they never read the SecurityContext. */
public record Actor(ActorType type, UUID id, String email) {

    public static Actor of(PlatformPrincipal principal) {
        return new Actor(ActorType.PLATFORM_USER, principal.userId(), principal.email());
    }

    public AuditEvent event(
            AuditAction action, UUID tenantId, String targetType, Object targetId, Map<String, Object> details
    ) {
        return new AuditEvent(type, id, email, tenantId, action, targetType,
                targetId == null ? null : targetId.toString(), details, null);
    }
}
