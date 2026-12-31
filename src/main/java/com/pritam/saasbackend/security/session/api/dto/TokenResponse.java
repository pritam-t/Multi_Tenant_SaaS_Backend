package com.pritam.saasbackend.security.session.api.dto;

/** Returned by both logins and by refresh. {@code expiresIn} and {@code refreshExpiresIn} are seconds. */
public record TokenResponse(
        String accessToken,
        String tokenType,
        long expiresIn,
        String refreshToken,
        long refreshExpiresIn
) {

    // Both tokens are credentials: keep them out of logs.
    @Override
    public String toString() {
        return "TokenResponse[***]";
    }
}
