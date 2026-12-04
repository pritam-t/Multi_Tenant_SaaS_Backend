package com.pritam.saasbackend.platformuser.persistence;

import com.pritam.saasbackend.platformuser.domain.PlatformRole;
import com.pritam.saasbackend.platformuser.domain.PlatformUser;
import com.pritam.saasbackend.platformuser.domain.PlatformUserStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import com.pritam.saasbackend.support.IntegrationTest;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@IntegrationTest
class PlatformUserRepositoryIntegrationTest {

    @Autowired
    private PlatformUserRepository platformUserRepository;

    @Test
    void shouldSaveAndFindPlatformUser() {

        UUID id = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now();
        String email = "repo-test-" + UUID.randomUUID() + "@example.com";


        PlatformUser user = new PlatformUser(
                id,
                email,
                "temporary-hash",
                PlatformUserStatus.ACTIVE,
                PlatformRole.SUPER_ADMIN,
                now,
                now
        );

        platformUserRepository.save(user);

        PlatformUser saved =
                platformUserRepository.findById(id)
                        .orElseThrow();

        assertThat(saved.getId()).isEqualTo(id);
        assertThat(saved.getEmail())
                .isEqualTo(email);
        assertThat(saved.getPasswordHash())
                .isEqualTo("temporary-hash");
        assertThat(saved.getStatus())
                .isEqualTo(PlatformUserStatus.ACTIVE);
        assertThat(saved.getPlatformRole())
                .isEqualTo(PlatformRole.SUPER_ADMIN);

    }

    @Test
    void shouldFindByEmailIgnoringCase() {

        UUID id = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now();
        String email = "lookup-" + id + "@example.com";

        platformUserRepository.save(new PlatformUser(
                id, email, "temporary-hash", PlatformUserStatus.ACTIVE, PlatformRole.SUPER_ADMIN, now, now));

        assertThat(platformUserRepository.findByEmailIgnoringCase(email.toUpperCase()))
                .get()
                .extracting(PlatformUser::getId)
                .isEqualTo(id);
        assertThat(platformUserRepository.existsByEmailIgnoringCase(email.toUpperCase())).isTrue();
        assertThat(platformUserRepository.findByEmailIgnoringCase("missing-" + email)).isEmpty();
    }
}
