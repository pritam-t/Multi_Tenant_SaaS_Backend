package com.pritam.saasbackend.security.tenant;

import com.pritam.saasbackend.security.jwt.JwtProperties;
import com.pritam.saasbackend.security.jwt.JwtService;
import com.pritam.saasbackend.support.IntegrationTest;
import com.pritam.saasbackend.support.TestApi;
import com.pritam.saasbackend.support.TestApi.TestTenant;
import com.pritam.saasbackend.support.web.ApiErrorAssertions;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.pritam.saasbackend.support.TestApi.PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.PATCH;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Tenant login, token checks, suspension and sessions through the real {@code /t/**} chain. */
@IntegrationTest
class TenantAuthIntegrationTest {

    private static final String ME = "/t/me";

    @Autowired
    private TestApi api;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private JwtProperties jwtProperties;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private TestTenant tenant;
    private UUID adminId;

    @BeforeEach
    void createTenant() throws Exception {
        tenant = api.createTenant();
        adminId = jdbcTemplate.queryForObject("SELECT id FROM " + tenant.schema() + ".users", UUID.class);
    }

    // ---- login ----

    @Test
    void firstAdminLogsInAndSeesTheOwnProfile() throws Exception {
        JsonNode tokens = login();

        assertThat(jwtService.verifyTenantAccessToken(access(tokens)).tenantId()).isEqualTo(tenant.id());
        me(access(tokens)).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(tenant.adminEmail()))
                .andExpect(jsonPath("$.roles[0]").value("TENANT_ADMIN"))
                .andExpect(jsonPath("$.permissions.length()").value(8));
        assertThat(audit()).contains("TENANT_USER_LOGIN_SUCCESS");
    }

    @Test
    void credentialsOfOneTenantDoNotWorkInAnother() throws Exception {
        TestTenant other = api.createTenant();

        assertError(api.login(other.slug(), tenant.adminEmail(), PASSWORD),
                401, "INVALID_CREDENTIALS", loginPath(other.slug()));
    }

    @Test
    void unknownTenantUnknownEmailAndWrongPasswordLookTheSame() throws Exception {
        assertError(api.login("no-such-tenant", tenant.adminEmail(), PASSWORD),
                401, "INVALID_CREDENTIALS", loginPath("no-such-tenant"));
        assertError(api.login(tenant.slug(), "nobody@example.com", PASSWORD),
                401, "INVALID_CREDENTIALS", loginPath(tenant.slug()));
        assertError(api.login(tenant.slug(), tenant.adminEmail(), "wrong-password"),
                401, "INVALID_CREDENTIALS", loginPath(tenant.slug()));

        assertThat(jdbcTemplate.queryForList("""
                SELECT details->>'reason' FROM public.audit_log
                WHERE tenant_id = ? AND action = 'TENANT_USER_LOGIN_FAILURE' ORDER BY created_at
                """, String.class, tenant.id())).containsExactly("UNKNOWN_EMAIL", "BAD_PASSWORD");
    }

    @Test
    void anOldTokenInTheHeaderDoesNotDisturbLogin() throws Exception {
        mockMvc.perform(post(loginPath(tenant.slug())).header("Authorization", "Bearer garbage")
                        .contentType("application/json")
                        .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(tenant.adminEmail(), PASSWORD)))
                .andExpect(status().isOk());
    }

    // ---- token checks ----

    @Test
    void platformTokenIsRejectedOnTenantEndpoints() throws Exception {
        assertError(me(api.platformToken()), 401, "INVALID_TOKEN", ME);
    }

    @Test
    void missingTamperedAndExpiredTokensAreRejected() throws Exception {
        String valid = access(login());
        String[] parts = valid.split("\\.");
        String otherPayload = jwtService.issueTenantAccessToken(UUID.randomUUID(), tenant.id()).split("\\.")[1];

        assertError(me(null), 401, "AUTHENTICATION_REQUIRED", ME);
        assertError(me(parts[0] + "." + otherPayload + "." + parts[2]), 401, "INVALID_TOKEN", ME);
        assertError(me(parts[0] + "." + parts[1] + "."), 401, "INVALID_TOKEN", ME);
        assertError(me(forge(JwtService.TENANT_AUDIENCE, Instant.now().minus(Duration.ofHours(1)))),
                401, "INVALID_TOKEN", ME);
    }

    @Test
    void wrongAudienceIsRejectedEvenWithTheRightKey() throws Exception {
        assertError(me(forge(JwtService.PLATFORM_AUDIENCE, Instant.now())), 401, "INVALID_TOKEN", ME);
        me(forge(JwtService.TENANT_AUDIENCE, Instant.now())).andExpect(status().isOk());
    }

    @Test
    void tokenForAnUnknownTenantIsRejected() throws Exception {
        assertError(me(jwtService.issueTenantAccessToken(adminId, UUID.randomUUID())), 401, "INVALID_TOKEN", ME);
    }

    // ---- tenant status ----

    @Test
    void suspensionBlocksLoginRequestsAndRefreshAtOnceAndActivationRestoresThem() throws Exception {
        JsonNode tokens = login();
        me(access(tokens)).andExpect(status().isOk());

        setStatus("SUSPENDED");
        assertError(me(access(tokens)), 403, "TENANT_SUSPENDED", ME);
        assertError(refresh(tokens), 403, "TENANT_SUSPENDED", "/auth/refresh");
        assertError(api.login(tenant.slug(), tenant.adminEmail(), PASSWORD),
                403, "TENANT_SUSPENDED", loginPath(tenant.slug()));

        setStatus("ACTIVE");
        me(access(tokens)).andExpect(status().isOk());
        refresh(tokens).andExpect(status().isOk());
    }

    @Test
    void tenantWithAFailedMigrationIsUnavailable() throws Exception {
        jdbcTemplate.update("UPDATE public.tenants SET status = 'MIGRATION_FAILED' WHERE id = ?", tenant.id());

        assertError(me(jwtService.issueTenantAccessToken(adminId, tenant.id())), 503, "TENANT_UNAVAILABLE", ME);
        assertError(api.login(tenant.slug(), tenant.adminEmail(), PASSWORD),
                503, "TENANT_UNAVAILABLE", loginPath(tenant.slug()));
    }

    // ---- sessions ----

    @Test
    void refreshWorksAndReuseEndsTheLoginAtOnce() throws Exception {
        JsonNode first = login();
        JsonNode second = api.json(refresh(first).andExpect(status().isOk()));
        me(access(second)).andExpect(status().isOk());

        assertError(refresh(first), 401, "INVALID_REFRESH_TOKEN", "/auth/refresh");

        assertError(refresh(second), 401, "INVALID_REFRESH_TOKEN", "/auth/refresh");
        assertError(me(access(second)), 401, "INVALID_TOKEN", ME);
        assertThat(audit()).contains("TOKEN_REFRESH_REUSE_DETECTED");
        me(access(login())).andExpect(status().isOk());
    }

    @Test
    void disabledUserCannotLogInOrRefresh() throws Exception {
        JsonNode tokens = login();
        jdbcTemplate.update("UPDATE " + tenant.schema() + ".users SET status = 'DISABLED'");

        assertError(refresh(tokens), 401, "INVALID_REFRESH_TOKEN", "/auth/refresh");
        assertError(api.login(tenant.slug(), tenant.adminEmail(), PASSWORD),
                401, "INVALID_CREDENTIALS", loginPath(tenant.slug()));
    }

    @Test
    void logoutEndsTheLogin() throws Exception {
        JsonNode tokens = login();

        api.call(POST, "/t/auth/logout", access(tokens), Map.of("refreshToken", refreshToken(tokens)))
                .andExpect(status().isNoContent());

        assertError(refresh(tokens), 401, "INVALID_REFRESH_TOKEN", "/auth/refresh");
        assertThat(audit()).contains("LOGOUT");
    }

    // ---- own profile ----

    @Test
    void changingThePasswordEndsEveryLogin() throws Exception {
        JsonNode laptop = login();
        JsonNode phone = login();
        me(access(phone)).andExpect(status().isOk());
        String newPassword = "a-brand-new-password";

        api.call(PUT, ME + "/password", access(laptop),
                        Map.of("currentPassword", PASSWORD, "newPassword", newPassword))
                .andExpect(status().isNoContent());

        for (JsonNode old : List.of(laptop, phone)) {
            assertError(me(access(old)), 401, "INVALID_TOKEN", ME);
            assertError(refresh(old), 401, "INVALID_REFRESH_TOKEN", "/auth/refresh");
        }
        api.login(tenant.slug(), tenant.adminEmail(), PASSWORD).andExpect(status().isUnauthorized());
        JsonNode fresh = api.json(api.login(tenant.slug(), tenant.adminEmail(), newPassword));
        me(access(fresh)).andExpect(status().isOk());
        assertThat(audit()).contains("PASSWORD_CHANGED");
    }

    @Test
    void changingThePasswordNeedsTheCurrentOneAndAStrongNewOne() throws Exception {
        String token = access(login());

        assertError(api.call(PUT, ME + "/password", token,
                        Map.of("currentPassword", "wrong-password", "newPassword", "a-brand-new-password")),
                401, "INVALID_CREDENTIALS", ME + "/password");
        assertError(api.call(PUT, ME + "/password", token,
                        Map.of("currentPassword", PASSWORD, "newPassword", "short")),
                400, "VALIDATION_FAILED", ME + "/password");
        me(token).andExpect(status().isOk());
    }

    private JsonNode login() throws Exception {
        return api.json(api.login(tenant.slug(), tenant.adminEmail(), PASSWORD).andExpect(status().isOk()));
    }

    private ResultActions me(String token) throws Exception {
        return api.call(GET, ME, token, null);
    }

    private ResultActions refresh(JsonNode tokens) throws Exception {
        return api.call(POST, "/auth/refresh", null, Map.of("refreshToken", refreshToken(tokens)));
    }

    private void setStatus(String status) throws Exception {
        api.call(PATCH, "/platform/tenants/" + tenant.id(), api.platformToken(), Map.of("status", status))
                .andExpect(status().isOk());
    }

    /** Signed with the real tenant key, so only the claims can be the reason for a rejection. */
    private String forge(String audience, Instant issuedAt) {
        return Jwts.builder()
                .id(UUID.randomUUID().toString()).issuer(jwtProperties.issuer()).subject(adminId.toString())
                .audience().add(audience).and()
                .claim("typ", "TENANT").claim("tid", tenant.id().toString())
                .issuedAt(Date.from(issuedAt)).expiration(Date.from(issuedAt.plus(Duration.ofMinutes(15))))
                .signWith(Keys.hmacShaKeyFor(jwtProperties.tenantSecret().getBytes(StandardCharsets.UTF_8)),
                        Jwts.SIG.HS256)
                .compact();
    }

    private static void assertError(ResultActions result, int status, String code, String path) throws Exception {
        ApiErrorAssertions.assertErrorBody(result, status, code, path);
    }

    private static String loginPath(String slug) {
        return "/t/" + slug + "/auth/login";
    }

    private static String access(JsonNode tokens) {
        return tokens.get("accessToken").asString();
    }

    private static String refreshToken(JsonNode tokens) {
        return tokens.get("refreshToken").asString();
    }

    private List<String> audit() {
        return jdbcTemplate.queryForList(
                "SELECT action FROM public.audit_log WHERE tenant_id = ?", String.class, tenant.id());
    }
}
