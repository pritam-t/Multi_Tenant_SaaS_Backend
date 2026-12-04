package com.pritam.saasbackend.platformuser.application;

import com.pritam.saasbackend.platformuser.domain.PlatformRole;
import com.pritam.saasbackend.platformuser.domain.PlatformUser;
import com.pritam.saasbackend.platformuser.domain.PlatformUserStatus;
import com.pritam.saasbackend.platformuser.persistence.PlatformUserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.UUID;

@Service
public class PlatformUserService {

    private final PlatformUserRepository platformUserRepository;
    private final PasswordEncoder passwordEncoder;

    public PlatformUserService(
            PlatformUserRepository platformUserRepository,
            PasswordEncoder passwordEncoder
    ) {
        this.platformUserRepository = platformUserRepository;
        this.passwordEncoder = passwordEncoder;
    }

    /** Emails are stored trimmed and lower-cased; uniqueness ignores case (V5 index). */
    public static String normalizeEmail(String email) {
        return email == null ? null : email.strip().toLowerCase(Locale.ROOT);
    }

    @Transactional
    public PlatformUser createUser(
            String rawEmail,
            String rawPassword
    ) {
        String email = normalizeEmail(rawEmail);

        if (platformUserRepository.existsByEmailIgnoringCase(email)) {
            throw new IllegalArgumentException(
                    "Platform user already exists: " + email
            );
        }

        UUID id = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now();

        String passwordHash =
                passwordEncoder.encode(rawPassword);

        PlatformUser user = new PlatformUser(
                id,
                email,
                passwordHash,
                PlatformUserStatus.ACTIVE,
                PlatformRole.SUPER_ADMIN,
                now,
                now
        );

        return platformUserRepository.save(user);
    }
}