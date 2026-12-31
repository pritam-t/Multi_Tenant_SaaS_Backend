package com.pritam.saasbackend.tenantuser.api.dto;

import com.pritam.saasbackend.tenantuser.domain.TenantUser;
import com.pritam.saasbackend.tenantuser.domain.TenantUserStatus;

import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

public record UserResponse(
        UUID id,
        String email,
        String displayName,
        TenantUserStatus status,
        List<RoleSummary> roles,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {

    public static UserResponse of(TenantUser user) {
        return new UserResponse(user.getId(), user.getEmail(), user.getDisplayName(), user.getStatus(),
                user.getRoles().stream()
                        .map(role -> new RoleSummary(role.getId(), role.getName()))
                        .sorted(Comparator.comparing(RoleSummary::name))
                        .toList(),
                user.getCreatedAt(), user.getUpdatedAt());
    }
}
