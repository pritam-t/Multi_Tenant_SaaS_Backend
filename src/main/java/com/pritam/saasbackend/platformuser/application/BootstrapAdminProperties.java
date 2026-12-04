package com.pritam.saasbackend.platformuser.application;

import com.pritam.saasbackend.common.validation.ValidPassword;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * First SUPER_ADMIN credentials from {@code BOOTSTRAP_ADMIN_EMAIL} / {@code BOOTSTRAP_ADMIN_PASSWORD}
 * (spec 17, Q10). Both are optional. The constraints are checked by {@link PlatformAdminBootstrap}
 * only when it actually creates the admin, so stale values left set after the first boot never
 * block startup. Unset them after the first successful boot.
 */
@ConfigurationProperties(prefix = "bootstrap.admin")
public record BootstrapAdminProperties(
        @NotBlank(message = "BOOTSTRAP_ADMIN_EMAIL must be set")
        @Email(message = "BOOTSTRAP_ADMIN_EMAIL must be a valid email address")
        @Size(max = 255, message = "BOOTSTRAP_ADMIN_EMAIL must be at most 255 characters")
        String email,

        @NotBlank(message = "BOOTSTRAP_ADMIN_PASSWORD must be set")
        @ValidPassword(message = "BOOTSTRAP_ADMIN_PASSWORD must be at least 10 characters and at most 72 bytes")
        String password
) {

    public boolean isAnySet() {
        return hasText(email) || hasText(password);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    // Never print the password, even in debug output or a failure report.
    @Override
    public String toString() {
        return "BootstrapAdminProperties[email=" + email + ", password=" + (hasText(password) ? "***" : "<unset>") + "]";
    }
}
