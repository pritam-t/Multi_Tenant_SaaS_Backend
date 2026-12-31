package com.pritam.saasbackend.role.api.dto;

import com.pritam.saasbackend.role.domain.Role;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record RoleResponse(
        UUID id,
        String name,
        String description,
        boolean systemRole,
        List<String> permissions,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {

    public static RoleResponse of(Role role) {
        return new RoleResponse(role.getId(), role.getName(), role.getDescription(), role.isSystemRole(),
                role.getPermissions().stream().sorted().toList(), role.getCreatedAt(), role.getUpdatedAt());
    }
}
