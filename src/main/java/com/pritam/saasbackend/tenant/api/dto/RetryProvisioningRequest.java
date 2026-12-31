package com.pritam.saasbackend.tenant.api.dto;

import com.pritam.saasbackend.common.validation.ValidPassword;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** The admin credentials are asked for again, because a failed attempt never stores them. */
public record RetryProvisioningRequest(
        @NotBlank @Email @Size(max = 255) String adminEmail,
        @NotNull @ValidPassword String initialPassword
) {

    @Override
    public String toString() {
        return "RetryProvisioningRequest[adminEmail=" + adminEmail + ", initialPassword=***]";
    }
}
