package com.pritam.saasbackend.security.tenant.api.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** No password policy here, as in the platform login: a wrong password is simply wrong credentials. */
public record TenantLoginRequest(
        @NotBlank @Email @Size(max = 255) String email,
        @NotBlank @Size(max = 128) String password
) {

    @Override
    public String toString() {
        return "TenantLoginRequest[email=" + email + ", password=***]";
    }
}
