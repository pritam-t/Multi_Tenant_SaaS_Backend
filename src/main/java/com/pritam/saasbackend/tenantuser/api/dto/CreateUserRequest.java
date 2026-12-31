package com.pritam.saasbackend.tenantuser.api.dto;

import com.pritam.saasbackend.common.validation.ValidPassword;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** No roles here: a new user is a TENANT_USER, and giving more needs ROLE_ASSIGN. */
public record CreateUserRequest(
        @NotBlank @Email @Size(max = 255) String email,
        @Size(max = 100) String displayName,
        @NotNull @ValidPassword String password
) {

    @Override
    public String toString() {
        return "CreateUserRequest[email=" + email + ", password=***]";
    }
}
