package com.pritam.saasbackend.security.platform.api.dto;

/** {@code expiresIn} is the access-token lifetime in seconds. */
public record PlatformLoginResponse(
        String accessToken,
        String tokenType,
        long expiresIn
) {

    public static PlatformLoginResponse bearer(String accessToken, long expiresIn) {
        return new PlatformLoginResponse(accessToken, "Bearer", expiresIn);
    }
}
