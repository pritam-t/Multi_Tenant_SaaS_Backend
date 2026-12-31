package com.pritam.saasbackend.security.session;

import com.pritam.saasbackend.platformuser.application.PlatformUserService;
import com.pritam.saasbackend.platformuser.domain.PlatformUser;
import com.pritam.saasbackend.support.IntegrationTest;
import com.pritam.saasbackend.support.Parallel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;

import static com.pritam.saasbackend.support.web.ApiErrorAssertions.assertErrorBody;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Refresh-token rotation, reuse detection and logout through HTTP, for the platform realm. */
@IntegrationTest
class PlatformSessionIntegrationTest {

    private static final String PASSWORD = "correct-horse-battery";
    private static final String REFRESH = "/auth/refresh";
    private static final String LOGOUT = "/platform/auth/logout";
    private static final String PROTECTED = "/platform/test/errors/ok";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PlatformUserService platformUserService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JsonMapper jsonMapper;

    private PlatformUser admin;

    @BeforeEach
    void createAdmin() {
        admin = platformUserService.createUser("session-" + UUID.randomUUID() + "@example.com", PASSWORD);
    }

    @Test
    void refreshReturnsNewWorkingTokensAndUsesUpTheOldOne() throws Exception {
        JsonNode login = login();
        JsonNode refreshed = json(refresh(refreshToken(login)).andExpect(status().isOk()));

        assertThat(refreshToken(refreshed)).isNotEqualTo(refreshToken(login));
        assertThat(accessToken(refreshed)).isNotEqualTo(accessToken(login));
        callProtected(accessToken(refreshed)).andExpect(status().isOk());
        refresh(refreshToken(refreshed)).andExpect(status().isOk());
    }

    @Test
    void rawRefreshTokenIsNeverStored() throws Exception {
        String raw = refreshToken(login());

        assertThat(jdbcTemplate.queryForList(
                "SELECT token_hash FROM public.refresh_tokens WHERE subject_id = ?", String.class, admin.getId()))
                .singleElement().asString().matches("[0-9a-f]{64}").isNotEqualTo(raw);
    }

    @Test
    void rotationNeverExtendsTheLogin() throws Exception {
        refresh(refreshToken(login())).andExpect(status().isOk());

        assertThat(jdbcTemplate.queryForList("""
                SELECT DISTINCT expires_at FROM public.refresh_tokens WHERE subject_id = ?
                """, admin.getId())).hasSize(1);
    }

    @Test
    void reusedTokenRevokesTheWholeLoginAndItsAccessTokensAndIsAudited() throws Exception {
        JsonNode login = login();
        JsonNode refreshed = json(refresh(refreshToken(login)));

        assertInvalid(refresh(refreshToken(login)));

        // The newest refresh token and both access tokens are dead as well.
        assertInvalid(refresh(refreshToken(refreshed)));
        callProtected(accessToken(refreshed)).andExpect(status().isUnauthorized());
        callProtected(accessToken(login)).andExpect(status().isUnauthorized());
        assertThat(auditCount("TOKEN_REFRESH_REUSE_DETECTED")).isEqualTo(1);
    }

    @Test
    void userCanLogInImmediatelyAfterReuseWasDetected() throws Exception {
        JsonNode login = login();
        refresh(refreshToken(login));
        assertInvalid(refresh(refreshToken(login)));

        callProtected(accessToken(login())).andExpect(status().isOk());
    }

    @Test
    void replayingAnAlreadyHandledTokenDoesNotKickTheUserOutAgain() throws Exception {
        JsonNode stolen = login();
        refresh(refreshToken(stolen));
        assertInvalid(refresh(refreshToken(stolen)));
        JsonNode fresh = login();

        assertInvalid(refresh(refreshToken(stolen)));

        callProtected(accessToken(fresh)).andExpect(status().isOk());
        refresh(refreshToken(fresh)).andExpect(status().isOk());
        assertThat(auditCount("TOKEN_REFRESH_REUSE_DETECTED")).isEqualTo(1);
    }

    @Test
    void reuseInOneLoginDoesNotEndAnotherLogin() throws Exception {
        JsonNode laptop = login();
        JsonNode phone = login();
        refresh(refreshToken(laptop));
        assertInvalid(refresh(refreshToken(laptop)));

        refresh(refreshToken(phone)).andExpect(status().isOk());
    }

