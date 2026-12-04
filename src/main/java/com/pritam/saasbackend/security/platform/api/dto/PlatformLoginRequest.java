package com.pritam.saasbackend.security.platform.api.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Platform login. No {@code @ValidPassword} here: login must not reveal the password
 * policy, and an over-long password is simply wrong credentials. The size limits only
 * bound the work done for one request.
 */
public record PlatformLoginRequest(
        @NotBlank @Email @Size(max = 255) String email,
        @NotBlank @Size(max = 128) String password
) {

    // Keep the password out of logs and exception messages.
    @Override
    public String toString() {
        return "PlatformLoginRequest[email=" + email + ", password=***]";
    }
}
