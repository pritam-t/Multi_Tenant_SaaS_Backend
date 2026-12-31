package com.pritam.saasbackend.tenantuser.api.dto;

import com.pritam.saasbackend.tenantuser.domain.TenantUser;

import java.util.List;
import java.util.UUID;

/** The caller's own account, with the permissions a client needs to decide what to show. */
public record ProfileResponse(
        UUID id,
        String email,
        String displayName,
        List<String> roles,
        List<String> permissions
) {

    public static ProfileResponse of(TenantUser user) {
        return new ProfileResponse(user.getId(), user.getEmail(), user.getDisplayName(),
                user.getRoles().stream().map(role -> role.getName()).sorted().toList(),
                List.copyOf(user.permissions()));
    }
}
