package com.pritam.saasbackend.tenant.api.dto;

import com.pritam.saasbackend.common.validation.ValidPassword;
import com.pritam.saasbackend.common.validation.ValidSlug;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateTenantRequest(
        @NotBlank @Size(max = 100) String name,
        @NotNull @ValidSlug String slug,
        @NotBlank @Email @Size(max = 255) String adminEmail,
        @NotNull @ValidPassword String initialPassword
) {

    @Override
    public String toString() {
        return "CreateTenantRequest[name=" + name + ", slug=" + slug + ", adminEmail=" + adminEmail
                + ", initialPassword=***]";
    }
}