    @Test
    void onlyOneOfManyParallelRefreshesSucceeds() throws Exception {
        String token = refreshToken(login());
        Callable<Integer> attempt = () -> refresh(token).andReturn().getResponse().getStatus();

        List<Integer> statuses = Parallel.run(List.of(attempt, attempt, attempt, attempt));

        assertThat(statuses).containsExactlyInAnyOrder(200, 401, 401, 401);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT count(*) FROM public.refresh_tokens WHERE subject_id = ? AND revoked_at IS NULL
                """, Integer.class, admin.getId())).as("the successor is revoked too").isZero();
    }

    @Test
    void expiredTokenIsRejected() throws Exception {
        String token = refreshToken(login());
        jdbcTemplate.update("UPDATE public.refresh_tokens SET expires_at = now() - interval '1 second' "
                + "WHERE subject_id = ?", admin.getId());

        assertInvalid(refresh(token));
    }

    @Test
    void disabledUserCannotRefresh() throws Exception {
        String token = refreshToken(login());
        jdbcTemplate.update("UPDATE public.platform_users SET status = 'DISABLED' WHERE id = ?", admin.getId());

        assertInvalid(refresh(token));
    }

    @Test
    void unknownAndBlankTokensAreRejected() throws Exception {
        assertInvalid(refresh("not-a-real-token"));
        assertErrorBody(refresh(" "), 400, "VALIDATION_FAILED", REFRESH);
    }

    @Test
    void refreshIsPostOnly() throws Exception {
        assertErrorBody(mockMvc.perform(get(REFRESH)), 401, "AUTHENTICATION_REQUIRED", REFRESH);
    }

    @Test
    void logoutEndsThisLoginOnlyAndIsAudited() throws Exception {
        JsonNode laptop = login();
        JsonNode phone = login();

        logout(accessToken(laptop), refreshToken(laptop)).andExpect(status().isNoContent());

        assertInvalid(refresh(refreshToken(laptop)));
        refresh(refreshToken(phone)).andExpect(status().isOk());
        assertThat(auditCount("LOGOUT")).isEqualTo(1);
        assertThat(auditCount("TOKEN_REFRESH_REUSE_DETECTED")).isZero();
    }

    @Test
    void logoutCannotEndSomeoneElsesLogin() throws Exception {
        JsonNode victim = login();
        admin = platformUserService.createUser("other-" + UUID.randomUUID() + "@example.com", PASSWORD);
        JsonNode other = login();

        logout(accessToken(other), refreshToken(victim)).andExpect(status().isNoContent());

        refresh(refreshToken(victim)).andExpect(status().isOk());
        assertThat(auditCount("LOGOUT")).isZero();
    }

    @Test
    void logoutNeedsAnAccessToken() throws Exception {
        assertErrorBody(mockMvc.perform(post(LOGOUT).contentType(MediaType.APPLICATION_JSON)
                        .content(body("refreshToken", "x"))),
                401, "AUTHENTICATION_REQUIRED", LOGOUT);
    }

    private JsonNode login() throws Exception {
        return json(mockMvc.perform(post("/platform/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonMapper.writeValueAsString(
                        Map.of("email", admin.getEmail(), "password", PASSWORD)))));
    }

    private ResultActions refresh(String token) throws Exception {
        return mockMvc.perform(post(REFRESH).contentType(MediaType.APPLICATION_JSON)
                .content(body("refreshToken", token)));
    }

    private ResultActions logout(String accessToken, String refreshToken) throws Exception {
        return mockMvc.perform(post(LOGOUT).header("Authorization", "Bearer " + accessToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body("refreshToken", refreshToken)));
    }

    private ResultActions callProtected(String accessToken) throws Exception {
        return mockMvc.perform(get(PROTECTED).header("Authorization", "Bearer " + accessToken));
    }

    private void assertInvalid(ResultActions result) throws Exception {
        assertErrorBody(result, 401, "INVALID_REFRESH_TOKEN", REFRESH);
    }

    private String body(String field, String value) {
        return jsonMapper.writeValueAsString(Map.of(field, value));
    }

    private JsonNode json(ResultActions result) throws Exception {
        return jsonMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private static String accessToken(JsonNode tokens) {
        return tokens.get("accessToken").asString();
    }

    private static String refreshToken(JsonNode tokens) {
        return tokens.get("refreshToken").asString();
    }

    private int auditCount(String action) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM public.audit_log WHERE action = ? AND actor_id = ?",
                Integer.class, action, admin.getId());
    }
}
