package com.pritam.saasbackend.platformuser.application;

import com.pritam.saasbackend.platformuser.domain.PlatformRole;
import com.pritam.saasbackend.platformuser.domain.PlatformUser;
import com.pritam.saasbackend.platformuser.domain.PlatformUserStatus;
import com.pritam.saasbackend.platformuser.persistence.PlatformUserRepository;
import com.pritam.saasbackend.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@IntegrationTest
class PlatformUserServiceIntegrationTest {

    @Autowired
    private PlatformUserService platformUserService;

    @Autowired
    private PlatformUserRepository platformUserRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void shouldHashPasswordBeforeSaving() {

        String email =
                "bcrypt-test-" + UUID.randomUUID() + "@example.com";
        String rawPassword = "my-password";

        PlatformUser user =
                platformUserService.createUser(
                        email,
                        rawPassword
                );

        assertThat(user.getPasswordHash())
                .isNotEqualTo(rawPassword);

        assertThat(
                passwordEncoder.matches(
                        rawPassword,
                        user.getPasswordHash()
                )
        ).isTrue();

        assertThat(
                platformUserRepository.findById(user.getId())
        ).isPresent();
    }

    @Test
    void shouldCreateActiveSuperAdminWithNormalisedEmail() {

        String local = "Mixed-" + UUID.randomUUID();

        PlatformUser user = platformUserService.createUser("  " + local + "@Example.COM ", "my-password");

        assertThat(user.getEmail()).isEqualTo(local.toLowerCase() + "@example.com");
        assertThat(user.getStatus()).isEqualTo(PlatformUserStatus.ACTIVE);
        assertThat(user.getPlatformRole()).isEqualTo(PlatformRole.SUPER_ADMIN);
    }

    @Test
    void shouldRejectEmailThatDiffersOnlyByCase() {

        String local = "dup-" + UUID.randomUUID();
        platformUserService.createUser(local + "@example.com", "my-password");

        assertThatThrownBy(() -> platformUserService.createUser(local.toUpperCase() + "@EXAMPLE.COM", "my-password"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
