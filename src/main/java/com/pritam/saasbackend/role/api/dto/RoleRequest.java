package com.pritam.saasbackend.role.api.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Set;

/** Create or replace a role. Upper-case names only, so "Tenant_Admin" cannot imitate a system role. */
public record RoleRequest(
        @NotNull @Pattern(regexp = "[A-Z][A-Z0-9_]{2,99}",
                message = "must be 3 to 100 characters: upper-case letters, digits and underscores") String name,
        @Size(max = 255) String description,
        @NotNull @Size(max = 100) Set<@NotNull @Size(max = 100) String> permissions
) {
}
