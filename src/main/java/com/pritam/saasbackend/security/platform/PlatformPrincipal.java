package com.pritam.saasbackend.security.platform;

import java.util.UUID;

/** The authenticated platform user, as stored in the SecurityContext. */
public record PlatformPrincipal(
        UUID userId,
        String email
) {
}
