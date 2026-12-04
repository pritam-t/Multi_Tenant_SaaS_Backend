package com.pritam.saasbackend.platformuser.application;

import com.pritam.saasbackend.audit.application.AuditService;
import com.pritam.saasbackend.platformuser.application.PlatformAdminBootstrap.Outcome;
import com.pritam.saasbackend.platformuser.domain.PlatformRole;
import com.pritam.saasbackend.platformuser.domain.PlatformUser;
import com.pritam.saasbackend.platformuser.domain.PlatformUserStatus;
import com.pritam.saasbackend.platformuser.persistence.PlatformUserRepository;
import com.pritam.saasbackend.support.IntegrationTest;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Q10: the first SUPER_ADMIN comes from BOOTSTRAP_ADMIN_EMAIL / BOOTSTRAP_ADMIN_PASSWORD,
 * only while public.platform_users is empty.
 * <p>
 * The container is shared, so other tests' users exist. Each test runs in a transaction
 * that empties the table first and is rolled back afterwards, so nothing leaks either way.
 */
@IntegrationTest
@Transactional
@ExtendWith(OutputCaptureExtension.class)
class PlatformAdminBootstrapIntegrationTest {

    private static final String PASSWORD = "first-admin-Pa55word";

    @Autowired
    private PlatformUserRepository platformUserRepository;

    @Autowired
    private PlatformUserService platformUserService;

    @Autowired
    private AuditService auditService;

    @Autowired
    private Validator validator;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void startFromAnEmptyPlatformUserTable() {
        jdbcTemplate.update("DELETE FROM public.platform_users");
    }

    @Test
    void createsFirstSuperAdminFromEnvironmentAndAuditsItAsSystem(CapturedOutput output) {
        String email = "Root-" + UUID.randomUUID() + "@Example.com";

        Outcome outcome = bootstrap(email, PASSWORD).bootstrap();

        assertThat(outcome).isEqualTo(Outcome.CREATED);
        PlatformUser admin = platformUserRepository.findByEmailIgnoringCase(email).orElseThrow();
        assertThat(admin.getEmail()).isEqualTo(email.toLowerCase());
        assertThat(admin.getStatus()).isEqualTo(PlatformUserStatus.ACTIVE);
        assertThat(admin.getPlatformRole()).isEqualTo(PlatformRole.SUPER_ADMIN);
        assertThat(admin.getPasswordHash()).isNotEqualTo(PASSWORD).startsWith("$2");
        assertThat(passwordEncoder.matches(PASSWORD, admin.getPasswordHash())).isTrue();

        List<Map<String, Object>> audit = jdbcTemplate.queryForList("""
                SELECT actor_type, actor_id, actor_email, target_type, details::text AS details
                FROM public.audit_log
                WHERE action = 'PLATFORM_USER_CREATED' AND target_id = ?
                """, admin.getId().toString());
        assertThat(audit).hasSize(1);
        assertThat(audit.getFirst().get("actor_type")).isEqualTo("SYSTEM");
        assertThat(audit.getFirst().get("actor_id")).isNull();
        assertThat(audit.getFirst().get("actor_email")).isNull();
        assertThat(audit.getFirst().get("target_type")).isEqualTo("PLATFORM_USER");
        assertThat(audit.getFirst().get("details").toString()).contains("ENV_BOOTSTRAP");

        assertThat(output).doesNotContain(PASSWORD);
    }

    @Test
    void doesNothingWhenAPlatformUserAlreadyExists(CapturedOutput output) {
        platformUserService.createUser("existing-" + UUID.randomUUID() + "@example.com", PASSWORD);
        String email = "late-" + UUID.randomUUID() + "@example.com";

        Outcome outcome = bootstrap(email, PASSWORD).bootstrap();

        assertThat(outcome).isEqualTo(Outcome.SKIPPED_USERS_EXIST);
        assertThat(platformUserRepository.count()).isEqualTo(1);
        assertThat(platformUserRepository.findByEmailIgnoringCase(email)).isEmpty();
        assertThat(output).contains("BOOTSTRAP_ADMIN_EMAIL").doesNotContain(PASSWORD);
    }

    @Test
    void existingDisabledUserAlsoBlocksBootstrap() {
        // "No users" means no rows at all, not "no active admin".
        PlatformUser user = platformUserService.createUser("only-" + UUID.randomUUID() + "@example.com", PASSWORD);
        jdbcTemplate.update("UPDATE public.platform_users SET status = 'DISABLED' WHERE id = ?", user.getId());

        assertThat(bootstrap("new-" + UUID.randomUUID() + "@example.com", PASSWORD).bootstrap())
                .isEqualTo(Outcome.SKIPPED_USERS_EXIST);
    }

    @Test
    void doesNothingWhenNotConfigured() {
        assertThat(bootstrap("", "").bootstrap()).isEqualTo(Outcome.SKIPPED_NOT_CONFIGURED);
        assertThat(bootstrap(null, null).bootstrap()).isEqualTo(Outcome.SKIPPED_NOT_CONFIGURED);
        assertThat(platformUserRepository.count()).isZero();
    }

    @Test
    void rejectsPasswordThatFailsThePolicyWithoutLoggingIt(CapturedOutput output) {
        String weak = "short-pw";

        assertThatThrownBy(() -> bootstrap("weak-" + UUID.randomUUID() + "@example.com", weak).bootstrap())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("BOOTSTRAP_ADMIN_PASSWORD")
                .hasMessageNotContaining(weak);

        assertThat(platformUserRepository.count()).isZero();
        assertThat(output).doesNotContain(weak);
    }

    @Test
    void rejectsPasswordLongerThan72Bytes() {
        assertThatThrownBy(() -> bootstrap("long-" + UUID.randomUUID() + "@example.com", "x".repeat(73)).bootstrap())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("BOOTSTRAP_ADMIN_PASSWORD");
    }

    @Test
    void rejectsInvalidEmail() {
        assertThatThrownBy(() -> bootstrap("not-an-email", PASSWORD).bootstrap())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("BOOTSTRAP_ADMIN_EMAIL");
        assertThat(platformUserRepository.count()).isZero();
    }

    @Test
    void rejectsHalfConfiguration() {
        assertThatThrownBy(() -> bootstrap("half-" + UUID.randomUUID() + "@example.com", "").bootstrap())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("BOOTSTRAP_ADMIN_PASSWORD");
        assertThatThrownBy(() -> bootstrap("", PASSWORD).bootstrap())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("BOOTSTRAP_ADMIN_EMAIL");
    }

    @Test
    void propertiesNeverPrintThePassword() {
        assertThat(new BootstrapAdminProperties("a@example.com", PASSWORD).toString())
                .doesNotContain(PASSWORD)
                .contains("a@example.com");
    }

    private PlatformAdminBootstrap bootstrap(String email, String password) {
        return new PlatformAdminBootstrap(
                new BootstrapAdminProperties(email, password),
                platformUserRepository,
                platformUserService,
                auditService,
                validator,
                transactionTemplate);
    }
}
