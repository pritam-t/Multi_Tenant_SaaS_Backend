package com.pritam.saasbackend.security.platform;

import com.pritam.saasbackend.platformuser.application.PlatformUserService;
import com.pritam.saasbackend.platformuser.domain.PlatformRole;
import com.pritam.saasbackend.platformuser.domain.PlatformUser;
import com.pritam.saasbackend.platformuser.domain.PlatformUserStatus;
import com.pritam.saasbackend.platformuser.persistence.PlatformUserRepository;
import com.pritam.saasbackend.security.jwt.JwtProperties;
import com.pritam.saasbackend.security.jwt.JwtService;
import com.pritam.saasbackend.support.IntegrationTest;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Date;
import java.util.UUID;

import static com.pritam.saasbackend.support.web.ApiErrorAssertions.assertErrorBody;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The /platform/** chain accepts only PLATFORM tokens of an active SUPER_ADMIN.
 * Everything outside the known chains is denied by the fallback chain.
 */
@IntegrationTest
class PlatformSecurityChainIntegrationTest {

    /** Protected platform route provided by the test-only ErrorScenarioController. */
    private static final String PROTECTED = "/platform/test/errors/ok";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private JwtProperties jwtProperties;

    @Autowired
    private PlatformUserService platformUserService;

    @Autowired
    private PlatformUserRepository platformUserRepository;

    @Autowired
    private ApplicationContext applicationContext;

    @Test
    void platformTokenOfActiveSuperAdminIsAccepted() throws Exception {
        mockMvc.perform(get(PROTECTED).header("Authorization", bearer(jwtService.issuePlatformAccessToken(superAdmin().getId()))))
                .andExpect(status().isOk())
                .andExpect(content().string("ok"));
    }

    @Test
    void missingTokenIsAuthenticationRequired() throws Exception {
        assertErrorBody(mockMvc.perform(get(PROTECTED)), 401, "AUTHENTICATION_REQUIRED", PROTECTED);
    }

    @Test
    void tenantTokenIsRejectedOnPlatformEndpoints() throws Exception {
        // Even when its subject is a real super admin id.
        String tenantToken = jwtService.issueTenantAccessToken(superAdmin().getId(), UUID.randomUUID());

        assertErrorBody(mockMvc.perform(get(PROTECTED).header("Authorization", bearer(tenantToken))),
                401, "INVALID_TOKEN", PROTECTED);
    }

    @Test
    void platformKeySignedTokenClaimingTenantTypeIsRejected() throws Exception {
        Instant now = Instant.now();
        String forged = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer(jwtProperties.issuer())
                .subject(superAdmin().getId().toString())
                .audience().add(JwtService.PLATFORM_AUDIENCE).and()
                .claim("typ", "TENANT")
                .claim("tid", UUID.randomUUID().toString())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(Duration.ofMinutes(15))))
                .signWith(Keys.hmacShaKeyFor(jwtProperties.platformSecret().getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS256)
                .compact();

        assertErrorBody(mockMvc.perform(get(PROTECTED).header("Authorization", bearer(forged))),
                401, "INVALID_TOKEN", PROTECTED);
    }

    @Test
    void expiredPlatformTokenIsRejected() throws Exception {
        Instant past = Instant.now().minus(Duration.ofHours(1));
        String expired = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer(jwtProperties.issuer())
                .subject(superAdmin().getId().toString())
                .audience().add(JwtService.PLATFORM_AUDIENCE).and()
                .claim("typ", "PLATFORM")
                .issuedAt(Date.from(past))
                .expiration(Date.from(past.plus(Duration.ofMinutes(15))))
                .signWith(Keys.hmacShaKeyFor(jwtProperties.platformSecret().getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS256)
                .compact();

        assertErrorBody(mockMvc.perform(get(PROTECTED).header("Authorization", bearer(expired))),
                401, "INVALID_TOKEN", PROTECTED);
    }

    @Test
    void tokenOfDisabledUserIsRejected() throws Exception {
        OffsetDateTime now = OffsetDateTime.now();
        PlatformUser disabled = platformUserRepository.save(new PlatformUser(
                UUID.randomUUID(), "disabled-" + UUID.randomUUID() + "@example.com", "hash",
                PlatformUserStatus.DISABLED, PlatformRole.SUPER_ADMIN, now, now));

        assertErrorBody(mockMvc.perform(get(PROTECTED)
                        .header("Authorization", bearer(jwtService.issuePlatformAccessToken(disabled.getId())))),
                401, "INVALID_TOKEN", PROTECTED);
    }

    @Test
    void tokenOfUnknownUserIsRejected() throws Exception {
        assertErrorBody(mockMvc.perform(get(PROTECTED)
                        .header("Authorization", bearer(jwtService.issuePlatformAccessToken(UUID.randomUUID())))),
                401, "INVALID_TOKEN", PROTECTED);
    }

    @Test
    void loginIsReachableWithoutToken() throws Exception {
        // Reaches the controller (validation error), i.e. the chain let it through.
        assertErrorBody(mockMvc.perform(post("/platform/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")),
                400, "VALIDATION_FAILED", "/platform/auth/login");
    }

    @Test
    void legacyTenantEndpointIsDeniedEvenWithPlatformToken() throws Exception {
        String token = jwtService.issuePlatformAccessToken(superAdmin().getId());

        assertErrorBody(mockMvc.perform(post("/api/tenants")
                        .header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Acme", "slug": "acme-%s"}
                                """.formatted(UUID.randomUUID().toString().substring(0, 8)))),
                401, "AUTHENTICATION_REQUIRED", "/api/tenants");
    }

    @Test
    void unknownPathOutsideChainsIsDenied() throws Exception {
        assertErrorBody(mockMvc.perform(get("/anything/else")), 401, "AUTHENTICATION_REQUIRED", "/anything/else");
    }

    @Test
    void platformFilterIsNotRegisteredAsGlobalServletFilter() {
        // A Filter bean would be auto-registered for every request, outside the chains.
        assertThat(applicationContext.getBeansOfType(PlatformJwtAuthenticationFilter.class)).isEmpty();
        assertThat(applicationContext.getBeansOfType(FilterRegistrationBean.class).values())
                .extracting(FilterRegistrationBean::getFilter)
                .noneMatch(filter -> filter instanceof PlatformJwtAuthenticationFilter);
        assertThat(applicationContext.getBeansOfType(Filter.class).values())
                .noneMatch(filter -> filter instanceof PlatformJwtAuthenticationFilter);
    }

    private PlatformUser superAdmin() {
        return platformUserService.createUser("chain-" + UUID.randomUUID() + "@example.com", "correct-horse-battery");
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }
}
