package com.pritam.saasbackend.security.platform;

import com.pritam.saasbackend.platformuser.application.PlatformUserService;
import com.pritam.saasbackend.platformuser.domain.PlatformRole;
import com.pritam.saasbackend.platformuser.domain.PlatformUser;
import com.pritam.saasbackend.platformuser.domain.PlatformUserStatus;
import com.pritam.saasbackend.platformuser.persistence.PlatformUserRepository;
import com.pritam.saasbackend.security.jwt.AccessTokenClaims;
import com.pritam.saasbackend.security.jwt.JwtService;
import com.pritam.saasbackend.security.jwt.TokenType;
import com.pritam.saasbackend.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.pritam.saasbackend.support.web.ApiErrorAssertions.assertErrorBody;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * POST /platform/auth/login through the real filter chain. Failures must be
 * indistinguishable to the client (no user enumeration) but distinct in the audit log.
 */
@IntegrationTest
class PlatformAuthIntegrationTest {

    private static final String LOGIN = "/platform/auth/login";
    private static final String PASSWORD = "correct-horse-battery";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PlatformUserService platformUserService;

    @Autowired
    private PlatformUserRepository platformUserRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void superAdminLogsInAndGetsPlatformToken() throws Exception {
        PlatformUser admin = superAdmin();

        MvcResult result = login(admin.getEmail(), PASSWORD)
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andExpect(content().string(not(containsString(admin.getPasswordHash()))))
                .andReturn();

        String accessToken = jsonMapper.readTree(result.getResponse().getContentAsString())
                .get("accessToken").asString();
        AccessTokenClaims claims = jwtService.verifyPlatformAccessToken(accessToken);
        assertThat(claims.userId()).isEqualTo(admin.getId());
        assertThat(claims.type()).isEqualTo(TokenType.PLATFORM);

        Map<String, Object> audit = singleAuditRow("PLATFORM_LOGIN_SUCCESS", admin.getEmail());
        assertThat(audit.get("actor_type")).isEqualTo("PLATFORM_USER");
        assertThat(audit.get("actor_id")).isEqualTo(admin.getId());
        assertThat(audit.get("tenant_id")).isNull();
    }

    @Test
    void emailIsCaseInsensitive() throws Exception {
        PlatformUser admin = superAdmin();

        login(admin.getEmail().toUpperCase(), PASSWORD)
                .andExpect(status().isOk());
    }

    @Test
    void wrongPasswordIsRejectedAndAudited() throws Exception {
        PlatformUser admin = superAdmin();

        assertInvalidCredentials(login(admin.getEmail(), "wrong-password-123"));

        Map<String, Object> audit = singleAuditRow("PLATFORM_LOGIN_FAILURE", admin.getEmail());
        assertThat(audit.get("actor_id")).isEqualTo(admin.getId());
        assertThat(audit.get("details").toString()).contains("BAD_PASSWORD");
    }

    @Test
    void unknownEmailGetsTheSameResponseAndIsAudited() throws Exception {
        String email = "nobody-" + UUID.randomUUID() + "@example.com";

        assertInvalidCredentials(login(email, PASSWORD));

        Map<String, Object> audit = singleAuditRow("PLATFORM_LOGIN_FAILURE", email);
        assertThat(audit.get("actor_type")).isEqualTo("PLATFORM_USER");
        assertThat(audit.get("actor_id")).isNull();
        assertThat(audit.get("details").toString()).contains("UNKNOWN_EMAIL");
    }

    @Test
    void disabledUserWithCorrectPasswordGetsTheSameResponse() throws Exception {
        PlatformUser disabled = platformUser(PlatformUserStatus.DISABLED);

        assertInvalidCredentials(login(disabled.getEmail(), PASSWORD));

        Map<String, Object> audit = singleAuditRow("PLATFORM_LOGIN_FAILURE", disabled.getEmail());
        assertThat(audit.get("details").toString()).contains("DISABLED");
    }

    @Test
    void passwordLongerThanBcryptLimitIsInvalidCredentialsNotServerError() throws Exception {
        PlatformUser admin = superAdmin();

        // 100 bytes: BCrypt only reads 72, so a prefix match must not log anyone in.
        assertInvalidCredentials(login(admin.getEmail(), PASSWORD + "x".repeat(100 - PASSWORD.length())));
    }

    @Test
    void blankFieldsAreValidationErrors() throws Exception {
        assertErrorBody(login(" ", ""), 400, "VALIDATION_FAILED", LOGIN);
    }

    @Test
    void malformedEmailIsValidationError() throws Exception {
        assertErrorBody(login("not-an-email", PASSWORD), 400, "VALIDATION_FAILED", LOGIN);
    }

    @Test
    void oldLoginEndpointIsGone() throws Exception {
        PlatformUser admin = superAdmin();

        assertErrorBody(mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(admin.getEmail(), PASSWORD))),
                401, "AUTHENTICATION_REQUIRED", "/api/v1/auth/login");
    }

    private void assertInvalidCredentials(ResultActions result) throws Exception {
        assertErrorBody(result, 401, "INVALID_CREDENTIALS", LOGIN)
                .andExpect(jsonPath("$.message").value("Invalid email or password"))
                .andExpect(jsonPath("$.fieldErrors").isEmpty());
    }

    private ResultActions login(String email, String password) throws Exception {
        return mockMvc.perform(post(LOGIN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(email, password)));
    }

    private String body(String email, String password) {
        return jsonMapper.writeValueAsString(Map.of("email", email, "password", password));
    }

    private PlatformUser superAdmin() {
        return platformUserService.createUser("admin-" + UUID.randomUUID() + "@example.com", PASSWORD);
    }

    private PlatformUser platformUser(PlatformUserStatus status) {
        OffsetDateTime now = OffsetDateTime.now();
        return platformUserRepository.save(new PlatformUser(
                UUID.randomUUID(),
                "user-" + UUID.randomUUID() + "@example.com",
                passwordEncoder.encode(PASSWORD),
                status,
                PlatformRole.SUPER_ADMIN,
                now,
                now));
    }

    private Map<String, Object> singleAuditRow(String action, String email) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT actor_type, actor_id, actor_email, tenant_id, details::text AS details
                FROM public.audit_log
                WHERE action = ? AND actor_email = ?
                """, action, email);
        assertThat(rows).hasSize(1);
        return rows.getFirst();
    }
}
