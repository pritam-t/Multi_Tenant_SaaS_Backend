package com.pritam.saasbackend.audit.api;

import com.pritam.saasbackend.audit.domain.ActorType;
import com.pritam.saasbackend.audit.domain.AuditAction;
import com.pritam.saasbackend.audit.domain.AuditLogEntry;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

public record AuditEntryResponse(
        UUID id,
        OffsetDateTime createdAt,
        ActorType actorType,
        UUID actorId,
        String actorEmail,
        UUID tenantId,
        AuditAction action,
        String targetType,
        String targetId,
        Map<String, Object> details,
        String ip
) {

    static AuditEntryResponse of(AuditLogEntry entry) {
        return new AuditEntryResponse(entry.getId(), entry.getCreatedAt(), entry.getActorType(), entry.getActorId(),
                entry.getActorEmail(), entry.getTenantId(), entry.getAction(), entry.getTargetType(),
                entry.getTargetId(), entry.getDetails(), entry.getIp());
    }
}
