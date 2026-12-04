package com.pritam.saasbackend.platformuser.application;

import com.pritam.saasbackend.audit.application.AuditEvent;
import com.pritam.saasbackend.audit.application.AuditService;
import com.pritam.saasbackend.audit.domain.ActorType;
import com.pritam.saasbackend.audit.domain.AuditAction;
import com.pritam.saasbackend.platformuser.domain.PlatformUser;
import com.pritam.saasbackend.platformuser.persistence.PlatformUserRepository;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Comparator;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Creates the first platform SUPER_ADMIN at startup from environment variables
 * (spec 17, Q10), and only while {@code public.platform_users} has no rows at all.
 * <p>
 * Rejected alternatives: a Flyway seed (a password hash in the repo, same admin in every
 * environment) and a public setup endpoint (whoever reaches it first owns the platform).
 * <p>
 * Invalid bootstrap values fail startup loudly instead of leaving a platform nobody can
 * log in to. The password is validated with the shared {@code @ValidPassword} policy,
 * hashed by {@link PlatformUserService} (BCrypt), and never logged.
 * <p>
 * Single-instance assumption: two instances booting at the same moment on an empty table
 * would both try; the unique {@code lower(email)} index lets only one of them succeed.
 */
@Component
@EnableConfigurationProperties(BootstrapAdminProperties.class)
public class PlatformAdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(PlatformAdminBootstrap.class);

    public enum Outcome {
        CREATED,
        SKIPPED_NOT_CONFIGURED,
        SKIPPED_USERS_EXIST
    }

    private final BootstrapAdminProperties properties;
    private final PlatformUserRepository platformUserRepository;
    private final PlatformUserService platformUserService;
    private final AuditService auditService;
    private final Validator validator;
    private final TransactionTemplate transactionTemplate;

    public PlatformAdminBootstrap(
            BootstrapAdminProperties properties,
            PlatformUserRepository platformUserRepository,
            PlatformUserService platformUserService,
            AuditService auditService,
            Validator validator,
            TransactionTemplate transactionTemplate
    ) {
        this.properties = properties;
        this.platformUserRepository = platformUserRepository;
        this.platformUserService = platformUserService;
        this.auditService = auditService;
        this.validator = validator;
        this.transactionTemplate = transactionTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
        bootstrap();
    }

    /** The user and its audit entry commit together, or not at all. */
    public Outcome bootstrap() {
        return transactionTemplate.execute(status -> bootstrapInTransaction());
    }

    private Outcome bootstrapInTransaction() {
        if (platformUserRepository.count() > 0) {
            if (properties.isAnySet()) {
                log.warn("BOOTSTRAP_ADMIN_EMAIL / BOOTSTRAP_ADMIN_PASSWORD are set but platform users already exist;"
                        + " they are ignored. Unset them.");
            }
            return Outcome.SKIPPED_USERS_EXIST;
        }

        if (!properties.isAnySet()) {
            log.warn("No platform users exist and BOOTSTRAP_ADMIN_EMAIL / BOOTSTRAP_ADMIN_PASSWORD are not set:"
                    + " nobody can log in to /platform/**.");
            return Outcome.SKIPPED_NOT_CONFIGURED;
        }

        requireValid();

        PlatformUser admin = platformUserService.createUser(properties.email(), properties.password());

        auditService.record(new AuditEvent(
                ActorType.SYSTEM, null, null, null,
                AuditAction.PLATFORM_USER_CREATED,
                "PLATFORM_USER", admin.getId().toString(),
                Map.of("source", "ENV_BOOTSTRAP", "platformRole", admin.getPlatformRole().name()),
                null));

        log.info("Created the first platform SUPER_ADMIN {} ({}). Unset BOOTSTRAP_ADMIN_EMAIL and"
                + " BOOTSTRAP_ADMIN_PASSWORD now.", admin.getEmail(), admin.getId());
        return Outcome.CREATED;
    }

    // Messages come from the constraint annotations and never contain the rejected value.
    private void requireValid() {
        var violations = validator.validate(properties);
        if (!violations.isEmpty()) {
            String problems = violations.stream()
                    .map(ConstraintViolation::getMessage)
                    .sorted(Comparator.naturalOrder())
                    .collect(Collectors.joining("; "));
            throw new IllegalStateException("Cannot bootstrap the first platform admin: " + problems);
        }
    }
}
